//! 九键查词单桶的有界预选。每个命中至多算一次预选键，保留同分项原先的分批顺序。

use crate::ranking::{PreselectKey, Scored};

/// 单键大前缀（如 9 覆盖 w/x/y/z）可命中数十万项，限制移动端临时堆的峰值。
pub(super) const COMPACT_AT: usize = 2048;

pub(super) struct Bucket<'a> {
    items: Vec<Scored<'a>>,
    pool: Vec<(PreselectKey, Scored<'a>)>,
    keep: usize,
}

impl<'a> Bucket<'a> {
    pub(super) fn new(limit: usize) -> Self {
        let keep = limit * 2;
        debug_assert!(keep > 0 && keep < COMPACT_AT);
        Self {
            items: Vec::new(),
            pool: Vec::new(),
            keep,
        }
    }

    pub(super) fn push(&mut self, item: Scored<'a>) {
        // 小集合直接送去精排。达到水位后只往带键的池里追加，不反复搬回旧命中。
        if self.pool.is_empty() {
            self.items.push(item);
            if self.items.len() == COMPACT_AT {
                self.compact();
            }
        } else {
            self.pool.push((item.preselect_key(), item));
            if self.pool.len() == COMPACT_AT {
                self.compact();
            }
        }
    }

    pub(super) fn finish(mut self) -> Vec<Scored<'a>> {
        if self.items.len() + self.pool.len() > self.keep * 2 {
            self.compact();
        }
        if !self.pool.is_empty() {
            self.items
                .extend(self.pool.into_iter().map(|(_, item)| item));
        }
        self.items
    }

    fn compact(&mut self) {
        if self.pool.is_empty() {
            self.pool.extend(
                self.items
                    .drain(..)
                    .map(|item| (item.preselect_key(), item)),
            );
        }
        self.pool
            .select_nth_unstable_by(self.keep, |a, b| b.0.cmp(&a.0));
        self.pool.truncate(self.keep);
    }
}
