//! 九键的局部线索只在完整路径间生效。用同码词构造固定分差，不依赖随包模型版本。
use super::WordLearner;
use crate::nine_key::Keypad;
use crate::sentence::LanguageModel;
use crate::{Candidate, CandidateKind, Contact, Engine};
use qingjian_dictionary::Dictionary;

struct Model;

impl LanguageModel for Model {
    fn log_prob(&self, previous: Option<&str>, word: &str) -> Option<f64> {
        match (previous, word) {
            (Some("难忘" | "美好时光"), "回忆") => Some(-1.0),
            (_, "回忆" | "见" | "瓶水") => Some(-5.0),
            (_, "有点堵") => Some(-9.1),
            (
                _,
                "难忘" | "美好" | "时光" | "美好时光" | "会议" | "的" | "周末" | "三点" | "连"
                | "帮忙" | "带" | "清水" | "路口" | "有调度",
            ) => Some(-4.0),
            _ => None,
        }
    }
}

fn keyboard() -> Engine {
    let words = concat!(
        "周末\tzhou mo\t3000\n三点\tsan dian\t3000\n连\tlian\t3000\n见\tjian\t2000\n",
        "帮忙\tbang mang\t3000\n带\tdai\t3000\n清水\tqing shui\t3000\n瓶水\tping shui\t2000\n",
        "路口\tlu kou\t3000\n有调度\tyou diao du\t3000\n有点堵\tyou dian du\t2000\n",
        "会议\thui yi\t3000\n回忆\thui yi\t2000\n",
    );
    let mut engine =
        Engine::new(Dictionary::parse(words).unwrap()).with_language_model(Box::new(Model));
    engine.set_nine_key(true);
    engine
}

fn input(e: &mut Engine, letters: &str) -> Vec<Candidate> {
    e.set_input(&Keypad::Nine.codes(letters));
    e.query().unwrap().candidates.items
}

#[test]
fn full_readings_preserve_alternatives_and_commit_the_winning_words() {
    for (spelling, expected, other, last) in [
        ("zhoumosandianjian", "周末三点见", "周末三点连", "见"),
        ("bangmangdaipingshui", "帮忙带瓶水", "帮忙带清水", "瓶水"),
        ("lukouyoudiandu", "路口有点堵", "路口有调度", "有点堵"),
    ] {
        let mut e = keyboard();
        let rows = input(&mut e, spelling);
        assert_eq!(rows[0].text, expected);
        assert_eq!(rows[0].kind, CandidateKind::Sentence);
        assert!(rows.iter().any(|row| row.text == other));
        assert_eq!(e.commit(&rows[0]), expected);
        assert_eq!(e.chain.previous(), Some(last));
    }
}

#[test]
fn blocked_learned_and_pinned_readings_override_local_usage() {
    let mut e = keyboard().with_learner(Box::<WordLearner>::default());
    e.learner_mut()
        .record_choice("bangmangdaiqingshui", "", "帮忙带清水");
    assert_eq!(input(&mut e, "bangmangdaipingshui")[0].text, "帮忙带清水");
    let mut e = keyboard();
    e.set_blocked_words(vec!["有点堵".into()]);
    assert!(
        input(&mut e, "lukouyoudiandu")
            .iter()
            .all(|c| !c.text.contains("有点堵"))
    );
    let mut e = keyboard();
    e.set_input(&Keypad::Nine.codes("zhoumosandianjian"));
    for syllable in ["zhou", "mo", "san", "dian", "lian"] {
        assert!(e.pin_nine_key(syllable));
    }
    assert_eq!(e.query().unwrap().candidates.items[0].text, "周末三点连");
}

#[test]
fn modifier_and_pair_must_come_from_the_current_chain() {
    for parts in [&["难忘的"][..], &["难忘", "的"], &["美好", "时光"]] {
        let mut e = keyboard();
        for part in parts {
            e.commit_follow_up(part);
        }
        assert_eq!(input(&mut e, "huiyi")[0].text, "回忆");
        e.clear();
        e.verify_nine_context("别处");
        assert_eq!(input(&mut e, "huiyi")[0].text, "会议");
    }
    let mut e = keyboard();
    e.commit_follow_up("时光");
    assert_eq!(input(&mut e, "huiyi")[0].text, "会议");
}

#[test]
fn modifier_does_not_bypass_privacy_filters_or_an_explicit_pick() {
    for case in ["private", "blocked", "contact", "picked"] {
        let mut e = keyboard().with_learner(Box::<WordLearner>::default());
        e.commit_follow_up("难忘的");
        match case {
            "private" => e.set_private(true),
            "blocked" => e.set_blocked_words(vec!["难忘".into()]),
            "contact" => {
                e.set_contacts(&[Contact {
                    name: "难忘".into(),
                    details: Vec::new(),
                }]);
            }
            _ => e.learner_mut().record_choice("huiyi", "", "会议"),
        }
        assert_eq!(input(&mut e, "huiyi")[0].text, "会议", "{case}");
    }
}
