//! 只改有明确语境的数值。日期和钟点优先匹配，即使关掉日期转换也要保护这一整段。

use super::DictationOptions;

fn digit(c: char) -> Option<u32> {
    match c {
        '零' | '〇' => Some(0),
        '一' | '幺' => Some(1),
        '二' | '两' => Some(2),
        '三' => Some(3),
        '四' => Some(4),
        '五' => Some(5),
        '六' => Some(6),
        '七' => Some(7),
        '八' => Some(8),
        '九' => Some(9),
        _ => c.to_digit(10),
    }
}

pub(super) fn numeric(c: char) -> bool {
    digit(c).is_some() || matches!(c, '十' | '百' | '千' | '万' | '亿')
}

fn split_number(s: &str) -> (&str, &str) {
    let after = s.trim_start_matches(numeric);
    let (raw, _) = s.split_at(s.len() - after.len());
    if let Some(short) = raw.strip_suffix('千')
        && after.starts_with(['米', '克'])
        && !short.is_empty()
    {
        return (short, &s[short.len()..]);
    }
    (raw, after)
}

fn digits(s: &str) -> Option<String> {
    s.chars().map(|c| char::from_digit(digit(c)?, 10)).collect()
}

fn integer(s: &str) -> Option<String> {
    if s.is_empty() {
        return None;
    }
    if let Some(literal) = digits(s) {
        return Some(literal);
    }
    // 十百千在节内降序，万亿将已经读出的节乘上倍率。保留「一百二」等有歧义的口语。
    let mut total = 0_u64;
    let mut section = 0_u64;
    let mut pending = 0_u64;
    let mut last = 10000;
    let mut scale = u64::MAX;
    let mut zero = false;
    for c in s.chars() {
        if let Some(d) = digit(c) {
            if d == 0 && pending == 0 {
                zero = true;
            }
            if pending > 0 && !c.is_ascii_digit() {
                return None;
            }
            pending = pending.checked_mul(10)?.checked_add(u64::from(d))?;
            continue;
        }
        let unit = match c {
            '十' => 10,
            '百' => 100,
            '千' => 1000,
            '万' => 10000,
            '亿' => 100000000,
            _ => return None,
        };
        if unit >= 10000 {
            if unit >= scale || (pending == 0 && section == 0) {
                return None;
            }
            total = total.checked_add(section.checked_add(pending)?.checked_mul(unit)?)?;
            scale = unit;
            section = 0;
            last = 10000;
        } else {
            if unit >= last || (pending == 0 && !(unit == 10 && section == 0)) {
                return None;
            }
            section = section.checked_add(pending.max(1).checked_mul(unit)?)?;
            last = unit;
        }
        zero = false;
        pending = 0;
    }
    if pending > 0 && last > 10 && !zero {
        return None;
    }
    Some(
        total
            .checked_add(section)?
            .checked_add(pending)?
            .to_string(),
    )
}

fn starts(s: &str, values: &[&str]) -> bool {
    values.iter().any(|v| s.starts_with(v))
}

// 月日一起校验，没说年份时允许 2 月 29 日。
fn date<'a>(n: &str, rest: &'a str) -> Option<(String, &'a str)> {
    if rest.starts_with('号') && (1..=31).contains(&n.parse::<u8>().ok()?) {
        return Some((format!("{n}号"), &rest['号'.len_utf8()..]));
    }
    let (year, month, tail) = if let Some(tail) = rest.strip_prefix('年') {
        if n.len() != 4 || n.starts_with('0') {
            return None;
        }
        let (m, after) = split_number(tail);
        if m.is_empty() || !after.starts_with('月') {
            return Some((format!("{n}年"), tail));
        }
        (Some(n), integer(m)?, after)
    } else {
        (None, n.to_string(), rest)
    };
    let tail = tail.strip_prefix('月')?;
    let m = month.parse::<i8>().ok()?;
    if !(1..=12).contains(&m) || tail.starts_with(['饼', '球', '亮']) {
        return None;
    }
    let mut out = year.map_or_else(String::new, |y| format!("{y}年"));
    out.push_str(&format!("{m}月"));
    let (d, after) = split_number(tail);
    if !d.is_empty()
        && let Some(next) = after.strip_prefix(['日', '号'])
    {
        let d = integer(d)?.parse::<i8>().ok()?;
        if jiff::civil::Date::new(year.unwrap_or("2000").parse().ok()?, m, d).is_err() {
            // 无效日期作为整体保留，不能把后半段误当成另一个合法日期。
            return Some((String::new(), next));
        }
        out.push_str(&format!("{d}日"));
        return Some((out, next));
    }
    Some((out, tail))
}

