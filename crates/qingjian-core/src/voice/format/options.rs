//! 听写结束时要应用的格式选项，平台按用户设置传入。

use super::{numbers, punctuation};

#[derive(Clone, Copy, Debug)]
pub struct DictationOptions {
    pub punctuation: bool,

    pub numbers: bool,

    pub dates: bool,

    pub deduplicate: bool,

    pub period: bool,
}

impl DictationOptions {
    /// 识别方用制表符和换行标记短、长停顿。两者都不直接写入输入框。
    pub fn format(self, raw: &str) -> String {
        let mut text = punctuation::prepare(raw, self.punctuation, self.deduplicate);
        if self.numbers || self.dates {
            text = numbers::normalize(&text, self);
        }
        if self.punctuation {
            text = punctuation::finish(&text, self.period);
        }
        text
    }
}
