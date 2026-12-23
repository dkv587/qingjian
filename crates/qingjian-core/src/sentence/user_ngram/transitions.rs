//! 只保存与被删词相关的二元、三元转移，撤销不覆盖其他词。
use super::UserNgram;

/// 与某个词相关的全部个人 n-gram 转移快照，供撤销删除时完整还原。
#[derive(serde::Serialize, serde::Deserialize, Debug, Clone, Default, PartialEq, Eq)]
pub struct WordTransitions {
    pub pairs: Vec<(String, String, u32)>,

    pub triples: Vec<(String, String, String, u32)>,
}

impl WordTransitions {
    pub fn is_empty(&self) -> bool {
        self.pairs.is_empty() && self.triples.is_empty()
    }
}

impl UserNgram {
    /// 导出与 `word` 相关的所有二元与三元转移（无论出现在前词、前二词还是后词），供删除前留档。
    pub fn snapshot_word(&self, word: &str) -> WordTransitions {
        let mut pairs = Vec::new();
        for (previous, next) in &self.pairs {
            for (following, &count) in next {
                if previous == word || following == word {
                    pairs.push((previous.clone(), following.clone(), count));
                }
            }
        }
        let mut triples = Vec::new();
        for (earlier, by_previous) in &self.triples {
            for (previous, next) in by_previous {
                for (following, &count) in next {
                    if earlier == word || previous == word || following == word {
                        triples.push((earlier.clone(), previous.clone(), following.clone(), count));
                    }
                }
            }
        }
        WordTransitions { pairs, triples }
    }

    /// 把之前 [`Self::snapshot_word`] 拍下的若干份转移一次合并回来（每条取较大值，重复还原幂等）。
    pub fn restore_words<'a>(&mut self, saved: impl IntoIterator<Item = &'a WordTransitions>) {
        let mut pairs = std::mem::take(&mut self.pairs);
        let mut triples = std::mem::take(&mut self.triples);
        for saved in saved {
            for (previous, following, count) in &saved.pairs {
                if *count == 0 {
                    continue;
                }
                let slot = pairs
                    .entry(previous.clone())
                    .or_default()
                    .entry(following.clone())
                    .or_insert(0);
                *slot = (*slot).max(*count);
            }
            for (earlier, previous, following, count) in &saved.triples {
                if *count == 0 {
                    continue;
                }
                let slot = triples
                    .entry(earlier.clone())
                    .or_default()
                    .entry(previous.clone())
                    .or_default()
                    .entry(following.clone())
                    .or_insert(0);
                *slot = (*slot).max(*count);
            }
        }
        *self = Self::from_counts(pairs, triples);
    }
}
