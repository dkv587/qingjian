//! 模型自带标点优先，字级时间戳提示的停顿只用来补缺。短消息默认省略末尾句号。

use super::numbers::numeric;

fn mark(c: char) -> bool {
    "，。！？；：、,.!?:;".contains(c)
}

fn protected(left: char, right: char) -> bool {
    (numeric(left) && (numeric(right) || "年月日号点分秒元块毛角".contains(right)))
        || ("年月点块".contains(left) && numeric(right))
}

pub(super) fn prepare(raw: &str, auto: bool, dedup: bool) -> String {
    let mut out = String::with_capacity(raw.len());
    let mut pause = None;
    let mut chars = raw.trim().chars().peekable();
    while let Some(c) = chars.next() {
        if matches!(c, '\t' | '\n') {
            if pause != Some('。') {
                pause = Some(if c == '\n' { '。' } else { '，' });
            }
            continue;
        }
        let prev = out.chars().next_back();
        if dedup && matches!(c, '嗯' | '呃' | '啊') && prev == Some(c) {
            continue;
        }
        if mark(c) {
            pause = None;
            let decimal = matches!(c, '.' | ',' | ':')
                && prev.is_some_and(|p| p.is_ascii_digit())
                && chars.peek().is_some_and(char::is_ascii_digit);
            if !decimal && (!auto || prev.is_none() || prev.is_some_and(mark)) {
                if !auto
                    && prev.is_some_and(|p| p.is_ascii_alphanumeric())
                    && chars.peek().is_some_and(char::is_ascii_alphanumeric)
                {
                    out.push(' ');
                }
                continue;
            }
        } else if let Some(p) = pause.take()
            && auto
            && let Some(left) = prev
            && !mark(left)
            && !protected(left, c)
            && !c.is_whitespace()
        {
            out.push(p);
        }
        out.push(c);
    }
    out
}

pub(super) fn finish(text: &str, period: bool) -> String {
    let text = text.trim_end_matches(['，', '、', '：', '；', ',', ':', ';']);
    let mut out = String::with_capacity(text.len());
    let mut run = 0;
    for (i, c) in text.char_indices() {
        if run >= 5
            && ["但是", "所以", "不过", "然后", "如果", "麻烦你", "请问"]
                .iter()
                .any(|word| text[i..].starts_with(word))
        {
            out.push('，');
            run = 0;
        }
        out.push(c);
        if mark(c) || c.is_whitespace() {
            run = 0;
        } else {
            run += 1;
        }
    }
    if out.ends_with(['。', '.']) && (!period || out.ends_with("吗。")) {
        out.pop();
    }
    if out.ends_with('吗')
        || out.ends_with("你呢")
        || (out.ends_with('呢')
            && out
                .rsplit(['，', '。', '！', '？'])
                .next()
                .is_some_and(|s| {
                    ["哪", "怎么", "什么", "谁", "几", "多少"]
                        .iter()
                        .any(|w| s.contains(w))
                }))
    {
        out.push('？');
    } else if period
        && let Some(last) = out.chars().next_back()
        && !mark(last)
    {
        out.push(if last.is_ascii_alphabetic() {
            '.'
        } else {
            '。'
        });
    }
    out
}
