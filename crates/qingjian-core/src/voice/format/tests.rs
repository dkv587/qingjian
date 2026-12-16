//! 离线识别的最终文本、开关隔离和日常口语回归测试。

use super::DictationOptions;

const CHAT: DictationOptions = DictationOptions {
    punctuation: true,
    numbers: true,
    dates: true,
    deduplicate: false,
    period: false,
};

#[test]
fn meeting() {
    assert_eq!(
        CHAT.format("今天是二零二六年十二月十六日\t下午三点二十分开会，你能准时参加吗"),
        "今天是2026年12月16日，下午3点20分开会，你能准时参加吗？"
    );
    assert_eq!(
        CHAT.format("二〇二四年二月二十九号上午九点半"),
        "2024年2月29日上午9点半"
    );
    assert_eq!(
        CHAT.format("十二月\t十六号晚上八点零五分"),
        "12月16日晚上8点05分"
    );
    assert_eq!(CHAT.format("三点一刻"), "3点15分");
}

#[test]
fn quantities() {
    for (raw, want) in [
        (
            "这件衣服一百二十八块五，便宜百分之二十",
            "这件衣服128.5元，便宜20%",
        ),
        ("百分之九十九点五", "99.5%"),
        ("三点一四", "3.14"),
        ("走了一百二十公里", "走了120公里"),
        ("十五千克", "15千克"),
        ("三千零五十元", "3050元"),
        ("一万二千三百四十五", "12345"),
        ("电话幺三八零零幺三八零零零", "电话13800138000"),
        ("验证码零五六七", "验证码0567"),
    ] {
        assert_eq!(CHAT.format(raw), want, "{raw}");
    }
}

#[test]
fn preserve_speech() {
    for raw in [
        "我过一会儿给你打电话，你等我一下",
        "一点儿也不累",
        "一起吃饭",
        "一个人",
        "一心一意",
        "我有一点点担心",
        "我们一块去",
        "三点建议",
        "一百二",
        "十三月",
        "hello New York",
        "嗯嗯好啊",
    ] {
        assert_eq!(CHAT.format(raw), raw);
    }
}

#[test]
fn punctuation() {
    assert_eq!(CHAT.format("我到了\t你在哪呢"), "我到了，你在哪呢？");
    assert_eq!(CHAT.format("上车了\n我先走了。"), "上车了。我先走了");
    assert_eq!(CHAT.format("好\t，\t明天见。"), "好，明天见");
    assert_eq!(CHAT.format("二零\t二六年十\t二月五日"), "2026年12月5日");
    assert_eq!(
        CHAT.format("我本来想去但是今天没空"),
        "我本来想去，但是今天没空"
    );
    assert_eq!(CHAT.format(" \t，。 "), "");
}

#[test]
fn switches() {
    let plain = DictationOptions {
        punctuation: false,
        period: true,
        ..CHAT
    };
    assert_eq!(
        plain.format("我到了，\t你来吗？\n明天三点半。"),
        "我到了你来吗明天3点半"
    );
    assert_eq!(plain.format("3.14，12:30"), "3.14 12:30");
    let prose = DictationOptions {
        deduplicate: true,
        period: true,
        ..CHAT
    };
    assert_eq!(prose.format("嗯嗯呃呃哈哈你说"), "嗯呃哈哈你说。");
    assert_eq!(prose.format("到了吗"), "到了吗？");
    let dates = DictationOptions {
        numbers: false,
        ..CHAT
    };
    let numbers = DictationOptions {
        dates: false,
        ..CHAT
    };
    let raw = "二零二六年十二月十六号下午三点二十分付一百二十八块五";
    assert_eq!(
        dates.format(raw),
        "2026年12月16日下午3点20分付一百二十八块五"
    );
    assert_eq!(
        numbers.format(raw),
        "二零二六年十二月十六号下午三点二十分付128.5元"
    );
}

#[test]
fn ambiguous_and_invalid_phrases() {
    for raw in [
        "二零二五年二月二十九日",
        "二月三十号",
        "一点一点来",
        "今天一点都不冷",
        "我还在上班呢",
        "两块面包",
        "一块一块吃",
    ] {
        assert_eq!(CHAT.format(raw), raw);
    }
    assert_eq!(CHAT.format("三元五角六分"), "3.56元");
    assert_eq!(CHAT.format("十六号下午两点见"), "16号下午2点见");
    assert_eq!(CHAT.format("你在吗。"), "你在吗？");
}
