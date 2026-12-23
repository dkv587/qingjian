//! 九宫格的整句：把全部合法边界放进同一张字节偏移音节 DAG，只做一次统一 Viterbi，
//! 不再按结构束宽截断形状或重复转 12 遍。

use qingjian_dictionary::SyllablePattern;

use super::fuzzy;
use crate::candidate::{Candidate, CandidateKind};
use crate::engine::{Engine, Learner};
use crate::nine_key::{self, Lattice};
use crate::ranking::FUZZY_PENALTY;
use crate::sentence::{self, Conversion, LatticeEdge, SearchInput, SentenceWord};

/// 九宫格统一 DAG 的束宽：多读法与多边界汇在同一字节偏移上，略宽于全拼的 8 让竞争切法留得住。
const LATTICE_BEAM_WIDTH: usize = 16;

impl Engine {
    pub(super) fn nine_key_sentences(
        &self,
        keys: &str,
        lattice: &Lattice,
        items: &[Candidate],
    ) -> Vec<Candidate> {
        let paths = self.convert_nine_key(keys, lattice);
        let duplicate = |p: &Conversion| {
            items
                .iter()
                .any(|item| item.text == p.text && item.syllables == p.syllables)
        };
        if paths
            .first()
            .is_none_or(|c| c.word_count() < 2 || c.has_placeholder() || duplicate(c))
        {
            return Vec::new();
        }
        paths
            .into_iter()
            .enumerate()
            .filter(|(i, p)| *i == 0 || !duplicate(p))
            .map(|(_, path)| Candidate {
                text: path.text,
                kind: CandidateKind::Sentence,
                syllables: path.syllables,
                reading: None,
                translation: None,
                aux_code: None,
            })
            .collect()
    }

