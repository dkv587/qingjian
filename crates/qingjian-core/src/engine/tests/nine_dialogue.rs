//! 九键口语短句与低分备选。模拟固定的候选分差，不依赖随包词频。
use super::WordLearner;
use crate::nine_key::Keypad;
use crate::sentence::LanguageModel;
use crate::{Candidate, CandidateKind, Engine};
use qingjian_dictionary::Dictionary;

struct Model;

impl LanguageModel for Model {
    fn log_prob(&self, previous: Option<&str>, word: &str) -> Option<f64> {
        match (previous, word) {
            (Some("收到了"), "</s>") => Some(-2.0),
            (Some("受到了"), "</s>") => Some(-6.0),
            (Some("受到了"), "帮助") => Some(-1.0),
            (Some("饭" | "拟"), "好" | "好了") => Some(-2.0),
            (Some("好"), "饭") => Some(-5.5),
            (Some("订"), "车票") => Some(-1.0),
            (_, "收到了") => Some(-4.3),
            (_, "饭") => Some(-8.5),
            (_, "洗碗") => Some(-6.0),
            (_, "忙") => Some(-4.6),
            (_, "订") => Some(-8.5),
            (_, "车票") => Some(-6.0),
            (
                _,
                "受到了" | "帮助" | "但" | "好" | "好了" | "好了吗" | "你" | "拟" | "你来" | "一碗"
                | "我想" | "定" | "一张" | "一张车票" | "刚才" | "在" | "南海",
            ) => Some(-4.0),
            _ => None,
        }
    }
}

fn keyboard(words: &str) -> Engine {
    let mut e = Engine::new(Dictionary::parse(words).unwrap()).with_language_model(Box::new(Model));
    e.set_nine_key(true);
    e
}

fn input(e: &mut Engine, spelling: &str) -> Vec<Candidate> {
    e.set_input(&Keypad::Nine.codes(spelling));
    e.query().unwrap().candidates.items
}

#[test]
fn standalone_reply_does_not_rewrite_a_longer_phrase_or_learned_pick() {
    let mut e = keyboard(
        "收到啦\tshou dao la\t100\n收到了\tshou dao le\t3000\n受到了\tshou dao le\t3000\n帮助\tbang zhu\t3000\n",
    );
    assert_eq!(input(&mut e, "shoudaole")[0].text, "收到了");
    assert_eq!(input(&mut e, "shoudaolebangzhu")[0].text, "受到了帮助");
    let mut e = e.with_learner(Box::<WordLearner>::default());
    e.learner_mut().record_choice("shoudaole", "", "受到了");
    assert_eq!(input(&mut e, "shoudaole")[0].text, "受到了");
}

#[test]
fn question_recovers_an_alternative_before_the_shared_ending() {
    let words = "但\tdan\t5000\n饭\tfan\t1000\n好了吗\thao le ma\t4000\n";
    let mut e = keyboard(words);
    let rows = input(&mut e, "fanhaolema");
    assert_eq!(rows[0].text, "饭好了吗");
    assert!(rows.iter().any(|c| c.text == "但好了吗"));
    assert_eq!(e.commit(&rows[0]), "饭好了吗");
    assert_eq!(e.chain.context().earlier, Some("饭"));
    assert_eq!(e.chain.previous(), Some("好了吗"));

    let mut e = keyboard(words).with_learner(Box::<WordLearner>::default());
    e.learner_mut().record_choice("danhaolema", "", "但好了吗");
    assert_eq!(input(&mut e, "fanhaolema")[0].text, "但好了吗");
    e.set_blocked_words(vec!["饭".into()]);
    assert!(
        input(&mut e, "fanhaolema")
            .iter()
            .all(|c| !c.text.contains('饭'))
    );
}

#[test]
fn one_way_signal_does_not_outweigh_a_common_question() {
    let mut e = keyboard("你\tni\t5000\n拟\tni\t1000\n好了吗\thao le ma\t4000\n");
    assert_eq!(input(&mut e, "nihaolema")[0].text, "你好了吗");
}

#[test]
fn a_chore_and_a_measure_word_retain_the_original_alternatives() {
    let mut e = keyboard("你来\tni lai\t5000\n一碗\tyi wan\t5000\n洗碗\txi wan\t2000\n");
    let rows = input(&mut e, "nilaixiwan");
    assert_eq!(rows[0].text, "你来洗碗");
    assert!(rows.iter().any(|c| c.text == "你来一碗"));
    for tail in [
        "一张\tyi zhang\t3000\n车票\tche piao\t3000\n",
        "一张车票\tyi zhang che piao\t3000\n",
    ] {
        let mut e = keyboard(&format!(
            "我想\two xiang\t4000\n定\tding\t3000\n订\tding\t2000\n{tail}"
        ));
        let rows = input(&mut e, "woxiangdingyizhangchepiao");
        assert!(rows.iter().any(|c| c.text == "我想订一张车票"));
    }
}

#[test]
fn nearby_complete_reading_is_preferred_only_when_available() {
    let mut e =
        keyboard("刚才\tgang cai\t5000\n在\tzai\t5000\n南海\tnan hai\t3000\n忙\tmang\t2000\n");
    let rows = input(&mut e, "gangcaizaimang");
    assert_eq!(rows[0].text, "刚才在忙");
    assert_eq!(rows[0].syllables.last().unwrap(), "mang");
    assert_eq!(rows[0].kind, CandidateKind::Sentence);
    assert_eq!(input(&mut e, "gangcaizainanhai")[0].text, "刚才在南海");
    e.set_blocked_words(vec!["忙".into()]);
    assert_eq!(input(&mut e, "gangcaizaimang")[0].text, "刚才在南海");
}
