//! 同码整句的语境选择、末词重新接续与上屏回查。分差固定，不使用个人输入数据。
use super::WordLearner;
use crate::nine_key::Keypad;
use crate::sentence::LanguageModel;
use crate::{Candidate, CandidateKind, Engine};
use qingjian_dictionary::Dictionary;

struct Model;

impl LanguageModel for Model {
    fn log_prob(&self, previous: Option<&str>, word: &str) -> Option<f64> {
        match (previous, word) {
            (Some("受到了"), "帮助") => Some(-1.0),
            (_, "收到了" | "给猫") => Some(-5.0),
            (_, "谢谢" | "喂饭") => Some(-6.0),
            (_, "太小" | "穿着" | "我" | "等会儿" | "你" | "发" | "我从" | "口" | "进去") => {
                Some(-3.0)
            }
            (_, "这叫" | "放" | "那个") => Some(-4.0),
            (_, "这件" | "哪个") => Some(-7.0),
            (_, "收了吗" | "改好了") => Some(-12.0),
            (
                _,
                "衣服" | "你又" | "瘦了吗" | "文件" | "还好了" | "受到了" | "帮助" | "这些"
                | "记得" | "黑猫" | "味道",
            ) => Some(-4.0),
            _ => None,
        }
    }
}

fn keyboard() -> Engine {
    let dict = Dictionary::parse(concat!(
        "这件\tzhe jian\t2000\n这叫\tzhe jiao\t5000\n我\two\t5000\n穿着\tchuan zhe\t3000\n太小\ttai xiao\t4000\n",
        "等会儿\tdeng hui er\t5000\n你\tni\t5000\n发\tfa\t3000\n放\tfang\t4000\n",
        "我从\two cong\t5000\n那个\tna ge\t5000\n哪个\tna ge\t3000\n口\tkou\t5000\n进去\tjin qu\t5000\n",
        "衣服\tyi fu\t5000\n你又\tni you\t5000\n瘦了吗\tshou le ma\t5000\n收了吗\tshou le ma\t2000\n",
        "文件\twen jian\t5000\n改好了\tgai hao le\t2000\n还好了\thai hao le\t5000\n",
        "收到了\tshou dao le\t3000\n受到了\tshou dao le\t4000\n帮助\tbang zhu\t3000\n",
        "这些\tzhe xie\t6000\n谢谢\txie xie\t2000\n记得\tji de\t2000\n",
        "给猫\tgei mao\t2000\n黑猫\thei mao\t3000\n喂饭\twei fan\t2000\n味道\twei dao\t4000\n"
    )).unwrap();
    let mut e = Engine::new(dict).with_language_model(Box::new(Model));
    e.set_nine_key(true);
    e
}

fn input(e: &mut Engine, letters: &str) -> Vec<Candidate> {
    e.set_input(&Keypad::Nine.codes(letters));
    e.query().unwrap().candidates.items
}

#[test]
fn a_completed_action_requires_a_compatible_object() {
    let mut e = keyboard();
    let rows = input(&mut e, "yifushoulema");
    assert_eq!(rows[0].text, "衣服收了吗");
    assert!(rows.iter().any(|c| c.text == "衣服瘦了吗"));
    assert_eq!(input(&mut e, "niyoushoulema")[0].text, "你又瘦了吗");
    assert_eq!(input(&mut e, "wenjiangaihaole")[0].text, "文件改好了");
}

#[test]
fn reconnecting_two_alternatives_preserves_reading_and_commit_history() {
    for (letters, expected, previous, last) in [
        ("shoudaolexiexie", "收到了谢谢", "收到了", "谢谢"),
        ("jidegeimaoweifan", "记得给猫喂饭", "给猫", "喂饭"),
    ] {
        let mut e = keyboard();
        let rows = input(&mut e, letters);
        assert_eq!(rows[0].text, expected);
        assert_eq!(rows[0].kind, CandidateKind::Sentence);
        assert_eq!(rows[0].syllables.concat(), letters);
        assert_eq!(rows.iter().filter(|c| c.text == expected).count(), 1);
        assert_eq!(e.commit(&rows[0]), expected);
        assert!(e.composition().is_empty());
        assert_eq!(e.chain.context().earlier, Some(previous));
        assert_eq!(e.chain.previous(), Some(last));
    }
    assert_eq!(
        input(&mut keyboard(), "shoudaolebangzhu")[0].text,
        "受到了帮助"
    );
}

