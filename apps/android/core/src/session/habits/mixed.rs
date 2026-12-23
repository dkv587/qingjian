//! 中文键盘连续选词、英文直输与完整键串共用同一份组合记忆。
use crate::Session;
use qingjian_core::{Engine, nine_key::Keypad};
use qingjian_dictionary::{Dictionary, WordList};
use qingjian_learning::FrequencyLearner;
use std::path::Path;

fn session(dir: Option<&Path>) -> Session {
    let dict = Dictionary::parse("部署\tbu shu\t800\n补数\tbu shu\t100\n更新\tgeng xin\t400\n我\two\t900\n的\tde\t800\n我的\two de\t900\n我的歌\two de ge\t500\n").unwrap();
    let words = WordList::parse("Docker\tdocker\t5500\nAPK\tapk\t4500\nID\tid\t4610\n").unwrap();
    let learner = dir
        .map(|d| FrequencyLearner::from_path(d.join("user.tsv")).unwrap())
        .unwrap_or_default();
    let mut engine = Engine::new(dict)
        .with_learner(Box::new(learner))
        .with_english(words);
    engine.set_english_in_chinese(true);
    engine.set_auto_space(false);
    let mut s = Session::new(
        engine,
        Default::default(),
        Default::default(),
        dir.unwrap_or(Path::new("")).into(),
    );
    s.set_nine_key(Some(Keypad::Nine));
    s.follow_ups = false;
    s
}

fn enter(s: &mut Session, keys: &str) -> Vec<String> {
    for ch in keys.chars() {
        s.push(ch);
    }
    s.candidates.items.iter().map(|c| c.text.clone()).collect()
}

fn pick(s: &mut Session, text: &str) {
    let index = s
        .candidates
        .items
        .iter()
        .position(|c| c.text == text)
        .unwrap_or_else(|| {
            panic!(
                "missing {text} in {:?}",
                s.candidates
                    .items
                    .iter()
                    .take(6)
                    .map(|c| &c.text)
                    .collect::<Vec<_>>()
            )
        });
    assert_eq!(s.select(index).commit, text);
}

fn train(s: &mut Session) {
    enter(s, "28748");
    pick(s, "部署");
    enter(s, "362537");
    pick(s, "Docker");
}

#[test]
fn repeated_pair_crosses_layouts_and_survives_restart() {
    let dir = std::env::temp_dir().join(format!("qj-mix-{}", std::process::id()));
    std::fs::create_dir_all(&dir).unwrap();
    let mut s = session(Some(&dir));
    train(&mut s);
    let digits = Keypad::Nine.codes("bushudocker");
    let words = enter(&mut s, &digits);
    assert!(words.iter().take(2).any(|s| s == "部署Docker"), "{words:?}");
    s.clear();
    train(&mut s);
    s.reset();
    let mut s = session(Some(&dir));
    assert_eq!(enter(&mut s, &digits)[0], "部署Docker");
    pick(&mut s, "部署Docker");
    s.set_nine_key(None);
    let candidates = enter(&mut s, "bushudocker");
    assert_eq!(candidates[0], "部署Docker");
    assert_eq!(candidates.iter().filter(|w| *w == "部署Docker").count(), 1);
    pick(&mut s, "部署Docker");
    s.set_nine_key(Some(Keypad::Nine));
    s.reset();
    s.engine.set_auto_space(true);
    assert_eq!(enter(&mut s, &digits)[0], "部署Docker");
    assert_eq!(s.select(0).commit, "部署 Docker");
    std::fs::remove_dir_all(dir).unwrap();
}

#[test]
fn english_completion_requires_verified_adjacency_and_private_input_never_learns() {
    for (before, private, enabled, expected) in [
        ("更新", false, true, 1),
        ("请更新 ", false, true, 1),
        ("部署", false, true, 0),
        ("更新", true, true, 0),
        ("更新", false, false, 0),
    ] {
        let mut s = session(None);
        s.engine.set_learning(enabled);
        s.set_private(private);
        enter(&mut s, "4364946");
        pick(&mut s, "更新");
        s.set_english_mode(true);
        s.set_nine_key(None);
        s.suggest_english("APK");
        assert_eq!(s.select_english(0, before).commit, "APK");
        assert_eq!(
            s.engine
                .learner()
                .choice_weight("~mix:gengxinapk", "更新APK"),
            expected
        );
    }
}

