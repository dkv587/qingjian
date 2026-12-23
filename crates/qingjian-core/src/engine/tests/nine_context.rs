//! 九键按完整键串重排、切换前文、句中备选与上屏时的读音回查。
use super::WordLearner;
use crate::nine_key::Keypad;
use crate::sentence::LanguageModel;
use crate::{Candidate, CandidateKind, Contact, Engine};
use qingjian_dictionary::Dictionary;

struct Model;

impl LanguageModel for Model {
    fn log_prob(&self, previous: Option<&str>, word: &str) -> Option<f64> {
        match (previous, word) {
            (Some("见"), "</s>") => Some(-1.0),
            (Some("连"), "</s>") => Some(-4.0),
            (_, "</s>") => None,
            (None, "童年回忆" | "参加会议") => Some(-4.0),
            (Some("美好"), "回忆") => Some(-1.0),
            (_, "见" | "回忆") => Some(-4.5),
            (_, "童年" | "美好" | "今天" | "晚上" | "连" | "会议" | "开始" | "参加") => {
                Some(-4.0)
            }
            _ => None,
        }
    }
}

fn keyboard() -> Engine {
    let words = "今天\tjin tian\t3000\n晚上\twan shang\t3000\n连\tlian\t4000\n见\tjian\t3500\n会议\thui yi\t3500\n回忆\thui yi\t3000\n开始\tkai shi\t4000\n童年\ttong nian\t3000\n参加\tcan jia\t3000\n美好\tmei hao\t4000\n";
    let mut e = Engine::new(Dictionary::parse(words).unwrap()).with_language_model(Box::new(Model));
    e.set_nine_key(true);
    e
}

fn input(e: &mut Engine, letters: &str) -> Vec<Candidate> {
    e.set_input(&Keypad::Nine.codes(letters));
    e.query().unwrap().candidates.items
}

#[test]
fn complete_endings_keep_the_original_for_explicit_selection() {
    let mut e = keyboard();
    let items = input(&mut e, "jintianwanshangjian");
    assert_eq!(items[0].text, "今天晚上见");
    let old = items.iter().find(|c| c.text == "今天晚上连").unwrap();
    assert_eq!(old.kind, CandidateKind::Sentence);
    assert_eq!(old.syllables.last().unwrap(), "lian");
    assert_eq!(e.commit(old), "今天晚上连");
    assert!(e.composition().is_empty());
    assert_eq!(e.chain.previous(), Some("连"));
}

#[test]
fn learned_lead_blocking_and_incomplete_final_syllables_are_respected() {
    let mut e = keyboard().with_learner(Box::<WordLearner>::default());
    e.learner_mut()
        .record_choice("jintianwanshanglian", "", "今天晚上连");
    assert_eq!(input(&mut e, "jintianwanshangjian")[0].text, "今天晚上连");
    e.set_blocked_words(vec!["今天晚上见".into()]);
    assert!(
        !input(&mut e, "jintianwanshangjian")
            .iter()
            .any(|c| c.text == "今天晚上见")
    );
    e.set_blocked_words(Vec::new());
    let items = input(&mut e, "jintianwanshangji");
    assert!(
        items
            .iter()
            .filter(|c| c.kind == CandidateKind::Sentence)
            .count()
            <= 1
    );
}

#[test]
fn alternatives_include_a_different_prefix_with_the_same_end() {
    let mut e = keyboard();
    let items = input(&mut e, "huiyikaishi");
    assert_eq!(items[0].text, "会议开始");
    let alt = items.iter().find(|c| c.text == "回忆开始").unwrap();
    assert_eq!(e.commit(alt), "回忆开始");
    assert_eq!(e.chain.context().earlier, Some("回忆"));
    assert_eq!(e.chain.previous(), Some("开始"));
}

#[test]
fn collocations_and_sentence_starts_use_the_last_selected_word() {
    for (word, goal) in [("童年", "回忆"), ("美好", "回忆"), ("参加", "会议")] {
        let mut e = keyboard();
        e.commit_follow_up(word);
        assert_eq!(input(&mut e, "huiyi")[0].text, goal);
        assert_eq!(input(&mut e, "huiyikaishi")[0].text, format!("{goal}开始"));
        assert_eq!(e.chain.previous(), Some(word));
    }
}

#[test]
fn stale_or_private_context_never_promotes_a_compound() {
    for before in ["", "上次", "美好童年", "童年。"] {
        let mut e = keyboard();
        e.commit_follow_up("童年");
        e.verify_nine_context(before);
        let expected = if before == "美好童年" {
            "回忆"
        } else {
            "会议"
        };
        assert_eq!(input(&mut e, "huiyi")[0].text, expected);
    }
    let mut e = keyboard();
    e.commit_follow_up("童年");
    e.set_private(true);
    assert_eq!(input(&mut e, "huiyi")[0].text, "会议");
    e.clear();
    e.set_private(false);
    assert_eq!(input(&mut e, "huiyi")[0].text, "会议");
}

#[test]
fn a_matching_last_word_alone_does_not_keep_a_different_context() {
    for (before, first) in [("美好童年", "回忆"), ("参加童年", "会议"), ("童年", "会议")]
    {
        let mut e = keyboard();
        e.commit_follow_up("美好");
        e.commit_follow_up("童年");
        e.verify_nine_context(before);
        assert_eq!(input(&mut e, "huiyi")[0].text, first);
    }
}

#[test]
fn contact_names_and_blocked_words_do_not_trigger_extra_context_scores() {
    for contact in [true, false] {
        let mut e = keyboard();
        e.commit_follow_up("童年");
        if contact {
            assert_eq!(
                e.set_contacts(&[Contact {
                    name: "童年".into(),
                    details: Vec::new(),
                }]),
                1
            );
        } else {
            e.set_blocked_words(vec!["童年".into()]);
        }
        assert_eq!(input(&mut e, "huiyi")[0].text, "会议");
        assert_eq!(input(&mut e, "huiyikaishi")[0].text, "会议开始");
    }
}

#[test]
fn explicit_choice_has_priority_over_the_context_bonus() {
    let mut e = keyboard().with_learner(Box::<WordLearner>::default());
    e.learner_mut().record_choice("huiyi", "", "会议");
    e.commit_follow_up("童年");
    assert_eq!(input(&mut e, "huiyi")[0].text, "会议");
}
