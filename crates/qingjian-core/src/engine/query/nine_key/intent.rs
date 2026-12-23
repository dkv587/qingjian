//! 九键整句的动宾搭配和句尾语气。只核对词图给出的原文，分词不同也用同一条规则。
use super::usage;

/// 仅对这些末词尝试重接前驱。打分时再核对完整的句尾结构。
pub(super) fn tail_rule(last: &str) -> Option<fn(&str) -> f64> {
    match last.chars().next_back()? {
        '吗' | '了' | '没' => Some(completed),
        '助' | '响' | '励' | '扬' | '评' | '击' | '害' | '扰' | '护' | '待' | '息' | '物'
        | '件' | '知' | '信' | '款' | '包' | '递' | '片' => Some(receive),
        '谢' | '苦' | '啦' => Some(acknowledgement),
        '下' | '车' | '头' | '点' | '路' | '桥' | '堵' => Some(travel),
        '饭' | '餐' | '食' | '水' | '菜' => Some(meal),
        '聚' | '见' | '起' => Some(meeting),
        _ => None,
    }
}

pub(super) fn support(text: &str) -> f64 {
    tail_rule(text).map_or(0.0, |rule| rule(text))
}

fn ends(text: &str, words: &[&str]) -> bool {
    usage::strip(text, words).is_some()
}

/// 「衣服收了吗」的宾语在动词前面，模型可能把动词和助词整体当成一个词。
fn completed(text: &str) -> f64 {
    if text.ends_with("点了") && usage::schedule(text, "") > 0.0 {
        return 7.0;
    }
    let statement = text.strip_suffix('吗').unwrap_or(text);
    let Some(done) = statement.strip_suffix(['了', '没']) else {
        if let Some(left) = statement.strip_suffix("一点")
            && ends(left, &["便宜", "快", "慢", "早", "晚", "小", "大"])
            && (left.contains("可以") || left.contains("能不能"))
        {
            return 1.75;
        }
        return 0.0;
    };
    if let Some(left) = usage::strip(done, &["发车", "开车", "到站", "起飞", "登机"])
        && ends(left, &["马上", "快要", "就要", "准备", "即将"])
    {
        return 4.0;
    }
    let stem = done.strip_suffix(['好', '完']).unwrap_or(done);
    let Some((at, verb)) = stem.char_indices().next_back() else {
        return 0.0;
    };
    let object = &stem[..at];
    let compatible = match verb {
        '收' | '洗' | '晾' | '晒' | '叠' => ends(
            object,
            &[
                "衣服", "衣物", "衣裳", "被子", "床单", "裤子", "袜子", "毛巾",
            ],
        ),
        '改' | '写' | '交' | '发' | '删' | '传' => ends(
            object,
            &[
                "文件", "报告", "作业", "文档", "方案", "材料", "邮件", "稿子", "简历", "论文",
                "表格", "行字", "段话",
            ],
        ),
        '寄' | '取' | '拿' | '拆' => ends(object, &["快递", "包裹", "外卖"]),
        '煮' | '炒' | '做' | '蒸' | '热' | '炖' => {
            object.ends_with(['饭', '菜', '汤', '面', '粥'])
        }
        _ => false,
    };
    // 动词和宾语同时匹配才允许抵消整词与分词的较大分差。只有「好了」时证据较弱。
    if compatible || (verb == '收' && ends(object, &["快递", "包裹", "外卖", "邮件"])) {
        return 9.0;
    }
    if stem != done
        && ends(
            stem,
            &["汤", "饭", "菜", "粥", "面条", "早餐", "午餐", "晚餐"],
        )
    {
        return 2.5;
    }
    if let Some(left) = usage::strip(done, &["邮箱", "群里", "手机上", "微信", "电脑上"])
        && ends(left, &["发到", "转到", "传到", "收到", "存到"])
    {
        return 6.0;
    }
    0.0
}

/// 整句里的首词也会记入个人词频。换了宾语，要能区分受到的待遇与收到的物品。
fn receive(text: &str) -> f64 {
    let Some((left, noun)) = text.rsplit_once("到了") else {
        return 0.0;
    };
    let verb = match noun {
        "帮助" | "影响" | "鼓励" | "表扬" | "批评" | "打击" | "伤害" | "干扰" | "保护" | "接待" => {
            '受'
        }
        "消息" | "礼物" | "邮件" | "通知" | "短信" | "回信" | "货款" | "红包" | "快递" | "照片"
        | "文件" => '收',
        _ => return 0.0,
    };
    // 动词、时态、宾语都吻合时才用足末词回溯的分差上限。
    if left.ends_with(verb) { 10.0 } else { 0.0 }
}

fn acknowledgement(text: &str) -> f64 {
    let stem = text.trim_end_matches(['啦', '了']);
    for suffix in ["谢谢", "多谢", "辛苦"] {
        if let Some(left) = stem.strip_suffix(suffix)
            && ends(
                left,
                &[
                    "收到",
                    "收到了",
                    "知道了",
                    "看到了",
                    "明白了",
                    "好的",
                    "好啦",
                ],
            )
        {
            return 4.5;
        }
    }
    0.0
}

fn travel(text: &str) -> f64 {
    if let Some(left) = text
        .strip_suffix("下车")
        .or_else(|| text.strip_suffix('下'))
        && ends(left, &["哪站", "哪一站", "下一站", "终点站"])
    {
        return 6.0;
    }
    if let Some(left) = text.strip_suffix("掉头")
        && ends(left, &["不让", "禁止", "不能", "可以", "允许", "不准"])
        && ["路口", "这里", "那里", "前面", "路上", "这儿"]
            .iter()
            .any(|place| left.contains(place))
    {
        return 2.25;
    }
    if let Some(left) = text
        .strip_suffix("修路")
        .or_else(|| text.strip_suffix("修桥"))
        && ends(
            left.trim_end_matches('在'),
            &["前面", "后面", "这边", "那边", "附近", "路口"],
        )
    {
        return 2.5;
    }
    if let Some(left) = text.strip_suffix("慢点")
        && ends(left, &["路上", "开车", "骑车", "走路"])
    {
        return 2.5;
    }
    if usage::road_condition("", text) {
        return 5.5;
    }
    0.0
}

fn meal(text: &str) -> f64 {
    let Some(left) = text.strip_suffix(['饭', '餐', '食', '水', '菜']) else {
        return 0.0;
    };
    if let Some(subject) = left.strip_suffix('喂')
        && let Some(left) = usage::strip(subject, &["小猫", "小狗", "金鱼", "猫", "狗", "鱼", "鸟"])
        && left.ends_with('给')
    {
        return 6.0;
    }
    if let Some(subject) = left.strip_suffix("留了")
        && ends(subject, &["给你", "给我", "给他", "给她", "给大家"])
    {
        return 5.0;
    }
    0.0
}

fn meeting(text: &str) -> f64 {
    if let Some(left) = text.strip_suffix(['聚', '见'])
        && ends(left, &["在哪里", "在哪儿", "在哪", "几点", "什么时候"])
    {
        return 4.0;
    }
    usage::schedule(text, "")
}
