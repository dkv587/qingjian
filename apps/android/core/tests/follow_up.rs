//! 上屏后的联想（#861）：选词后候选条接着给联想词，点了上屏并接着联想；光标前不再是刚上屏的词、或开关关着就不给。
use std::path::Path;

use qingjian_android::{Frame, InputOptions, Session};
use qingjian_core::Engine;
use qingjian_core::sentence::LanguageModel;
use qingjian_dictionary::Dictionary;

/// 「我们」后面接「一起」「去」，「一起」后面接「去」。
struct FollowModel;

impl LanguageModel for FollowModel {
    fn log_prob(&self, _previous: Option<&str>, _word: &str) -> Option<f64> {
        None
    }

    fn successors(&self, previous: &str, limit: usize) -> Vec<String> {
        let words: &[&str] = match previous {
            "我" => &["们"],
            "一" => &["起"],
            "们" => &["的"],
            "我们" => &["一起", "去"],
            "一起" => &["去"],
            _ => &[],
        };
        words.iter().take(limit).map(|w| (*w).to_owned()).collect()
    }
}

fn session() -> Session {
    let sample = Path::new(env!("CARGO_MANIFEST_DIR")).join("../../../assets/sample");
    let engine = Engine::new(Dictionary::from_path(sample.join("dict.tsv")).unwrap())
        .with_language_model(Box::new(FollowModel));
    let code_table =
        Path::new(env!("CARGO_MANIFEST_DIR")).join("../../../assets/sample/wubi86.tsv");
    let user_dir = std::env::temp_dir().join(format!("qingjian-follow-{}", std::process::id()));
    Session::new(engine, code_table, sample, user_dir)
}

fn texts(frame: &Frame) -> Vec<&str> {
    frame.candidates.iter().map(|c| c.text.as_str()).collect()
}

/// 打 women 选上 我们，返回上屏那一帧。
fn commit_women(session: &mut Session) -> Frame {
    let mut frame = None;
    for c in "women".chars() {
        frame = Some(session.push(c));
    }
    let index = texts(frame.as_ref().unwrap())
        .iter()
        .position(|text| *text == "我们")
        .unwrap();
    let frame = session.select(index);
    assert_eq!(frame.commit, "我们");
    frame
}

#[test]
fn only_follow_ups_are_marked_for_the_keyboard() {
    let mut session = session();
    let frame = commit_women(&mut session);
    for frame in [
        frame,
        session.complete("我们"),
        session.select(0),
        session.complete_at_cursor("我们一", true),
    ] {
        let json: serde_json::Value = serde_json::from_str(&frame.to_json()).unwrap();
        let items = json["candidates"].as_array().unwrap();
        assert!(!items.is_empty());
        assert!(items.iter().all(|item| item["follow_up"] == true));
    }
    for frame in [session.complete("name@"), session.push('w')] {
        assert!(!frame.candidates.is_empty());
        assert!(frame.candidates.iter().all(|item| !item.follow_up));
    }
}

#[test]
fn a_committed_word_offers_follow_ups_that_chain() {
    let mut session = session();
    let frame = commit_women(&mut session);
    assert_eq!(texts(&frame), ["一起", "去"]);
    // 光标停下后壳问补全：刚上屏的词还在光标前就留着
    let frame = session.complete("我们");
    assert_eq!(texts(&frame), ["一起", "去"]);
    let frame = session.select(0);
    assert_eq!(frame.commit, "一起");
    assert_eq!(texts(&frame), ["去"]);
    let frame = session.select(0);
    assert_eq!(frame.commit, "去");
    assert!(frame.candidates.is_empty());
}

#[test]
fn follow_ups_go_away_when_the_word_is_no_longer_before_the_cursor() {
    let mut session = session();
    commit_women(&mut session);
    assert!(session.complete("我").candidates.is_empty());
    // 不再接着给：下一次问补全也是空的
    assert!(session.complete("我们").candidates.is_empty());
}

#[test]
fn typing_replaces_follow_ups_and_clear_dismisses_the_offer() {
    let mut session = session();
    commit_women(&mut session);
    assert!(!session.should_dismiss_offer(false), "退格交给应用");
    assert!(session.should_dismiss_offer(true), "重输只收起联想");
    let dismissed = session.clear();
    assert!(dismissed.commit.is_empty());
    assert!(dismissed.candidates.is_empty());
    assert!(!session.should_dismiss_offer(true));

    commit_women(&mut session);
    let frame = session.push('n');
    assert!(!texts(&frame).contains(&"一起"));
    assert!(!session.should_dismiss_offer(true));
}

#[test]
fn the_setting_turns_follow_ups_off() {
    let mut session = session();
    let options: InputOptions = serde_json::from_str(
        r#"{"full_width_punctuation":true,"english_in_chinese":true,"chinese_first":false,"follow_ups":false}"#,
    )
    .unwrap();
    session.set_options(&options);
    assert!(commit_women(&mut session).candidates.is_empty());
}

#[test]
fn deleting_changes_the_follow_ups_without_committing_or_replacing_text() {
    let mut session = session();
    commit_women(&mut session);
    assert_eq!(session.select(0).commit, "一起");
    for (before, expected) in [
        ("刚才我们一", vec!["起"]),
        ("刚才我们", vec!["一起", "去"]),
        ("刚才我", vec!["们"]),
    ] {
        assert!(!session.should_dismiss_offer(false));
        let frame = session.complete_at_cursor(before, true);
        assert!(frame.commit.is_empty());
        assert_eq!(frame.replace, 0);
        assert_eq!(texts(&frame), expected);
        assert_eq!(texts(&session.complete(before)), expected);
    }
    assert_eq!(session.select(0).commit, "们");
    commit_women(&mut session);
    assert!(session.complete_at_cursor("", true).candidates.is_empty());
    assert!(!session.should_dismiss_offer(true));
}

#[test]
fn deletion_only_refreshes_active_follow_ups() {
    let mut session = session();
    assert!(
        session
            .complete_at_cursor("我们", true)
            .candidates
            .is_empty()
    );
    commit_women(&mut session);
    session.clear();
    assert!(session.complete_at_cursor("我", true).candidates.is_empty());
    commit_women(&mut session);
    assert!(
        session
            .complete_at_cursor("我们。", true)
            .candidates
            .is_empty()
    );
    assert!(
        session
            .complete_at_cursor("我们", true)
            .candidates
            .is_empty()
    );
}
