//! 九键的词级排序。只有完整读音才参与同码词之间的额外比较。
use crate::Candidate;
use crate::engine::query::chinese_candidate;
use crate::engine::{Engine, Learner, MAX_CANDIDATES};
use crate::nine_key::Keypad;
use crate::ranking::{self, Scored};

/// 句首语言模型缺少上文时，给词库频率一小部分权重，差距最多两个对数单位。
const FREQUENCY_SHARE: f64 = 0.2;

pub(super) fn complete_word(item: &Scored<'_>) -> bool {
    item.hit.exact
        && item.full_last
        && item.abbreviated == 0
        && !item.altered()
        && item.hit.pinyin.contains(' ')
}

impl Engine {
    pub(super) fn rank_nine_key_words(
        &self,
        keys: &str,
        no_tail: bool,
        mut scored: Vec<Scored<'_>>,
        mut singles: Vec<Scored<'_>>,
        single_limit: usize,
    ) -> (Vec<Candidate>, bool) {
        let log_total = (self.total_frequency() as f64).max(1.0).ln();
        let has_choices = self.learner.has_choices();
        // 每次查询共用一块缓冲区，避免给大批同码候选逐个分配拼音串。
        let mut input = String::new();
        let mut choice = |item: &Scored<'_>| {
            if !has_choices {
                return 0;
            }
            // 按候选自己的读音查，与全拼共用。单音节直接借词库的字符串。
            let hit = &item.hit;
            if !hit.pinyin.contains(' ') {
                return self.learner.choice_weight(hit.pinyin, hit.text);
            }
            input.clear();
            input.extend(hit.syllables());
            self.learner.choice_weight(&input, hit.text)
        };
        let nine = self.keypad() == Keypad::Nine && no_tail;
        // 补充词即使反复选过也会被主词库同码词挡住。读音完整且确实选过两次后同档竞争。
        if nine && has_choices {
            for item in &mut scored {
                if item.hit.secondary && complete_word(item) && choice(item) >= 2 {
                    item.hit.secondary = false;
                }
            }
        }
        // 只在纯数字整词之间比较。单字歧义、手动定音、有上文及按读音学过的词沿用原排序。
        let blend = nine
            && self.chain.previous().is_none()
            && !self.language_model.is_empty()
            && keys.bytes().all(|b| b.is_ascii_digit())
            && !scored
                .iter()
                .any(|s| s.hit.exact && !s.hit.pinyin.contains(' '));
        let contextual = nine && self.chain.previous().is_some() && self.plain_nine_input(keys);
        let prefix = contextual.then(|| self.nine_context()).flatten();
        let standalone = blend && self.plain_nine_input(keys);
        let mut context = |item: &Scored<'_>| {
            let picked = choice(item);
            let mut score = self.word_log_prob(&item.hit, log_total);
            if blend && picked == 0 && !item.hit.secondary && complete_word(item) {
                score += (FREQUENCY_SHARE * f64::from(item.hit.frequency).ln_1p()).min(2.0);
                if standalone {
                    score += super::dialogue::reply(&*self.language_model, item.hit.text);
                }
            }
            if picked == 0
                && !item.hit.secondary
                && complete_word(item)
                && let Some(prefix) = &prefix
            {
                score += prefix.word_bonus(item.hit.text, score);
            }
            (picked, score)
        };
        ranking::rank(&mut scored, MAX_CANDIDATES, &mut context);
        ranking::rank(&mut singles, single_limit, context);
        if contextual && has_choices && self.can_learn() {
            self.prefer_nine_habit(&mut scored, &mut choice);
        }
        // 只补一条词表外搭配，保留前两项和已学读音。之后仍按原位置插入整句。
        if let Some(prefix) = prefix
            && scored.len() > 3
            && scored.first().is_some_and(complete_word)
            && let Some((i, _)) = scored
                .iter()
                .enumerate()
                .filter(|(_, item)| {
                    item.hit.secondary
                        && complete_word(item)
                        && item.hit.syllables().count() == 2
                        && !self.is_contact(item.hit.text)
                        && !self.blocked.iter().any(|word| item.hit.text.contains(word))
                })
                .filter_map(|(i, item)| prefix.split_support(item.hit.text).map(|score| (i, score)))
                .max_by(|a, b| a.1.total_cmp(&b.1))
            && i > 2
            && scored[2..i].iter().all(|item| choice(item) == 0)
        {
            scored[2..=i].rotate_right(1);
        }
        // 仅终点边产生精确命中。分隔符占键位但不计入 coverage。
        let first_covers_all = no_tail && scored.first().is_some_and(|item| item.hit.exact);
        // rank 已在各组内按文本去重。跨组仅单字可能重复，保留同字不同读音。
        let mut items = Vec::with_capacity(scored.len() + singles.len());
        items.extend(scored.iter().map(|item| chinese_candidate(item, None)));
        for item in singles {
            if !scored
                .iter()
                .any(|prev| prev.hit.text == item.hit.text && prev.hit.pinyin == item.hit.pinyin)
            {
                items.push(chinese_candidate(&item, None));
            }
        }
        (items, first_covers_all)
    }
}