#[test]
fn learning_a_reply_does_not_override_a_different_object() {
    let mut e = keyboard().with_learner(Box::<WordLearner>::default());
    for _ in 0..3 {
        let rows = input(&mut e, "shoudaolexiexie");
        assert_eq!(e.commit(&rows[0]), "收到了谢谢");
        e.break_chain();
        assert_eq!(input(&mut e, "shoudaolebangzhu")[0].text, "受到了帮助");
        e.clear();
    }
}

#[test]
fn a_blocked_or_incomplete_combination_is_not_offered_as_an_exact_match() {
    let mut e = keyboard();
    e.set_blocked_words(vec!["收到了谢谢".into()]);
    assert!(
        input(&mut e, "shoudaolexiexie")
            .iter()
            .all(|c| c.text != "收到了谢谢")
    );
    e.set_blocked_words(Vec::new());
    let rows = input(&mut e, "shoudaolexiex");
    assert!(
        rows.iter()
            .skip(1)
            .all(|c| c.kind != CandidateKind::Sentence)
    );
}

#[test]
fn pinned_syllables_and_previous_explicit_selections_take_priority() {
    let mut e = keyboard().with_learner(Box::<WordLearner>::default());
    e.learner_mut()
        .record_choice("yifushoulema", "", "衣服瘦了吗");
    assert_eq!(input(&mut e, "yifushoulema")[0].text, "衣服瘦了吗");
    let mut e = keyboard();
    e.set_input(&Keypad::Nine.codes("wenjianhaihaole"));
    for syllable in ["wen", "jian", "hai"] {
        assert!(e.pin_nine_key(syllable));
    }
    assert_eq!(e.query().unwrap().candidates.items[0].text, "文件还好了");
}

#[test]
fn a_distant_topic_can_change_without_losing_the_original_path() {
    let mut e = keyboard();
    let rows = input(&mut e, "zhejianwochuanzhetaixiao");
    assert_eq!(rows[0].text, "这件我穿着太小");
    assert_eq!(rows[0].syllables.concat(), "zhejianwochuanzhetaixiao");
    assert_eq!(
        rows.iter().filter(|c| c.text == "这件我穿着太小").count(),
        1
    );
    assert!(rows.iter().any(|c| c.text == "这叫我穿着太小"));
    assert_eq!(e.commit(&rows[0]), "这件我穿着太小");
    assert_eq!(e.chain.context().earlier, Some("穿着"));
    assert_eq!(e.chain.previous(), Some("太小"));
}

#[test]
fn ambiguous_actions_and_demonstratives_keep_the_first_choice() {
    for (letters, first, extra) in [
        ("denghuierfani", "等会儿放", "等会儿发你"),
        ("wocongnagekoujinqu", "我从那个口进去", "我从哪个口进去"),
    ] {
        let mut e = keyboard();
        let rows = input(&mut e, letters);
        assert_eq!(rows[0].text, first);
        let alt = rows
            .iter()
            .find(|c| c.text == extra)
            .unwrap_or_else(|| panic!("{extra} missing in {rows:?}"));
        assert_eq!(alt.syllables.concat(), letters);
        assert_eq!(e.commit(alt), extra);
        assert!(e.composition().is_empty());
    }
}

#[test]
fn topic_recovery_respects_choices_blocks_and_incomplete_keys() {
    let mut learned = WordLearner::default();
    learned
        .choices
        .insert("zhejiaowochuanzhetaixiao\t这叫我穿着太小".to_owned(), 2);
    let mut e = keyboard().with_learner(Box::new(learned));
    let letters = "zhejianwochuanzhetaixiao";
    let rows = input(&mut e, letters);
    assert_eq!(rows[0].text, "这叫我穿着太小");
    assert!(rows.iter().any(|c| c.text == "这件我穿着太小"));
    e.set_blocked_words(vec!["这件我".to_owned()]);
    assert!(
        !input(&mut e, letters)
            .iter()
            .any(|c| c.text == "这件我穿着太小")
    );
    e.set_blocked_words(Vec::new());
    assert!(
        !input(&mut e, "zhejianwochuanzhetaixi")
            .iter()
            .skip(1)
            .any(|c| c.text == "这件我穿着太小")
    );
}
