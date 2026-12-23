//! 九宫格流式查词的收集器。常规词与首音节单字各自预选，避免大量前缀词挤掉单字。

use super::bucket::Bucket;
use crate::engine::MAX_CANDIDATES;
use crate::ranking::Scored;

pub(super) struct NineKeyCollector<'a> {
    scored: Bucket<'a>,
    singles: Bucket<'a>,
    multi_syllable: bool,
    lattice_end: usize,
}

impl<'a> NineKeyCollector<'a> {
    pub(super) fn new(multi_syllable: bool, lattice_end: usize, single_limit: usize) -> Self {
        Self {
            scored: Bucket::new(MAX_CANDIDATES),
            singles: Bucket::new(single_limit),
            multi_syllable,
            lattice_end,
        }
    }

    pub(super) fn push(&mut self, item: Scored<'a>) {
        if self.multi_syllable
            && item.coverage < self.lattice_end
            && item.hit.text.chars().count() == 1
        {
            self.singles.push(item);
        } else {
            self.scored.push(item);
        }
    }

    pub(super) fn finish(self) -> (Vec<Scored<'a>>, Vec<Scored<'a>>) {
        (self.scored.finish(), self.singles.finish())
    }
}

#[cfg(test)]
mod tests {
    use super::super::bucket::COMPACT_AT;
    use super::{MAX_CANDIDATES, NineKeyCollector, Scored};
    use crate::ranking::FIRST_SYLLABLE_CHARS_KEPT;
    use qingjian_dictionary::Match;

    // 原先每批从头计算全部预选键。除了入选集合，还要核对同分项的先后顺序。
    fn reference(items: &mut Vec<Scored<'static>>, keep: usize) {
        let mut keyed: Vec<_> = items
            .drain(..)
            .map(|item| (item.preselect_key(), item))
            .collect();
        keyed.select_nth_unstable_by(keep, |a, b| b.0.cmp(&a.0));
        items.extend(keyed.into_iter().take(keep).map(|(_, item)| item));
    }

    #[test]
    fn repeated_compaction_preserves_ties_and_tail_order_in_both_buckets() {
        let single = FIRST_SYLLABLE_CHARS_KEPT;
        let at = COMPACT_AT;
        for count in [
            0,
            1,
            single * 4,
            single * 4 + 1,
            at - 1,
            at,
            at + 1,
            at + MAX_CANDIDATES * 2,
            50_003,
        ] {
            let mut collector = NineKeyCollector::new(true, 5, single);
            let mut words = Vec::new();
            let mut chars = Vec::new();
            for i in 0..count {
                for (bucket, keep, text, coverage) in [
                    (&mut words, MAX_CANDIDATES * 2, ["明天", "明年"][i % 2], 5),
                    (&mut chars, single * 2, ["明", "名"][i % 2], 3),
                ] {
                    let item = Scored {
                        hit: Match {
                            text,
                            pinyin: "ming",
                            frequency: (i % 13) as u32,
                            reading_total: 0,
                            tones: Default::default(),
                            secondary: false,
                            exact: true,
                        },
                        full_last: true,
                        coverage,
                        abbreviated: 0,
                        weight: (i % 7) as u32,
                        penalty: if i.is_multiple_of(5) { 0.25 } else { 0.0 },
                        tone_cost: 0,
                        split: false,
                    };
                    collector.push(item);
                    bucket.push(item);
                    if bucket.len() == at {
                        reference(bucket, keep);
                    }
                }
            }
            for (items, keep) in [(&mut words, MAX_CANDIDATES * 2), (&mut chars, single * 2)] {
                if items.len() > keep * 2 {
                    reference(items, keep);
                }
            }
            let (actual_words, actual_chars) = collector.finish();
            assert_eq!(actual_words, words);
            assert_eq!(actual_chars, chars);
        }
    }
}
