//! 只识别结构完整的中文收件信息。提示阶段不返回个人资料，点击时再提取指定项。
use regex::Regex;
use std::sync::LazyLock;

static MOBILE: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?:\+?86[ -]?)?1[3-9][0-9][ -]?[0-9]{4}[ -]?[0-9]{4}").unwrap());
static NAME: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"^\p{Han}{2,6}$").unwrap());
static LABEL: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(收货人姓名|收件人姓名|收货人|收件人|联系人|姓名|手机号码|手机号|联系电话|电话|手机|所在地区|收货地址|收件地址|详细地址|地址)\s*[:：]").unwrap()
});

fn clean(text: &str) -> &str {
    text.trim_matches(|ch: char| ch.is_whitespace() || "，,；;、".contains(ch))
}

pub(crate) fn split(text: &str) -> Option<[String; 3]> {
    if text.len() > 1500 {
        return None;
    }
    let text = text.trim();
    let mut phones = MOBILE.find_iter(text);
    let phone = phones.next()?;
    if phones.next().is_some() || text.contains("://") {
        return None;
    }
    let labels: Vec<_> = LABEL.captures_iter(text).collect();
    let (name, address) = if labels.is_empty() {
        let left = &text[..phone.start()];
        let right = &text[phone.end()..];
        if clean(left) == left || clean(right) == right {
            return None;
        }
        (clean(left), clean(right).to_owned())
    } else {
        if labels[0].get(0)?.start() != 0 {
            return None;
        }
        let mut name = None;
        let mut number = None;
        let mut region = None;
        let mut street = None;
        for (i, label) in labels.iter().enumerate() {
            let end = labels
                .get(i + 1)
                .and_then(|c| c.get(0))
                .map_or(text.len(), |m| m.start());
            let value = clean(&text[label.get(0)?.end()..end]);
            let slot = match &label[1] {
                "收货人姓名" | "收件人姓名" | "收货人" | "收件人" | "联系人" | "姓名" => {
                    &mut name
                }
                "所在地区" => &mut region,
                "收货地址" | "收件地址" | "详细地址" | "地址" => &mut street,
                _ => &mut number,
            };
            if value.is_empty() || slot.replace(value).is_some() {
                return None;
            }
        }
        if number? != phone.as_str() {
            return None;
        }
        (name?, format!("{}{}", region.unwrap_or_default(), street?))
    };
    if !NAME.is_match(name)
        || !(6..=160).contains(&address.chars().count())
        || !address.contains(['省', '市', '区', '县', '镇', '街', '路', '巷', '村', '号'])
        || address.contains(['\r', '\n'])
        || address.contains("验证码")
    {
        return None;
    }
    let digits: String = phone
        .as_str()
        .chars()
        .filter(char::is_ascii_digit)
        .collect();
    Some([
        name.to_owned(),
        digits[digits.len() - 11..].to_owned(),
        address,
    ])
}

#[cfg(test)]
mod tests {
    use super::split;
    use crate::paste::Paste;

    #[test]
    fn order_and_phone_format() {
        for text in [
            "张三，13800138000，北京市朝阳区测试路1号",
            "姓名：张三\n手机号码：+86 138 0013 8000\n所在地区：北京市朝阳区\n详细地址：测试路1号",
            "地址:北京市朝阳区测试路1号 电话:13800138000 收货人:张三",
        ] {
            assert_eq!(Paste::detect(text), Some(Paste::Delivery));
            assert_eq!(
                split(text).unwrap(),
                ["张三", "13800138000", "北京市朝阳区测试路1号"]
            );
        }
    }

    #[test]
    fn incomplete_or_ambiguous_stays_plain() {
        for text in [
            "电话 13800138000",
            "张三 13800138000 明天再给我打电话",
            "张三 13800138000 北京市朝阳区 13900139000",
            "张三 138001380000 北京市朝阳区测试路1号",
            "张三 13800138000 https://测试路.cn",
            "姓名：张三 姓名：李四 电话：13800138000 地址：北京市朝阳区测试路1号",
        ] {
            assert!(split(text).is_none());
        }
    }
}
