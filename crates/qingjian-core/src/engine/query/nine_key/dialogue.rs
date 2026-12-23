//! 九键口语短句。把问句末尾附着的助词和动作中间的量词暂时拆开，
//! 借用本地模型已有的搭配。召回和最终排序查同一份证据，分数不累加。
use crate::sentence::{Conversion, LanguageModel};

/// 单独作为答复时，词在此结束的概率能区分完整回答和后面通常还接宾语的动词。
pub(super) fn reply(model: &dyn LanguageModel, text: &str) -> f64 {
    if !text.ends_with(['了', '啦', '呢', '吧', '吗']) || text.chars().count() < 3 {
        return 0.0;
    }
    model
        .log_prob(Some(text), "</s>")
        .map_or(0.0, |end| ((end + 5.0) * 0.4).clamp(0.0, 0.75))
}

fn lift(model: &dyn LanguageModel, left: &str, right: &str) -> f64 {
    model
        .log_prob(Some(left), right)
        .zip(model.log_prob(None, right))
        .map_or(0.0, |(next, start)| (next - start).max(0.0))
}

/// 问句末词有时整体入库，单独看「好了吗」会丢掉前一个名词与「好」「好了」的关系。
fn question(model: &dyn LanguageModel, left: &str, right: &str) -> f64 {
    let Some(aspect) = right.strip_suffix('吗') else {
        return 0.0;
    };
    let Some(stem) = aspect.strip_suffix('了') else {
        return 0.0;
    };
    if stem.is_empty() {
        return 0.0;
    }
    // 不能只看同一个方向的两个切法，否则「拟好」「作好」会同时盖过「你好」「做好」。
    let reverse = lift(model, stem, left);
    if reverse < 1.0 {
        return 0.0;
    }
    let forward = lift(model, left, stem);
    let completed = lift(model, left, aspect);
    if forward < 1.0 || reverse + completed < 3.0 {
        return 0.0;
    }
    ((forward + reverse.max(completed)) * 1.5).min(5.0)
}

/// 量词和名词可能在一个词里（「一张机票」），也可能分开。只检查原路径里已有的动宾。
fn measure(model: &dyn LanguageModel, verb: &str, unit: &str, object: &str) -> f64 {
    if verb.chars().count() != 1 {
        return 0.0;
    }
    let Some(classifier) = unit.strip_prefix('一') else {
        return 0.0;
    };
    let (classifier, noun) = if classifier.is_empty() {
        (object, "")
    } else {
        (classifier, object)
    };
    let Some(rest) = classifier.strip_prefix(['张', '份', '件', '本', '间', '条', '个'])
    else {
        return 0.0;
    };
    let noun = match (rest.is_empty(), noun.is_empty()) {
        (true, false) => noun,
        (false, true) => rest,
        _ => return 0.0,
    };
    let pair = lift(model, verb, noun);
    if pair >= 1.5 {
        return pair.min(5.0);
    }
    if model.log_prob(None, &format!("{verb}{noun}")).is_some() {
        3.0
    } else {
        0.0
    }
}

fn chore(left: &str, right: &str) -> bool {
    let Some(subject) = left.strip_suffix(['来', '去']) else {
        return false;
    };
    if !subject
        .trim_end_matches('们')
        .ends_with(['我', '你', '他', '她'])
    {
        return false;
    }
    let mut chars = right.chars();
    match chars.next() {
        Some('洗') => matches!(chars.as_str(), "衣服" | "碗" | "菜" | "水果" | "盘子"),
        Some('煮' | '做' | '炒') => matches!(
            chars.as_str(),
            "菜" | "饭" | "面" | "早餐" | "午饭" | "晚饭"
        ),
        Some('收' | '取' | '送' | '拿') => {
            matches!(chars.as_str(), "快递" | "包裹" | "外卖" | "衣服")
        }
        _ => false,
    }
}

fn direct(model: &dyn LanguageModel, left: &str, right: &str) -> f64 {
    if right.starts_with('一') {
        return measure(model, left, right, "");
    }
    if matches!(right, "下" | "上" | "下车" | "上车") && left.ends_with("一站") {
        return 3.0;
    }
    if chore(left, right) {
        return 3.0;
    }
    if right.starts_with("谢谢") || right.starts_with("多谢") || right.starts_with("辛苦") {
        return reply(model, left);
    }
    question(model, left, right)
}

fn across(model: &dyn LanguageModel, left: &str, mid: &str, last: &str) -> f64 {
    if last == "吗" && left.ends_with('有') && mid.chars().count() <= 2 {
        let object = lift(model, "有", mid);
        let ending = lift(model, mid, last);
        if object >= 0.5 && ending >= 1.5 {
            return ((object + ending) * 1.3).min(4.5);
        }
    }
    if last == "好了吗"
        && mid.chars().count() == 1
        && lift(model, left, mid) >= 1.0
        && model.log_prob(None, &format!("{mid}{left}")).is_some()
    {
        return 4.0;
    }
    measure(model, left, mid, last)
}

pub(super) fn support(
    model: &dyn LanguageModel,
    left: &str,
    next: &str,
    after: Option<&str>,
) -> f64 {
    match after {
        Some(last) => across(model, left, next, last),
        None => direct(model, left, next),
    }
}

pub(super) fn ending(model: &dyn LanguageModel, p: &Conversion) -> f64 {
    let [before @ .., prev, last] = p.words.as_slice() else {
        return 0.0;
    };
    let pair = direct(model, &prev.text, &last.text);
    before.last().map_or(pair, |left| {
        pair.max(across(model, &left.text, &prev.text, &last.text))
    })
}
