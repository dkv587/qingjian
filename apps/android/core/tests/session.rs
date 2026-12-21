//! 会话层端到端：样例词库上走一遍 敲键 → 选词 → 上屏。
use std::path::Path;

use qingjian_android::{Frame, InputOptions, Session};
use qingjian_core::nine_key::Keypad;
use qingjian_core::{Engine, Language};
use qingjian_dictionary::Dictionary;
use qingjian_translate::Glossary;

fn sample(name: &str) -> std::path::PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR"))
        .join("../../../assets/sample")
        .join(name)
}

fn session() -> Session {
    let glossary = Glossary::from_path(Language::English, sample("glossary-en.tsv")).unwrap();
    let engine = Engine::new(Dictionary::from_path(sample("dict.tsv")).unwrap())
        .with_translator(Box::new(glossary));
    let code_table =
        Path::new(env!("CARGO_MANIFEST_DIR")).join("../../../assets/sample/wubi86.tsv");
    let user_dir = std::env::temp_dir().join(format!("qingjian-session-{}", std::process::id()));
    Session::new(engine, code_table, sample(""), user_dir)
}

fn type_keys(session: &mut Session, keys: &str) {
    for c in keys.chars() {
        session.push(c);
    }
}

#[test]
fn direct_english_never_restores_a_sent_word() {
    let words = qingjian_dictionary::WordList::parse(
        "OK\tok\t5140\nokay\tokay\t4230\nhello\thello\t4720\n",
    )
    .unwrap();
    let engine =
        Engine::new(Dictionary::from_path(sample("dict.tsv")).unwrap()).with_english(words);
    let mut session = Session::new(
        engine,
        sample("wubi86.tsv"),
        sample(""),
        std::env::temp_dir(),
    );
    session.set_english_mode(true);
    let frame = session.suggest_english("ok");
    assert!(frame.preedit.is_empty() && frame.commit.is_empty());
    assert_eq!(frame.candidates[0].text, "ok");
    assert!(frame.candidates.iter().any(|c| c.text == "OK"));
    let deleted = session.backspace(false);
    assert!(
        deleted.preedit.is_empty() && deleted.commit.is_empty() && deleted.candidates.is_empty()
    );
    for typed in ["ok", "OK", "Ok", "oK", "hello", "xYz"] {
        let frame = session.suggest_english(typed);
        assert_eq!(frame.candidates[0].text, typed);
        assert_eq!(
            frame.candidates.iter().filter(|c| c.text == typed).count(),
            1
        );
        assert!(session.commit_raw().commit.is_empty());
    }
    for _ in 0..2 {
        let frame = session.suggest_english("ok");
        let index = frame
            .candidates
            .iter()
            .position(|c| c.text == "okay")
            .unwrap();
        assert_eq!(session.select(index).commit, "okay");
    }
    session.suggest_english("ok");
    assert!(session.set_english_mode(false).commit.is_empty());
    assert!(session.suggest_english("ok").candidates.is_empty());
    type_keys(&mut session, "niha");
    assert_eq!(session.push('o').candidates[0].text, "你好");
}

#[test]
fn selecting_first_candidate_commits_and_clears() {
    let mut session = session();
    type_keys(&mut session, "niha");
    let frame = session.push('o');
    assert_eq!(frame.preedit, "ni'hao");
    assert_eq!(frame.candidates[0].text, "你好");

    let frame = session.select(0);
    assert_eq!(frame.commit, "你好");
    assert!(frame.preedit.is_empty());
    assert!(frame.candidates.is_empty());
}

#[test]
fn commit_raw_returns_typed_letters() {
    let mut session = session();
    type_keys(&mut session, "niha");
    let frame = session.commit_raw();
    assert_eq!(frame.commit, "niha");
    assert!(frame.preedit.is_empty());
}

#[test]
fn backspace_to_empty_gives_empty_frame() {
    let mut session = session();
    session.push('n');
    let frame = session.backspace(false);
    assert!(frame.preedit.is_empty());
    assert!(frame.candidates.is_empty());
    assert!(frame.commit.is_empty());
}

#[test]
fn frame_json_shape() {
    let mut session = session();
    type_keys(&mut session, "niha");
    let json = session.push('o').to_json();
    let value: serde_json::Value = serde_json::from_str(&json).unwrap();
    assert_eq!(value["preedit"], "ni'hao");
    assert_eq!(value["candidates"][0]["text"], "你好");
}

#[test]
fn switching_to_english_commits_typed_letters() {
    let mut session = session();
    type_keys(&mut session, "niha");
    let frame = session.set_english_mode(true);
    assert_eq!(frame.commit, "niha");
    assert!(frame.preedit.is_empty());
}

#[test]
fn selecting_translation_commits_the_gloss() {
    let mut session = session();
    type_keys(&mut session, "kaif");
    let frame = session.push('a');
    let index = frame
        .candidates
        .iter()
        .position(|candidate| candidate.text == "开发")
        .unwrap();
    let gloss = frame.candidates[index].senses[0].text.clone();

    let frame = session.select_translation(index, 0);
    assert_eq!(frame.commit, gloss);
    assert!(frame.preedit.is_empty());
}