fn clock<'a>(before: &str, n: &str, rest: &'a str) -> Option<(String, &'a str)> {
    let tail = rest.strip_prefix('点')?;
    let hour = n.parse::<u8>().ok()?;
    if hour > 24 {
        return None;
    }
    let timed = [
        "上午", "早上", "中午", "下午", "晚上", "凌晨", "傍晚", "明天", "今天", "今晚", "明早",
        "早晨", "夜里", "定在", "每天",
    ]
    .iter()
    .any(|s| before.ends_with(s));
    let (minute, after) = split_number(tail);
    if !minute.is_empty() {
        let explicit = after.starts_with('分') && !after.starts_with("分钟");
        if !explicit && !timed && !minute.contains('十') && !after.starts_with('刻') {
            return None;
        }
        let m = integer(minute)?.parse::<u8>().ok()?;
        if m >= 60 || (hour == 24 && m > 0) {
            return None;
        }
        if let Some(next) = after.strip_prefix('刻') {
            return matches!(m, 1 | 3).then(|| (format!("{hour}点{}分", m * 15), next));
        }
        return Some((
            format!("{hour}点{m:02}分"),
            after.strip_prefix('分').unwrap_or(after),
        ));
    }
    if let Some(next) = tail.strip_prefix('半') {
        return Some((format!("{hour}点半"), next));
    }
    if hour == 1 && starts(tail, &["儿", "点", "都", "也", "不", "小", "问题"]) {
        return None;
    }
    if !timed
        && (hour == 1
            || starts(
                tail,
                &[
                    "建议", "意见", "要求", "问题", "区别", "原因", "注意", "几", "儿", "点",
                ],
            ))
        && !tail.starts_with('钟')
    {
        return None;
    }
    Some((format!("{hour}点"), tail))
}

fn value<'a>(
    before: &str,
    raw: &str,
    rest: &'a str,
    n: &str,
    percent: bool,
) -> Option<(String, &'a str)> {
    if let Some(tail) = rest.strip_prefix('点') {
        let end = tail.trim_start_matches(|c| digit(c).is_some());
        let part = &tail[..tail.len() - end.len()];
        if !part.is_empty() && !end.starts_with(['十', '百', '分', '刻', '点']) {
            return Some((format!("{n}.{}", digits(part)?), end));
        }
        return None;
    }
    if percent {
        return Some((n.to_string(), rest));
    }
    if let Some(tail) = rest.strip_prefix('块').or_else(|| rest.strip_prefix('元')) {
        if let Some(first) = tail.chars().next()
            && let Some(jiao) = digit(first)
        {
            let after = &tail[first.len_utf8()..];
            if !after.starts_with(numeric)
                && !after.starts_with(['个', '次', '年', '天', '点', '块', '元'])
            {
                let after = after.strip_prefix(['毛', '角']).unwrap_or(after);
                if let Some(fen) = after.chars().next()
                    && let Some(v) = digit(fen)
                    && let Some(next) = after[fen.len_utf8()..].strip_prefix('分')
                {
                    return Some((
                        format!("{n}.{jiao}{v}元"),
                        next.strip_prefix('钱').unwrap_or(next),
                    ));
                }
                return Some((
                    format!("{n}.{jiao}元"),
                    after.strip_prefix('钱').unwrap_or(after),
                ));
            }
        }
        if rest.starts_with('元')
            || tail.starts_with('钱')
            || (raw != "一"
                && (tail.is_empty()
                    || tail.starts_with(['，', '。', '！', '？', '了'])
                    || before.ends_with(['花', '付', '要', '共', '值', '是', '收', '给'])))
        {
            return Some((format!("{n}元"), tail.strip_prefix('钱').unwrap_or(tail)));
        }
        return None;
    }
    let standalone = before.is_empty() && rest.trim_matches(['，', '。', '！', '？']).is_empty();
    let sequence = raw.chars().count() >= 4 && raw.chars().all(|c| digit(c).is_some());
    const UNITS: &[&str] = &[
        "公里",
        "千米",
        "公斤",
        "千克",
        "厘米",
        "毫米",
        "平方米",
        "毫升",
        "分钟",
        "小时",
        "秒钟",
        "毛钱",
        "度",
        "米",
        "斤",
        "克",
        "吨",
        "岁",
        "折",
        "层",
        "楼",
        "人",
        "个",
        "次",
        "本",
        "件",
        "台",
        "张",
        "天",
        "周",
        "秒",
        "辆",
        "页",
        "票",
        "倍",
    ];
    let counted =
        before.ends_with("等于") || before.ends_with("编号") || before.ends_with("验证码");
    if standalone
        || sequence
        || counted
        || (starts(rest, UNITS) && !matches!(raw, "一" | "两" | "幺"))
    {
        return Some((n.to_string(), rest));
    }
    None
}

pub(super) fn normalize(s: &str, options: DictationOptions) -> String {
    let mut out = String::with_capacity(s.len());
    let mut input = s;
    while !input.is_empty() {
        let before = &s[..s.len() - input.len()];
        let percent = input.starts_with("百分之");
        let start = input.strip_prefix("百分之").unwrap_or(input);
        let (raw, rest) = split_number(start);
        if raw.is_empty() {
            let c = input.chars().next().unwrap();
            out.push(c);
            input = &input[c.len_utf8()..];
            continue;
        }
        if let Some(n) = integer(raw) {
            if !percent
                && let Some((formatted, next)) = date(&n, rest).or_else(|| clock(before, &n, rest))
            {
                if options.dates && !formatted.is_empty() {
                    out.push_str(&formatted);
                } else {
                    out.push_str(&input[..input.len() - next.len()]);
                }
                input = next;
                continue;
            }
            if options.numbers
                && let Some((formatted, next)) = value(before, raw, rest, &n, percent)
            {
                out.push_str(&formatted);
                if percent {
                    out.push('%');
                }
                input = next;
                continue;
            }
        }
        out.push_str(&input[..input.len() - rest.len()]);
        input = rest;
    }
    out
}
