//! 九键整句的局部语义线索。按字面边界匹配，不依赖词库把量词、时间切成几个词。
//! 只给现有路径打分，不生成文本。每句只取最强线索，避免长句重复获益。

pub(super) fn strip<'a>(text: &'a str, tails: &[&str]) -> Option<&'a str> {
    tails.iter().find_map(|tail| text.strip_suffix(tail))
}

fn period(text: &str) -> bool {
    strip(
        text,
        &[
            "今天", "明天", "后天", "今晚", "明早", "明晚", "早上", "早晨", "上午", "中午", "下午",
            "傍晚", "晚上", "周末", "下周",
        ],
    )
    .is_some()
}

fn strip_number(text: &str) -> Option<&str> {
    let stem = text.trim_end_matches([
        '一', '二', '两', '三', '四', '五', '六', '七', '八', '九', '十',
    ]);
    (stem != text).then_some(stem)
}

pub(super) fn schedule(text: &str, previous: &str) -> f64 {
    let timed = |s: &str| period(s) || (s.is_empty() && period(previous));
    if let Some(left) = strip(
        text,
        &[
            "开会", "见面", "出发", "到达", "回家", "发货", "起床", "见", "起", "到", "走", "来",
            "去",
        ],
    ) {
        if let Some(prefix) = strip(left, &["什么时候", "几时", "多久", "几点"]) {
            if timed(prefix) || strip(prefix, &["预计", "大概", "大约", "大致", "估计"]).is_some()
            {
                return 4.0;
            }
            return 1.75;
        }
        if let Some(clock) = strip(left, &["点半", "点", "时"])
            && strip_number(clock).is_some_and(timed)
        {
            return 2.0;
        }
    }
    if let Some(clock) = text.strip_suffix("点了")
        && let Some(prefix) = strip_number(clock)
        && strip(prefix, &["都", "现在", "已经", "快", "才", "马上"]).is_some()
    {
        return 3.0;
    }
    if strip(text, &["会议", "约会", "会", "活动", "安排", "考试", "课"])
        .and_then(|s| strip(s, &["有一个", "有个", "有场", "有节", "有", "开"]))
        .is_some_and(timed)
    {
        return 1.5;
    }
    0.0
}

/// 区分点单时的动词、量词搭配和直接饮用。先匹配较长的饮品名。
fn drink(text: &str, previous: &str) -> f64 {
    let Some(left) = strip(
        text,
        &[
            "牛奶", "奶茶", "咖啡", "饮料", "可乐", "果汁", "啤酒", "清水", "凉水", "热水", "水",
            "茶", "奶", "酒",
        ],
    ) else {
        return 0.0;
    };
    let Some(before) = left.strip_suffix(['杯', '瓶', '壶', '罐', '箱', '桶']) else {
        return if left.ends_with('喝') { 2.5 } else { 0.0 };
    };
    let verb = strip_number(before)
        .or_else(|| before.strip_suffix('几'))
        .unwrap_or(before);
    let verb = if verb.is_empty() { previous } else { verb };
    if verb.ends_with(['买', '带', '拿', '要', '来', '送', '点', '倒', '泡']) {
        3.25
    } else {
        0.0
    }
}

fn road(text: &str) -> bool {
    strip(
        text,
        &[
            "路上",
            "高速",
            "路口",
            "路段",
            "高架",
            "高速上",
            "车道",
            "隧道",
        ],
    )
    .is_some()
}

fn strip_degree(text: &str) -> Option<&str> {
    strip(text, &["有点", "有些", "比较", "特别", "很", "太"])
}

/// 地点、程度和路况齐备时，低频的完整短语也值得从终点回溯。
pub(super) fn road_condition(previous: &str, text: &str) -> bool {
    strip(text, &["堵车", "拥堵", "堵", "挤", "慢"])
        .and_then(strip_degree)
        .is_some_and(|s| road(if s.is_empty() { previous } else { s }))
}

fn traffic(text: &str, previous: &str) -> f64 {
    if road_condition(previous, text) {
        return 5.5;
    }
    if strip(text, &["多", "挤", "慢"])
        .and_then(strip_degree)
        .is_some_and(|s| s.ends_with(['车', '人']))
        || strip(text, &["慢点", "小心", "慢一点", "注意安全"]).is_some_and(road)
    {
        return 1.75;
    }
    0.0
}

pub(super) fn support(previous: &str, text: &str) -> f64 {
    let mut best = schedule(text, previous)
        .max(traffic(text, previous))
        .max(drink(text, previous));
    if let Some(left) = strip(text, &["雨衣", "雨伞", "伞"])
        && (left.contains("下雨") || left.contains("有雨"))
    {
        best = best.max(2.0);
    }
    best
}