#[test]
fn missing_sense_leaves_composition_alone() {
    let mut session = session();
    type_keys(&mut session, "kaif");
    session.push('a');
    let frame = session.select_translation(0, 9);
    assert!(frame.commit.is_empty());
    assert_eq!(frame.preedit, "kai'fa");
}

#[test]
fn forgetting_reports_a_notice() {
    let mut session = session();
    type_keys(&mut session, "kaif");
    session.push('a');
    let frame = session.forget(0);
    assert!(frame.notice.contains("开发"));
    assert_eq!(frame.preedit, "kai'fa");
}

#[test]
fn nine_key_digits_compose_and_pin() {
    let mut session = session();
    session.set_nine_key(Some(Keypad::Nine));
    type_keys(&mut session, "5243");
    let frame = session.push('2');
    assert_eq!(frame.preedit, "kai'fa");
    assert_eq!(frame.candidates[0].text, "开发");
    assert_eq!(frame.pinyin_choices[0], "kai");

    let frame = session.pin("kai");
    assert_eq!(frame.candidates[0].text, "开发");
    let frame = session.select(0);
    assert_eq!(frame.commit, "开发");
    assert!(frame.preedit.is_empty());
}

#[test]
fn fourteen_key_codes_compose_and_pin() {
    let mut session = session();
    session.set_nine_key(Some(Keypad::Fourteen));
    type_keys(&mut session, "JAUD");
    let frame = session.push('A');
    assert_eq!(frame.preedit, "kai'fa");
    assert_eq!(frame.candidates[0].text, "开发");

    session.pin("kai");
    let frame = session.select(0);
    assert_eq!(frame.commit, "开发");
    session.set_nine_key(None);
    type_keys(&mut session, "kaifa");
    assert_eq!(session.select(0).commit, "开发");
}

#[test]
fn shuangpin_keys_decode_with_the_chosen_scheme() {
    let mut session = session();
    session.set_shuangpin("xiaohe", false);
    type_keys(&mut session, "nihc");
    let frame = session.select(0);
    assert_eq!(frame.commit, "你好");
    session.set_shuangpin("", false);
    type_keys(&mut session, "nihao");
    assert_eq!(session.select(0).commit, "你好");
}

#[test]
fn wubi_codes_look_up_the_code_table() {
    let mut session = session();
    session.set_wubi(true, false, false);
    type_keys(&mut session, "wqvb");
    assert_eq!(session.select(0).commit, "你好");
    session.set_wubi(true, true, false);
    type_keys(&mut session, "nihao");
    assert_eq!(session.select(0).commit, "你好");
    session.set_wubi(false, false, false);
    type_keys(&mut session, "nihao");
    assert_eq!(session.select(0).commit, "你好");
}

#[test]
fn wubi_clear_on_empty_restarts_from_next_letter() {
    let mut off = session();
    off.set_wubi(true, false, false);
    type_keys(&mut off, "xxxxw");
    assert_eq!(off.select(0).commit, "", "关着时错码后的字母接着累加");

    let mut on = session();
    on.set_wubi(true, false, true);
    type_keys(&mut on, "xxxxwqvb");
    assert_eq!(on.select(0).commit, "你好");
}

#[test]
fn learning_language_off_drops_translations() {
    let mut session = session();
    let options = |language: &str| -> InputOptions {
        serde_json::from_str(&format!(
            r#"{{"full_width_punctuation":true,"english_in_chinese":true,"chinese_first":false,"learning_language":"{language}"}}"#
        ))
        .unwrap()
    };
    session.set_options(&options("off"));
    type_keys(&mut session, "kaifa");
    let frame = session.set_options(&options("off"));
    assert!(frame.candidates.iter().all(|c| c.senses.is_empty()));

    let frame = session.set_options(&options("en"));
    let kaifa = frame.candidates.iter().find(|c| c.text == "开发").unwrap();
    assert!(!kaifa.senses.is_empty());
}

#[test]
fn translation_engine_loads_without_learning_data_and_needs_cloud() {
    let user_dir =
        std::env::temp_dir().join(format!("qingjian-translation-{}", std::process::id()));
    let engine =
        qingjian_android::assemble_translation(&sample(""), &user_dir, Some(Language::English))
            .unwrap();
    assert_eq!(engine.learning_language(), Language::English);
    let mut session = Session::new(engine, sample("wubi86.tsv"), sample(""), user_dir);
    // 没接云端时不发
    assert!(!session.translate("hello"));
}

fn select_text(session: &mut Session, frame: &Frame, text: &str) -> Frame {
    let index = frame
        .candidates
        .iter()
        .position(|c| c.text == text)
        .unwrap();
    session.select(index)
}

#[test]
fn partial_selection_stays_in_the_composition() {
    let mut session = session();
    type_keys(&mut session, "nihaokaif");
    let frame = session.push('a');
    let frame = select_text(&mut session, &frame, "你好");
    assert_eq!(frame.commit, "");
    assert!(frame.preedit.starts_with("你好"));
    assert_eq!(frame.preedit_pinned, (2, 2));
    // 空格接着选剩下的，整段选完一起上屏
    let frame = session.space();
    assert_eq!(frame.commit, "你好开发");
    assert!(frame.preedit.is_empty());
}

