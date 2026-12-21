//! 确认整句时复用词频学习与用户词，预览、禁学和被屏蔽的组合不写入。
use super::WordLearner;
use crate::Engine;
use crate::nine_key::repair::editable_alternatives;
use qingjian_dictionary::Dictionary;

fn engine() -> Engine {
    let mut e = Engine::new(
        Dictionary::parse("我去件\two qu jian\t20000\n去\tqu\t100\n取\tqu\t200\n见\tjian\t100\n")
            .unwrap(),
    )
    .with_learner(Box::new(WordLearner::default()));
    e.set_nine_key(true);
    e.set_input("96785426");
    e
}

#[test]
fn only_the_final_edited_sentence_is_learned() {
    let mut e = engine();
    let (_, changes) = editable_alternatives(&e, "96785426", "我去件", || false);
    let indices = [-1, 0, 0];
    e.set_blocked_words(vec!["取见".into()]);
    assert!(changes.apply(&mut e, "我去件", &indices).is_none());
    assert_eq!(e.composition().text(), "96785426");
    e.set_blocked_words(vec![]);
    assert_eq!(changes.apply(&mut e, "我去件", &indices).unwrap(), "我取见");
    assert_eq!(e.learner().choice_weight("woqujian", "我取见"), 1);
    assert_eq!(e.learner().choice_weight("woqujian", "我取件"), 0);
    e.set_input("96785426");
    let lead = e.query().unwrap().candidates.items.remove(0);
    assert_eq!(lead.text, "我取见");
    let mut edits = crate::nine_key::Edits::default();
    edits.include_lead(&e, &e.editable_lead(&lead).unwrap(), || false);
    assert_eq!(edits.rows[1], ["我去见"]);
}

#[test]
fn disabling_learning_or_private_mode_keeps_the_dictionary_unchanged() {
    for private in [true, false] {
        let mut e = engine();
        e.set_private(private);
        e.set_learning(private);
        let (_, changes) = editable_alternatives(&e, "96785426", "我去件", || false);
        assert_eq!(
            changes.apply(&mut e, "我去件", &[-1, 0, -1]).unwrap(),
            "我取件"
        );
        assert_eq!(e.learner().choice_weight("woqujian", "我取件"), 0);
    }
}