#[test]
fn mixed_memory_respects_breaks_private_fields_and_forgetting() {
    let mut s = session(None);
    let keys = Keypad::Nine.codes("bushudocker");
    enter(&mut s, "28748");
    pick(&mut s, "部署");
    s.reset();
    enter(&mut s, "362537");
    pick(&mut s, "Docker");
    assert_eq!(
        s.engine
            .learner()
            .choice_weight("~mix:bushudocker", "部署Docker"),
        0
    );
    train(&mut s);
    s.set_private(true);
    assert!(!enter(&mut s, &keys).contains(&"部署Docker".to_owned()));
    s.reset();
    s.set_private(false);
    s.engine.set_blocked_words(vec!["部署Docker".into()]);
    assert!(!enter(&mut s, &keys).contains(&"部署Docker".to_owned()));
    s.reset();
    s.engine.set_blocked_words(vec![]);
    s.engine.learner_mut().forget("部署Docker");
    assert!(!enter(&mut s, &keys).contains(&"部署Docker".to_owned()));
}

#[test]
fn full_pinyin_mixed_candidate_can_be_recalled_on_nine_keys() {
    let mut s = session(None);
    s.set_nine_key(None);
    enter(&mut s, "wodeid");
    pick(&mut s, "我的ID");
    s.set_nine_key(Some(Keypad::Nine));
    assert!(enter(&mut s, &Keypad::Nine.codes("wodeid")).contains(&"我的ID".to_owned()));
}

#[test]
fn learning_cannot_join_a_private_or_unlearned_prefix_after_switch() {
    for private in [true, false] {
        let mut s = session(None);
        s.set_private(private);
        s.engine.set_learning(private);
        enter(&mut s, "4364946");
        pick(&mut s, "更新");
        s.set_private(false);
        s.engine.set_learning(true);
        s.set_english_mode(true);
        s.set_nine_key(None);
        s.suggest_english("APK");
        assert_eq!(s.select_english(0, "更新").commit, "APK");
        assert_eq!(
            s.engine
                .learner()
                .choice_weight("~mix:gengxinapk", "更新APK"),
            0
        );
    }
}

#[test]
fn retry_retracts_only_the_mixed_choice_for_the_replaced_key_sequence() {
    let mut s = session(None);
    s.engine
        .learner_mut()
        .record_choice("~mix:wodeid", "~mix:963343", "我的ID");
    s.retry_keys("963343");
    pick(&mut s, "我的ID");
    assert_eq!(s.engine.learner().choice_weight("~mix:963343", "我的ID"), 2);
    s.retry_deleted_word("我的ID", "963343", 4);
    s.retry_keys("963343");
    pick(&mut s, "我的歌");
    assert_eq!(s.engine.learner().choice_weight("~mix:963343", "我的ID"), 1);
    assert_eq!(s.engine.learner().choice_weight("~mix:wodeid", "我的ID"), 1);
}

#[test]
fn mixed_habits_obey_display_controls_and_can_be_deleted_and_restored() {
    let dir = std::env::temp_dir().join(format!("qj-mix-undo-{}", std::process::id()));
    std::fs::create_dir_all(&dir).unwrap();
    let mut s = session(Some(&dir));
    let keys = "963343";
    for _ in 0..2 {
        s.engine
            .learner_mut()
            .record_choice("~mix:wodeid", "~mix:963343", "我的ID");
    }
    let position = |s: &mut Session| {
        s.retry_keys(keys)
            .candidates
            .iter()
            .position(|c| c.text == "我的ID")
    };
    assert_eq!(position(&mut s), Some(0));
    s.engine.set_chinese_first(true);
    assert_ne!(position(&mut s), Some(0));
    s.engine.set_chinese_first(false);
    s.engine.set_english_in_chinese(false);
    assert_eq!(position(&mut s), None);
    s.engine.set_english_in_chinese(true);
    s.engine.set_learning(false);
    assert_eq!(position(&mut s), None);
    s.engine.set_learning(true);
    s.reset();
    let delete = serde_json::json!({"op":"delete","item":{"kind":"chosen","word":"我的ID"}});
    let undo = s.manage_habits(delete).unwrap();
    assert_eq!(position(&mut s), None);
    s.manage_habits(undo).unwrap();
    assert_eq!(position(&mut s), Some(0));
    assert_eq!(s.engine.learner().choice_weight("~mix:wodeid", "我的ID"), 2);
    s.reset();
    drop(s);
    std::fs::remove_dir_all(dir).unwrap();
}
