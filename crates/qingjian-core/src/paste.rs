//! 智能剪贴板只给出动作类别。普通内容不进提示数据，粘贴时由系统端取原文。

use std::sync::LazyLock;

use regex::Regex;
use serde::Serialize;

use crate::otp;

#[derive(Debug, PartialEq, Eq, Serialize)]
#[serde(tag = "kind", rename_all = "UPPERCASE")]
pub enum Paste {
    Otp(otp::Code),
    Phone,
    Link,
    Tracking,
    Delivery,
    Text,
}

impl Paste {
    /// 点击后再拆分，一次仅返回指定字段。
    pub fn delivery_field(text: &str, index: usize) -> Option<String> {
        crate::delivery::split(text)?.into_iter().nth(index)
    }

    /// 手机号和运单只认完整格式。没有承运商前缀的长数字可能是账号，按普通文字处理。
    pub fn detect(text: &str) -> Option<Self> {
        static PHONE: LazyLock<Regex> = LazyLock::new(|| {
            Regex::new(r"\A(?:(?:\+?86|0086)[ -]?)?1[3-9][0-9][ -]?[0-9]{4}[ -]?[0-9]{4}\z")
                .unwrap()
        });
        static LINK: LazyLock<Regex> = LazyLock::new(|| {
            Regex::new(r"(?i)\A(?:https?://[^/\s?#]+|www\.[^./\s]+\.[^/\s?#]+)\S*\z").unwrap()
        });
        static TRACKING: LazyLock<Regex> = LazyLock::new(|| {
            Regex::new(r"(?i)\A(?:(?:SF|YT|JT|JD|JDX|ZTO|YTO|STO|YUNDA|EMS)[0-9]{10,18}|[A-Z]{2}[0-9]{9}CN)\z").unwrap()
        });

        let value = text.trim();
        if value.is_empty() {
            return None;
        }
        if let Some(code) = otp::detect(text) {
            return Some(Self::Otp(code));
        }
        Some(if PHONE.is_match(value) {
            Self::Phone
        } else if TRACKING.is_match(value) {
            Self::Tracking
        } else if LINK.is_match(value) {
            Self::Link
        } else if crate::delivery::split(value).is_some() {
            Self::Delivery
        } else {
            Self::Text
        })
    }
}

#[cfg(test)]
mod tests {
    use super::Paste;

    #[test]
    fn only_classifies_whole_items() {
        for value in ["13800138000", "+86 138 0013 8000", "0086-138-0013-8000"] {
            assert_eq!(Paste::detect(value), Some(Paste::Phone));
        }
        for value in [
            "https://example.org/a?b=1",
            "WWW.example.org",
            " http://例子.cn/ ",
        ] {
            assert_eq!(Paste::detect(value), Some(Paste::Link));
        }
        for value in ["SF1234567890123", "yt123456789012", "EE123456789CN"] {
            assert_eq!(Paste::detect(value), Some(Paste::Tracking));
        }
        for value in [
            "明天见",
            "电话 13800138000",
            "1234567890123",
            "https://",
            "https://a.cn 链接",
            "SF123",
        ] {
            assert_eq!(Paste::detect(value), Some(Paste::Text));
        }
        assert_eq!(Paste::detect("  \n"), None);
    }

    #[test]
    fn keeps_codes_separate_from_plain_text() {
        for value in ["123456", "234 567", "您的验证码为 154526，请勿转发"] {
            assert!(matches!(Paste::detect(value), Some(Paste::Otp(_))));
        }
    }
}