#[test]
fn backspace_undoes_the_selection_at_the_end_of_the_pinyin() {
    let mut session = session();
    type_keys(&mut session, "nihaokaif");
    let frame = session.push('a');
    let frame = select_text(&mut session, &frame, "你好");
    assert!(frame.preedit.starts_with("你好"));
    // 光标在末尾：退格撤回这次选择，拼音接回开头（`你hao|` → `nihao|`）
    let frame = session.backspace(false);
    assert!(frame.preedit.starts_with("ni"), "{:?}", frame.preedit);
    assert!(!frame.preedit.contains("你好"), "{:?}", frame.preedit);
    assert_eq!(frame.commit, "", "撤回不上屏");
    assert_eq!(frame.preedit_pinned, (0, 0));
}

#[test]
fn enter_keeps_held_words() {
    let mut session = session();
    type_keys(&mut session, "nihaokaif");
    let frame = session.push('a');
    let frame = select_text(&mut session, &frame, "你好");
    assert_eq!(frame.commit, "");
    assert_eq!(session.commit_raw().commit, "你好kaifa");
}

#[test]
fn holding_selections_can_be_turned_off() {
    let mut session = session();
    let options: InputOptions = serde_json::from_str(
        r#"{"full_width_punctuation":true,"english_in_chinese":true,"chinese_first":false,"hold_selections":false}"#,
    )
    .unwrap();
    session.set_options(&options);
    type_keys(&mut session, "nihaokaif");
    let frame = session.push('a');
    let frame = select_text(&mut session, &frame, "你好");
    assert_eq!(frame.commit, "你好");
}

#[test]
fn clearing_offers_an_undo_until_text_comes_back() {
    let mut session = session();
    let frame = session.cleared("你好，世界");
    assert_eq!(frame.candidates.len(), 1);
    assert_eq!(frame.candidates[0].text, "撤销");
    assert!(frame.candidates[0].undo);
    assert!(session.should_dismiss_offer(false));
    assert!(session.should_dismiss_offer(true));
    assert!(frame.to_json().contains(r#""undo":true"#));
    // 删完光标前是空的，壳问补全时留着
    let refreshed = session.complete("");
    assert_eq!(refreshed.candidates.len(), 1);
    assert!(refreshed.candidates[0].undo);
    let frame = session.select(0);
    assert_eq!(frame.commit, "你好，世界");
    assert!(frame.candidates.is_empty());

    session.cleared("abc");
    assert!(session.complete("x").candidates.is_empty());
}

#[test]
fn reopen_nine_key_word_keeps_the_original_keys() {
    let mut s = session();
    s.set_nine_key(Some(Keypad::Nine));
    type_keys(&mut s, "52432");
    let first = s.space();
    assert_eq!(first.retry_keys, "52432");
    let again = s.retry_keys(&first.retry_keys);
    assert_eq!(again.preedit, "kai'fa");
    assert_eq!(again.candidates[0].text, "开发");
    assert!(again.commit.is_empty());
    s.pin("kai");
    let selected = s.select(0);
    let restored = s.retry_keys(&selected.retry_keys);
    assert_eq!(restored.preedit_pinned.1, 3);
    assert_eq!(restored.candidates[0].text, "开发");
}

#[test]
fn priorities_persist_and_do_not_cross_layouts_or_private_inputs() {
    let dir = std::env::temp_dir().join(format!("qj-preference-{}", std::process::id()));
    let open = || {
        Session::new(
            Engine::new(Dictionary::from_path(sample("dict.tsv")).unwrap()),
            sample("wubi86.tsv"),
            sample(""),
            dir.clone(),
        )
    };
    let mut s = open();
    s.set_nine_key(Some(Keypad::Nine));
    type_keys(&mut s, "74");
    let words = s.push('4');
    let pos = words
        .candidates
        .iter()
        .position(|c| c.text == "时")
        .unwrap();
    let pinned = s.set_priority(pos, 1);
    assert_eq!(pinned.candidates[0].text, "时");
    let mut s = open();
    type_keys(&mut s, "sh");
    assert_eq!(s.push('i').candidates[0].text, "是");
    s.clear();
    s.set_nine_key(Some(Keypad::Nine));
    type_keys(&mut s, "74");
    assert_eq!(s.push('4').candidates[0].priority, Some(1));
    let low = s.set_priority(0, -1);
    let i = low.candidates.iter().position(|c| c.text == "时").unwrap();
    assert!(i > 0);
    assert_eq!(low.candidates[i].priority, Some(-1));
    assert!(
        s.set_priority(i, 0)
            .candidates
            .iter()
            .all(|c| c.priority.unwrap_or_default() == 0)
    );
    s.clear();
    s.set_private(true);
    type_keys(&mut s, "74");
    assert!(s.push('4').candidates.iter().all(|c| c.priority.is_none()));
    let _ = std::fs::remove_file(dir.join("candidate-priorities.json"));
    let _ = std::fs::remove_dir(dir);
}
