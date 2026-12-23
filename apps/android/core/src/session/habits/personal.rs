//! 经 Android 的逐键查询、候选点选和重输验证个人搭配，不依赖随包词库或模型。
use std::path::Path;

use qingjian_core::{Contact, Engine, nine_key::Keypad};
use qingjian_dictionary::Dictionary;
use qingjian_learning::FrequencyLearner;
use serde_json::json;

use crate::Session;

fn session(dir: Option<&Path>) -> Session {
    let words = "参加\tcan jia\t800\n童年\ttong nian\t900\n的\tde\t500\n\
        会议\thui yi\t900\n回忆\thui yi\t300\n联系\tlian xi\t500\n建议\tjian yi\t400\n";
    let learner = dir
        .map(|dir| FrequencyLearner::from_path(dir.join("user.tsv")).unwrap())
        .unwrap_or_default();
    let mut s = Session::new(
        Engine::new(Dictionary::parse(words).unwrap()).with_learner(Box::new(learner)),
        Default::default(),
        Default::default(),
        dir.unwrap_or(Path::new("")).into(),
    );
    s.set_nine_key(Some(Keypad::Nine));
    s
}

fn enter(s: &mut Session, letters: &str) -> String {
    for key in Keypad::Nine.codes(letters).chars() {
        s.push(key);
    }
    s.candidates.items[0].text.clone()
}

fn pick(s: &mut Session, word: &str) -> String {
    let index = s
        .candidates
        .items
        .iter()
        .position(|c| c.text == word)
        .unwrap();
    let frame = s.select(index);
    assert_eq!(frame.commit, word);
    frame.retry_keys
}

fn start(s: &mut Session, before: &str) {
    s.reset();
    let mut text = String::new();
    for word in before.split_whitespace() {
        let letters = match word {
            "参加" => "canjia",
            "童年" => "tongnian",
            "的" => "de",
            _ => unreachable!(),
        };
        enter(s, letters);
        pick(s, word);
        text.push_str(word);
        s.verify_nine_context(&text);
    }
}

fn train(s: &mut Session, before: &str, word: &str, times: usize) {
    for _ in 0..times {
        start(s, before);
        enter(s, "huiyi");
        pick(s, word);
    }
}

fn first(s: &mut Session, before: &str) -> String {
    start(s, before);
    enter(s, "huiyi")
}

#[test]
fn an_isolated_pick_does_not_override_the_usual_choice_and_retry_retracts_it() {
    let mut s = session(None);
    train(&mut s, "参加", "会议", 6);
    train(&mut s, "童年", "回忆", 1);
    assert_eq!(first(&mut s, "童年"), "会议");
    let keys = pick(&mut s, "回忆");
    s.retry_deleted_word("回忆", &keys, 2);
    s.retry_keys(&keys);
    pick(&mut s, "会议");
    assert_eq!(s.engine.learner().choice_weight("huiyi", "回忆"), 1);
    assert_eq!(
        s.engine
            .learner()
            .user_ngram()
            .unwrap()
            .pair(Some("童年"), "回忆"),
        2
    );
    train(&mut s, "童年", "回忆", 1);
    assert_eq!(first(&mut s, "童年"), "回忆");
    assert_eq!(first(&mut s, "参加"), "会议");
    assert_eq!(first(&mut s, ""), "会议");
}

#[test]
fn two_preceding_words_can_disambiguate_a_common_suffix() {
    let mut s = session(None);
    train(&mut s, "参加 的", "会议", 6);
    train(&mut s, "童年 的", "回忆", 2);
    assert_eq!(first(&mut s, "童年 的"), "回忆");
    assert_eq!(first(&mut s, "参加 的"), "会议");
    assert_eq!(first(&mut s, "的"), "会议");
    start(&mut s, "童年 的");
    s.verify_nine_context("参加的");
    assert_eq!(enter(&mut s, "huiyi"), "会议");
}

#[test]
fn a_local_tie_preserves_the_original_order() {
    let mut s = session(None);
    train(&mut s, "", "会议", 6);
    train(&mut s, "的", "回忆", 4);
    train(&mut s, "童年 的", "会议", 2);
    train(&mut s, "童年 的", "回忆", 2);
    assert_eq!(first(&mut s, "的"), "回忆");
    assert_eq!(first(&mut s, "童年 的"), "会议");
}

#[test]
fn a_confirmed_reading_wins_over_another_reading_of_the_same_digits() {
    let mut s = session(None);
    for (before, word, count) in [("", "联系", 5), ("参加", "建议", 2)] {
        for _ in 0..count {
            start(&mut s, before);
            enter(&mut s, "lianxi");
            pick(&mut s, word);
        }
    }
    start(&mut s, "参加");
    assert_eq!(enter(&mut s, "lianxi"), "建议");
    assert_eq!(s.pin("lian").candidates[0].text, "联系");
}

#[test]
fn muted_and_sensitive_contexts_do_not_apply_personal_priority() {
    let mut s = session(None);
    train(&mut s, "参加", "会议", 6);
    train(&mut s, "童年", "回忆", 2);
    assert_eq!(first(&mut s, "童年"), "回忆");
    s.engine.set_learning(false);
    assert_eq!(first(&mut s, "童年"), "会议");
    pick(&mut s, "回忆");
    s.engine.set_learning(true);
    s.set_private(true);
    assert_eq!(first(&mut s, "童年"), "会议");
    pick(&mut s, "回忆");
    s.set_private(false);
    assert_eq!(s.engine.learner().choice_weight("huiyi", "回忆"), 2);
    assert_eq!(
        s.engine
            .learner()
            .user_ngram()
            .unwrap()
            .pair(Some("童年"), "回忆"),
        4
    );
    start(&mut s, "童年");
    s.engine.set_blocked_words(vec!["童年".into()]);
    assert_eq!(enter(&mut s, "huiyi"), "会议");
    s.engine.set_blocked_words(Vec::new());
    s.engine.set_contacts(&[Contact {
        name: "童年".into(),
        details: Vec::new(),
    }]);
    assert_eq!(first(&mut s, "童年"), "会议");
}

#[test]
fn reload_manual_pin_forget_and_restore_use_existing_habits() {
    let dir = std::env::temp_dir().join(format!("qingjian-personal-{}", std::process::id()));
    std::fs::create_dir_all(&dir).unwrap();
    let mut s = session(Some(&dir));
    train(&mut s, "参加", "会议", 6);
    train(&mut s, "童年", "回忆", 2);
    s.reset();
    drop(s);
    let mut s = session(Some(&dir));
    assert_eq!(first(&mut s, "童年"), "回忆");
    let delete = json!({"op":"delete","item":{"kind":"chosen","word":"回忆"}});
    let undo = s.manage_habits(delete).unwrap();
    assert_eq!(first(&mut s, "童年"), "会议");
    s.manage_habits(undo).unwrap();
    assert_eq!(first(&mut s, "童年"), "回忆");
    assert_eq!(s.set_priority(1, 1).candidates[0].text, "会议");
    assert_eq!(first(&mut s, "童年"), "会议");
    drop(s);
    std::fs::remove_dir_all(dir).unwrap();
}