    /// 在字节偏移 DAG 上做一次统一整句转换；上屏时重算词序列也走这里。
    ///
    /// 末尾位置若本身已是完整音节（如 `7426` → `piao / qian / shan`），整句按精确完整音节查，
    /// 不再借末尾前缀展开成更长音节（避免 `退票` → `腿上`、`收藏里` → `收藏夹`、`渠道` → `入党`）；
    /// 词级查词仍走末尾前缀，保证半截输入的补全候选照常出现。
    fn convert_nine_key(&self, keys: &str, lattice: &Lattice) -> Vec<Conversion> {
        if !lattice.has_multi_syllable_path() {
            return Vec::new();
        }
        let end = lattice.end();
        let table = self.nine_key_table();
        let trailing_exact: Vec<Vec<Option<Vec<String>>>> = lattice
            .edges()
            .iter()
            .map(|outgoing| {
                outgoing
                    .iter()
                    .map(|edge| {
                        (edge.next == end && edge.position.complete && edge.position.prefix)
                            .then(|| {
                                let span = &keys
                                    [edge.position.start..edge.position.start + edge.position.len];
                                table.complete_syllables(span)
                            })
                            .filter(|list| !list.is_empty())
                    })
                    .collect()
            })
            .collect();
        let dictionaries = self.all_dictionaries();
        let beam = self.search_limits.beam_width.max(LATTICE_BEAM_WIDTH);
        let input = SearchInput::new(
            &dictionaries,
            &*self.language_model,
            self.personal(),
            |text| self.learner.weight(text),
            |_, _| 0.0,
        )
        .with_limits(self.search_limits);
        if !self.fuzzy.any() {
            let graph: Vec<Vec<LatticeEdge<'_>>> = lattice
                .edges()
                .iter()
                .zip(&trailing_exact)
                .map(|(outgoing, overrides)| {
                    outgoing
                        .iter()
                        .zip(overrides)
                        .map(|(edge, exact)| {
                            let patterns = match exact {
                                Some(syllables) => syllables
                                    .iter()
                                    .map(|s| SyllablePattern::complete(s))
                                    .collect(),
                                None => edge.position.patterns(),
                            };
                            LatticeEdge {
                                to: edge.next,
                                patterns,
                                penalty: 0.0,
                                aux: None,
                            }
                        })
                        .collect()
                })
                .collect();
            let plain = self.plain_nine_input(keys) && lattice.end() == keys.len();
            let context = plain.then(|| self.nine_context()).flatten();
            // 已经上屏的前文能补足短句的线索，三音节接续也可以提供备选。
            let min_syllables = if context.is_some() { 3 } else { 4 };
            let emit = |start: usize, word: &str, _: &[String]| {
                if start == 0
                    && let Some(ctx) = context.as_ref()
                {
                    return ctx.initial_bonus(word);
                }
                0.0
            };
            let input = input.with_emission(&emit);
            let (mut paths, alternative) = sentence::sentence_paths(
                &input,
                &graph,
                beam,
                &mut self.span_cache.borrow_mut(),
                |path| {
                    plain
                        && !self.language_model.is_empty()
                        && path.syllables.len() >= min_syllables
                        && path.word_count() >= 2
                        && !path.has_placeholder()
                        && (self.matches_reading(keys, &path.syllables)
                            || lattice.has_complete_path())
                },
                |left, next, after| {
                    let spoken = super::dialogue::support(&*self.language_model, left, next, after);
                    if after.is_none() && next.chars().count() >= 3 {
                        return spoken.max(super::usage::support(left, next));
                    }
                    spoken
                },
                super::intent::tail_rule,
            );
            if paths.len() > 1 {
                self.order_nine_sentences(keys, &mut paths, context.as_ref(), min_syllables);
            }
            if let Some(alt) = alternative {
                self.include_construction(keys, &mut paths, alt, min_syllables);
            }
            return paths;
        }
        // 开模糊音时按边拆成「原样（代价 0）」与「模糊新增（代价 FUZZY_PENALTY）」两条平行边，
        // 各自满足词库多写法契约且不污染格子缓存。
        struct OwnedEdge {
            to: usize,
            patterns: fuzzy::PatternList,
            penalty: f64,
        }
        let owned_edges: Vec<Vec<OwnedEdge>> = lattice
            .edges()
            .iter()
            .zip(&trailing_exact)
            .map(|(outgoing, overrides)| {
                let mut built = Vec::with_capacity(outgoing.len() * 2);
                for (edge, exact) in outgoing.iter().zip(overrides) {
                    let base: Vec<SyllablePattern<'_>> = match exact {
                        Some(syllables) => syllables
                            .iter()
                            .map(|s| SyllablePattern::complete(s))
                            .collect(),
                        None => edge.position.patterns(),
                    };
                    let (exact_patterns, fuzzy_patterns) =
                        fuzzy::split_lattice_edge(&self.fuzzy, &base);
                    if !exact_patterns.is_empty() {
                        built.push(OwnedEdge {
                            to: edge.next,
                            patterns: exact_patterns,
                            penalty: 0.0,
                        });
                    }
                    if !fuzzy_patterns.is_empty() {
                        built.push(OwnedEdge {
                            to: edge.next,
                            patterns: fuzzy_patterns,
                            penalty: FUZZY_PENALTY,
                        });
                    }
                }
                built
            })
            .collect();
        let graph: Vec<Vec<LatticeEdge<'_>>> = owned_edges
            .iter()
            .map(|outgoing| {
                outgoing
                    .iter()
                    .map(|edge| LatticeEdge {
                        to: edge.to,
                        patterns: edge
                            .patterns
                            .iter()
                            .map(|(text, complete)| SyllablePattern {
                                text,
                                complete: *complete,
                            })
                            .collect(),
                        penalty: edge.penalty,
                        aux: None,
                    })
                    .collect()
            })
            .collect();
        sentence::convert_lattice_paths(&input, &graph, beam, 1, &mut self.span_cache.borrow_mut())
    }

    /// 九宫格缓冲区的整句词序列（文本对得上才算）。
    pub(in crate::engine) fn nine_key_sentence_words(
        &self,
        candidate: &Candidate,
    ) -> Option<Vec<SentenceWord>> {
        let keys = self.composition.scope();
        let (lattice, _) = nine_key::lattice_with_table(keys, self.nine_key_table());
        self.convert_nine_key(keys, &lattice)
            .into_iter()
            .find(|p| p.text == candidate.text && p.syllables == candidate.syllables)
            .map(|p| p.words)
    }
}
