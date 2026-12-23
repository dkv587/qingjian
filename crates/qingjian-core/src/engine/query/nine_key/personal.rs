//! 同码词的个人搭配。只在已选过的完整词之间比较，沿用上屏、撤回和遗忘共用的计数。
use super::rank::complete_word;
use crate::engine::{EXPLICIT_TRANSITION_WEIGHT, Engine, Learner};
use crate::ranking::Scored;

/// 一次手选记两份，整句里的普通转移只记一份。证据不足时允许退回更短的前文，
/// 已有足够记录但差距不足一次手选时保留原首选，不让更宽泛的语境打破平局。
fn preference(items: &[Scored<'_>], count: impl Fn(&str) -> u32) -> Option<usize> {
    let (mut index, mut best, mut second) = (0, 0, 0);
    for (i, item) in items.iter().enumerate() {
        let seen = count(item.hit.text);
        if seen > best {
            (index, best, second) = (i, seen, best);
        } else {
            second = second.max(seen);
        }
    }
    if best < 2 * EXPLICIT_TRANSITION_WEIGHT {
        None
    } else if best - second < EXPLICIT_TRANSITION_WEIGHT {
        Some(0)
    } else {
        Some(index)
    }
}

impl Engine {
    pub(super) fn prefer_nine_habit(
        &self,
        items: &mut [Scored<'_>],
        mut choice: impl FnMut(&Scored<'_>) -> u32,
    ) {
        // 同档的完整词已按读音选择次数降序排列。保留单字、简拼等其他档位的顺序。
        let eligible = items
            .iter()
            .take_while(|item| {
                !item.hit.secondary
                    && complete_word(item)
                    && choice(item) >= 2
                    && self.nine_context_word(item.hit.text)
            })
            .count();
        if eligible < 2 {
            return;
        }
        let Some(ngram) = self.learner.user_ngram() else {
            return;
        };
        // 个人词不一定在通用模型里。直接核对连续上屏的前文，不要求模型收录。
        let context = self.chain.context();
        let Some(previous) = context.previous.filter(|s| self.nine_context_word(s)) else {
            return;
        };
        let group = &mut items[..eligible];
        let specific = context
            .earlier
            .filter(|s| self.nine_context_word(s))
            .and_then(|earlier| {
                preference(group, |word| ngram.triple(Some(earlier), previous, word))
            });
        let preferred =
            specific.or_else(|| preference(group, |word| ngram.pair(Some(previous), word)));
        if let Some(index) = preferred {
            group[..=index].rotate_right(1);
        }
    }
}
