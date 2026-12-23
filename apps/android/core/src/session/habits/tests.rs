//! 用真实九键查询验证重选和设置页共用的学习数据。
use crate::Session;
use qingjian_core::{Engine, nine_key::Keypad};
use qingjian_dictionary::Dictionary;
use qingjian_learning::FrequencyLearner;
use serde_json::json;
use std::path::Path;

fn session(dir: Option<&Path>) -> Session {
    let dict = Dictionary::parse("你\tni\t900\n米\tmi\t300\n好\thao\t800\n号\thao\t600\n你好\tni hao\t1000\n你们\tni men\t900\n").unwrap();
    let learner = dir
        .map(|dir| FrequencyLearner::from_path(dir.join("user.tsv")).unwrap())
        .unwrap_or_default();
    let mut s = Session::new(
        Engine::new(dict).with_learner(Box::new(learner)),
        Default::default(),
        Default::default(),
        dir.unwrap_or(Path::new("")).to_owned(),
    );
    s.set_nine_key(Some(Keypad::Nine));
    s
}

fn choose(s: &mut Session, word: &str) -> String {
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

#[test]
fn retry_recognizes_another_reading_of_the_same_digits() {
    let mut s = session(None);
    for _ in 0..2 {
        s.retry_keys("64");
        choose(&mut s, "你");
    }
    assert_eq!(s.engine.learner().weight("你"), 2);
    s.retry_keys("64");
    s.retry_deleted_word("你", "64", 1);
    choose(&mut s, "米");
    assert_eq!(s.engine.learner().weight("你"), 1);
    assert_eq!(s.engine.learner().weight("米"), 1);
    assert_eq!(s.engine.learner().choice_weight("ni", "你"), 1);
}

#[test]
fn retry_cancel_or_different_keys_do_not_penalize_prior_choices() {
    let mut s = session(None);
    s.retry_keys("64");
    choose(&mut s, "你");
    s.retry_keys("64");
    s.retry_deleted_word("你", "64", 1);
    s.clear();
    s.retry_keys("64");
    choose(&mut s, "米");
    assert_eq!(s.engine.learner().weight("你"), 1);
    s.retry_deleted_word("米", "64", 1);
    s.retry_keys("426");
    choose(&mut s, "好");
    assert_eq!(s.engine.learner().weight("米"), 1);
}

#[test]
fn replacing_a_verified_suffix_retracts_only_the_previous_phrase() {
    let mut s = session(None);
    s.retry_keys("64426");
    let keys = choose(&mut s, "你好");
    assert_eq!(s.engine.learner().weight("你好"), 1);
    s.follow_ups = true;
    s.after_commit = Some("你好".into());
    s.complete_at_cursor("你", true);
    s.retry_deleted_word("你好", &keys, 1);
    s.retry_keys("426");
    choose(&mut s, "号");
    assert_eq!(s.engine.learner().weight("你好"), 0);
    assert_eq!(s.engine.learner().weight("号"), 1);
}

#[test]
fn blocked_words_and_priority_undo_use_the_same_files_with_or_without_an_ime() {
    let dir = std::env::temp_dir().join(format!("qingjian-habits-{}", std::process::id()));
    std::fs::create_dir_all(&dir).unwrap();
    let mut s = session(Some(&dir));
    let index = s
        .retry_keys("64")
        .candidates
        .iter()
        .position(|c| c.text == "米")
        .unwrap();
    assert_eq!(s.set_priority(index, 1).candidates[0].text, "米");
    let frame = s.block_candidate(0);
    assert!(frame.candidates.iter().all(|c| c.text != "米"));
    let list = s.manage_habits(json!({"op":"list"})).unwrap();
    assert_eq!(list.as_array().unwrap().len(), 2);
    let unblock = json!({"op":"change","item":{"scope":"blocked","word":"米"},"from":-2,"to":0});
    let undo = s.manage_habits(unblock.clone()).unwrap();
    assert!(s.manage_habits(unblock).is_none());
    assert_eq!(s.refresh(String::new()).candidates[0].text, "米");
    s.reset();
    drop(s);
    Session::stored_habits(&dir, undo).unwrap();
    let mut s = session(Some(&dir));
    assert!(s.retry_keys("64").candidates.iter().all(|c| c.text != "米"));
    choose(&mut s, "你");
    let remove = json!({"op":"delete","item":{"kind":"chosen","word":"你"}});
    let undo = s.manage_habits(remove).unwrap();
    assert_eq!(s.engine.learner().weight("你"), 0);
    s.reset();
    drop(s);
    Session::stored_habits(&dir, undo).unwrap();
    let s = session(Some(&dir));
    assert_eq!(s.engine.learner().weight("你"), 1);
    std::fs::remove_dir_all(dir).unwrap();
}

#[test]
fn private_input_cannot_change_a_learned_word() {
    let mut s = session(None);
    s.retry_keys("64");
    choose(&mut s, "你");
    s.set_private(true);
    s.push('6');
    let frame = s.push('4');
    let index = frame
        .candidates
        .iter()
        .position(|c| c.text == "你")
        .unwrap();
    assert!(!frame.candidates[index].forgettable);
    assert!(frame.candidates[index].priority.is_none());
    s.forget(index);
    s.set_private(false);
    assert_eq!(s.engine.learner().weight("你"), 1);
}

#[test]
fn blocking_an_exact_word_keeps_longer_phrases_and_previous_pin() {
    let mut s = session(None);
    assert!(s.priorities.change("blocked", "你", 0, -2));
    assert!(s.priorities.change("Nine:64", "你", 0, 1));
    assert!(!s.priorities.change("Nine:64", "米", 0, 1));
    let frame = s.retry_keys("64426");
    assert!(frame.candidates.iter().any(|c| c.text == "你好"));
    assert!(frame.candidates.iter().all(|c| c.text != "你"));
    s.clear();
    assert!(s.priorities.change("blocked", "你", -2, 0));
    assert_eq!(s.retry_keys("64").candidates[0].text, "你");
}

fn feedback_session() -> Session {
    let main = Dictionary::parse("指导\tzhi dao\t900\n知道\tzhi dao\t700\n指\tzhi\t800\n直到\tzhi dao\t600\n海内\thai nei\t1000\n交易\tjiao yi\t1000\n中心\tzhong xin\t900\n").unwrap();
    let mut extra = Dictionary::parse("还没\thai mei\t100\n").unwrap();
    extra.set_secondary(true);
    let mut engine = Engine::new(main).with_learner(Box::new(FrequencyLearner::default()));
    engine.set_extra_dictionaries(vec![extra]);
    for _ in 0..6 {
        engine.learner_mut().record_choice("zhidao", "", "指导");
    }
    let mut s = Session::new(
        engine,
        Default::default(),
        Default::default(),
        Default::default(),
    );
    s.set_nine_key(Some(Keypad::Nine));
    s.follow_ups = false;
    s
}

fn type_keys(s: &mut Session, digits: &str) {
    for key in digits.chars() {
        s.push(key);
    }
}

#[test]
fn two_skips_weaken_only_the_displayed_choice_and_retry_restores_it() {
    let mut s = feedback_session();
    for expected in [6, 3] {
        type_keys(&mut s, "944326");
        assert_eq!(s.candidates.items[0].text, "指导");
        choose(&mut s, "知道");
        assert_eq!(s.engine.learner().choice_weight("zhidao", "指导"), expected);
    }
    s.retry_keys("944326");
    s.retry_deleted_word("知道", "944326", 2);
    choose(&mut s, "指导");
    assert_eq!(s.engine.learner().choice_weight("zhidao", "指导"), 7);
    assert_eq!(s.engine.learner().choice_weight("zhidao", "知道"), 1);
}

#[test]
fn pin_private_field_and_mixed_choices_do_not_weaken_the_lead() {
    let mut s = feedback_session();
    for word in ["知道", "直到"] {
        type_keys(&mut s, "944326");
        choose(&mut s, word);
    }
    assert_eq!(s.engine.learner().choice_weight("zhidao", "指导"), 6);
    type_keys(&mut s, "944326");
    assert!(s.priorities.set(&s.engine, &s.candidates.items[0], 1));
    for _ in 0..2 {
        choose(&mut s, "知道");
        type_keys(&mut s, "944326");
    }
    assert_eq!(s.engine.learner().choice_weight("zhidao", "指导"), 6);
    let mut s = feedback_session();
    s.set_private(true);
    for _ in 0..2 {
        type_keys(&mut s, "944326");
        choose(&mut s, "知道");
    }
    assert_eq!(s.engine.learner().choice_weight("zhidao", "指导"), 6);
    assert_eq!(s.engine.learner().choice_weight("zhidao", "知道"), 0);
}

#[test]
fn only_a_repeated_full_reading_lifts_the_secondary_word() {
    let mut s = feedback_session();
    for _ in 0..2 {
        type_keys(&mut s, "424634");
        assert_eq!(s.candidates.items[0].text, "海内");
        choose(&mut s, "还没");
    }
    type_keys(&mut s, "424634");
    assert_eq!(s.candidates.items[0].text, "还没");
    s.clear();
    s.retry_keys("hai'634");
    assert_eq!(s.candidates.items[0].text, "还没");
    s.clear();
    s.retry_keys("hai'nei");
    assert_eq!(s.candidates.items[0].text, "海内");
}

#[test]
fn sentence_is_provisional_but_manual_split_is_intentional() {
    let keys = Keypad::Nine.codes("jiaoyizhongxin");
    let mut s = feedback_session();
    type_keys(&mut s, &keys);
    choose(&mut s, "交易中心");
    assert!(s.engine.learner().is_auto_user_word("交易中心"));
    assert_eq!(
        s.engine
            .learner()
            .choice_weight("jiaoyizhongxin", "交易中心"),
        0
    );
    let mut s = feedback_session();
    type_keys(&mut s, &keys);
    let first = s
        .candidates
        .items
        .iter()
        .position(|c| c.text == "交易")
        .unwrap();
    assert!(s.select(first).commit.is_empty());
    assert_eq!(s.engine.held_text(), "交易");
    let second = s
        .candidates
        .items
        .iter()
        .position(|c| c.text == "中心")
        .unwrap();
    assert_eq!(s.select(second).commit, "交易中心");
    assert!(!s.engine.learner().is_auto_user_word("交易中心"));
    assert!(
        s.engine
            .learner()
            .choice_weight("jiaoyizhongxin", "交易中心")
            > 0
    );
}

#[test]
fn disabled_learning_and_breaking_the_chain_prevent_negative_feedback() {
    let mut s = feedback_session();
    for _ in 0..2 {
        type_keys(&mut s, "944326");
        choose(&mut s, "知道");
        s.engine.break_chain();
    }
    assert_eq!(s.engine.learner().choice_weight("zhidao", "指导"), 6);
    s.engine.set_learning(false);
    for _ in 0..2 {
        type_keys(&mut s, "944326");
        choose(&mut s, "知道");
    }
    assert_eq!(s.engine.learner().choice_weight("zhidao", "指导"), 6);
    assert_eq!(s.engine.learner().choice_weight("zhidao", "知道"), 2);
}

#[test]
fn dictation_reads_only_confirmed_words_and_respects_learning() {
    let mut s = session(None);
    let cmd = json!({"op":"dictation"});
    let learner = s.engine.learner_mut();
    learner.learn_word("张宁", &["zhang".into(), "ning".into()]);
    learner.learn_auto_word("青简云", &["qing".into(), "jian".into(), "yun".into()]);
    learner.learn_word("张三", &["zhang".into(), "san".into()]);
    learner.record_choice("ceshi", "", "测试");
    assert_eq!(s.manage_habits(cmd.clone()).unwrap()["words"], "张宁");
    s.set_private(true);
    assert!(s.manage_habits(cmd.clone()).is_none());
    s.set_private(false);
    s.engine.set_learning(false);
    assert!(s.manage_habits(cmd.clone()).is_none());
    s.engine.set_learning(true);
    assert_eq!(s.manage_habits(cmd.clone()).unwrap()["words"], "张宁");
    assert!(s.priorities.change("blocked", "张宁", 0, -2));
    assert_eq!(s.manage_habits(cmd).unwrap()["words"], "");
}
