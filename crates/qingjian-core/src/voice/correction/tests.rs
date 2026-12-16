//! 无模型时的降级、词汇优先级、听写数字保护和模型阈值。

use super::{correct_dictation, valid_dictation_vocabulary};
use crate::sentence::{LanguageModel, NoLanguageModel};

#[test]
fn optional_rules_and_custom_vocabulary() {
    let input = "我以经到了，清简输入法，青见";
    let words = "青见=青简，清简输入法";
    let run = |level, v| correct_dictation(input, level, v, &NoLanguageModel);
    assert_eq!(run(0, words), input);
    assert_eq!(
        correct_dictation("清简输入法", 2, "简输=简书", &NoLanguageModel),
        "清简书入法"
    );
    assert_eq!(run(1, words), "我已经到了，清简输入法，青简");
    assert_eq!(run(2, ""), "我已经到了，青简输入法，青见");
    assert_eq!(run(3, "青见=青简，青见=清简"), run(3, ""));
    assert_eq!(run(4, words), input);
    assert_eq!(
        correct_dictation(
            "清简输入法",
            2,
            "清简=青简，清简输入法=青简键盘",
            &NoLanguageModel
        ),
        "青简键盘"
    );
    assert_eq!(
        correct_dictation("青见", 2, "青见=青简，青简=清简", &NoLanguageModel),
        "青简"
    );
}

#[test]
fn keep_numbers_and_user_text() {
    for bad in [
        "甲=乙",
        "三号=四号",
        "二月=九月",
        "金额=100",
        "张三=李四",
        "AB=你好",
        "甲乙=",
        "你好=您好=您好",
        "张强=张华，张强=张军",
    ] {
        assert!(!valid_dictation_vocabulary(bad), "{bad}");
    }
    let raw =
        "我以经到了，2026年2月28日 09:30，128.50元，验证码0567，幺三八零零幺三八零零零，A12-B";
    assert_eq!(
        correct_dictation(raw, 3, "幺三=赵强", &NoLanguageModel),
        raw.replace("以经", "已经")
    );
    for text in [
        "通知到了",
        "可以经济发展为主",
        "我以经验判断",
        "不知到了哪里",
        "我在说话",
        "明天在去公司的路上",
        "他会意地笑了",
        "汽车油箱",
        "快地跑过去",
    ] {
        assert_eq!(correct_dictation(text, 3, "", &NoLanguageModel), text);
    }
}

#[test]
fn score_gate_only_for_contextual_changes() {
    struct Model;
    impl LanguageModel for Model {
        fn log_prob(&self, _previous: Option<&str>, word: &str) -> Option<f64> {
            match word {
                "再" => Some(-1.),
                "在" => Some(-3.),
                _ => None,
            }
        }
    }
    let run = |level| correct_dictation("明天在说吧，我在说话", level, "", &Model);
    assert_eq!(run(1), run(0));
    assert_eq!(run(2), run(0));
    assert_eq!(run(3), "明天再说吧，我在说话");
    assert_eq!(
        correct_dictation("明天在说吧", 3, "在说", &Model),
        "明天在说吧"
    );
}
