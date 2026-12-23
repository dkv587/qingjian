//! 九键整句搭配、跨上屏分词及补充词回退。使用小词表隔离模型版本和个人学习。
use super::WordLearner;
use crate::nine_key::Keypad;
use crate::sentence::LanguageModel;
use crate::{Candidate, Engine};
use qingjian_dictionary::Dictionary;

struct Local;

impl LanguageModel for Local {
    fn log_prob(&self, previous: Option<&str>, word: &str) -> Option<f64> {
        match (previous, word) {
            (Some("订"), "机票") => Some(-1.0),
            (Some("请发"), "个") => Some(-2.0),
            (Some("明天"), "再") | (Some("再"), "聊") => Some(-1.0),
            (Some("聊"), "</s>") => Some(-1.0),
            (None, "珍贵的回忆") => Some(-7.0),
            (_, "订" | "发" | "回忆") => Some(-5.6),
            (
                _,
                "定" | "机票" | "一张" | "现在" | "法" | "个" | "地址" | "请" | "请发" | "珍贵"
                | "的" | "珍贵的" | "会议" | "再" | "聊" | "再见" | "外交" | "在建" | "外教"
                | "明天",
            ) => Some(-5.0),
            _ => None,
        }
    }
}

fn keyboard() -> Engine {
    let dict = Dictionary::parse(concat!(
        "订\tding\t2000\n定\tding\t3000\n一张\tyi zhang\t3000\n机票\tji piao\t2000\n现在\txian zai\t3000\n",
        "法\tfa\t4000\n发\tfa\t3000\n个\tge\t3000\n地址\tdi zhi\t3000\n",
        "会议\thui yi\t3000\n回忆\thui yi\t2000\n",
        "再见\tzai jian\t4000\n外交\twai jiao\t3000\n在建\tzai jian\t3000\n外教\twai jiao\t3000\n"
    )).unwrap();
    let mut e = Engine::new(dict).with_language_model(Box::new(Local));
    e.set_nine_key(true);
    e
}

fn type_keys(e: &mut Engine, spelling: &str) -> Vec<Candidate> {
    e.set_input(&Keypad::Nine.codes(spelling));
    e.query().unwrap().candidates.items
}

#[test]
fn measure_word_does_not_hide_a_verb_object_pair() {
    let mut e = keyboard();
    let rows = type_keys(&mut e, "dingyizhangjipiao");
    assert_eq!(rows[0].text, "订一张机票");
    assert!(rows.iter().any(|c| c.text == "定一张机票"));
    assert_eq!(e.commit(&rows[0]), "订一张机票");
    assert_eq!(e.chain.context().earlier, Some("一张"));
    assert_eq!(e.chain.previous(), Some("机票"));
}

#[test]
fn unconnected_words_and_explicit_choices_keep_the_lead() {
    let mut e = keyboard().with_learner(Box::<WordLearner>::default());
    assert_eq!(type_keys(&mut e, "dingxianzaijipiao")[0].text, "定现在机票");
    e.clear();
    e.learner_mut()
        .record_choice("dingyizhangjipiao", "", "定一张机票");
    assert_eq!(type_keys(&mut e, "dingyizhangjipiao")[0].text, "定一张机票");
}

#[test]
fn both_commits_must_match_for_a_combined_prefix() {
    for (before, goal) in [("珍贵的", "回忆"), ("别的", "会议")] {
        let mut e = keyboard();
        e.commit_follow_up("珍贵");
        e.commit_follow_up("的");
        e.verify_nine_context(before);
        assert_eq!(type_keys(&mut e, "huiyi")[0].text, goal);
    }
    let mut e = keyboard();
    e.set_blocked_words(vec!["珍贵的".into()]);
    e.commit_follow_up("珍贵");
    e.commit_follow_up("的");
    assert_eq!(type_keys(&mut e, "huiyi")[0].text, "会议");
}

#[test]
fn previous_commit_can_disambiguate_the_second_word() {
    let mut e = keyboard();
    assert_eq!(type_keys(&mut e, "fagedizhi")[0].text, "法个地址");
    e.clear();
    e.commit_follow_up("请");
    assert_eq!(type_keys(&mut e, "fagedizhi")[0].text, "发个地址");
    e.clear();
    e.set_private(true);
    e.commit_follow_up("请");
    assert_eq!(type_keys(&mut e, "fagedizhi")[0].text, "法个地址");
}

#[test]
fn split_secondary_word_is_only_an_alternative_and_needs_both_links() {
    let mut e = keyboard();
    let mut extra = Dictionary::parse("再聊\tzai liao\t100\n").unwrap();
    extra.set_secondary(true);
    e.set_extra_dictionaries(vec![extra]);
    let old = type_keys(&mut e, "zailiao");
    assert!(old.iter().position(|c| c.text == "再聊").unwrap() > 2);
    e.clear();
    e.commit_follow_up("明天");
    let rows = type_keys(&mut e, "zailiao");
    assert_eq!(rows[..2], old[..2]);
    assert_eq!(rows[2].text, "再聊");
    assert_eq!(rows.iter().filter(|c| c.text == "再聊").count(), 1);
    e.clear();
    e.break_chain();
    e.commit_follow_up("现在");
    assert_eq!(type_keys(&mut e, "zailiao"), old);
}

#[test]
fn blocked_part_of_a_sentence_does_not_displace_the_original() {
    let mut e = keyboard();
    e.set_blocked_words(vec!["订一张".into()]);
    let rows = type_keys(&mut e, "dingyizhangjipiao");
    assert_eq!(rows[0].text, "定一张机票");
    assert!(rows.iter().all(|c| !c.text.contains("订一张")));
}
