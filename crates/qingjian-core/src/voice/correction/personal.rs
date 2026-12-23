//! 个人词同音纠错仅在有明确称呼或术语提示时尝试，词库中多个可能答案则放弃。
use crate::sentence::LanguageModel;
use crate::zhuyin::tone::shared_tone;

use super::safe_term;

fn same_sound(from: &str, to: &str) -> bool {
    let mut changed = false;
    for (old, new) in from.chars().zip(to.chars()) {
        if old != new {
            if changed || !shared_tone(old, new) {
                return false;
            }
            changed = true;
        }
    }
    changed
}

pub(super) fn replacement<'a>(
    left: &str,
    right: &'a str,
    words: &[&'a str],
    model: &dyn LanguageModel,
) -> Option<(&'a str, &'a str)> {
    let name = [
        "联系",
        "通知",
        "转告",
        "叫做",
        "名字是",
        "发给",
        "问问",
        "找一下",
        "我叫",
    ]
    .iter()
    .any(|cue| left.ends_with(cue));
    let term = [
        "项目", "产品", "软件", "部署", "启动", "打开", "安装", "更新",
    ]
    .iter()
    .any(|cue| left.ends_with(cue));
    if !name && !term {
        return None;
    }
    let mut found = None;
    for &target in words {
        let size = target.chars().count();
        if !(name && size <= 4 || term && size >= 3) {
            continue;
        }
        // 按字符取等长片段，避免扩展区汉字占用四个字节时切错。
        let end = right
            .char_indices()
            .nth(size)
            .map_or(right.len(), |(i, _)| i);
        let from = &right[..end];
        if from.chars().count() != size || !safe_term(from) || !same_sound(from, target) {
            continue;
        }
        if model.log_prob(None, from).is_some() || found.is_some_and(|(_, old)| old != target) {
            return None;
        }
        found = Some((from, target));
    }
    found
}
