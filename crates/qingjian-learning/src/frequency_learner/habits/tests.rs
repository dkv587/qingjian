//! 删除、恢复要保留同音词、其他编码和新学到的词。
use super::{FrequencyLearner, Habit, HabitUndo};
use qingjian_core::{Learner, sentence::Context};

#[test]
fn remove_and_restore_exact_entries_through_json() {
    let mut learner = FrequencyLearner::default();
    learner.learn_word("青简", &["qing".into(), "jian".into()]);
    learner.record_choice("qingjian", "", "青简");
    learner.record_choice("qj", "", "青简");
    learner.record_choice("qj", "", "请假");
    learner.record_raw("qj");
    learner.learn_code_word("wubi", "青简", "getu");
    learner.learn_code_word("other", "青简", "ab");
    learner.record_typo("qign", "qing");
    learner.record_typo("qign", "qin");
    learner.learn_english("MyApp");
    let expected = learner.habits();
    assert_eq!(expected.len(), 7);
    for (target, times) in &expected {
        let undo = learner.remove_habit(target.clone()).unwrap();
        let remaining = learner.habits();
        assert_eq!(remaining.len(), expected.len() - 1);
        assert!(!remaining.contains(&(target.clone(), *times)));
        assert!(learner.remove_habit(target.clone()).is_none());
        let json = serde_json::to_string(&undo).unwrap();
        learner.restore_habit(serde_json::from_str::<HabitUndo>(&json).unwrap());
        assert_eq!(learner.habits(), expected);
    }
    assert_eq!(learner.typo_count("qign", "qing"), 1);
    assert_eq!(learner.choice_weight("qj", "请假"), 1);
    assert_eq!(learner.choice_weight("qingjian", "青简"), 1);
}

#[test]
fn undo_restores_transitions_without_overwriting_later_input() {
    let mut learner = FrequencyLearner::default();
    learner.record_choice("qj", "", "青简");
    let context = Context {
        earlier: Some("我"),
        previous: Some("用"),
    };
    learner.record_transition(context, "青简", 2);
    let undo = learner
        .remove_habit(Habit::Chosen {
            word: "青简".into(),
        })
        .unwrap();
    assert_eq!(learner.ngram.pair(Some("用"), "青简"), 0);
    assert_eq!(learner.ngram.triple(Some("我"), "用", "青简"), 0);
    for _ in 0..3 {
        learner.record_choice("qj", "", "青简");
    }
    learner.record_transition(context, "手机", 1);
    learner.restore_habit(undo);
    assert_eq!(learner.ngram.pair(Some("用"), "青简"), 2);
    assert_eq!(learner.ngram.triple(Some("我"), "用", "青简"), 2);
    assert_eq!(learner.ngram.pair(Some("用"), "手机"), 1);
    assert_eq!(learner.choice_weight("qj", "青简"), 3);
}
