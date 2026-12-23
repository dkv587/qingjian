//! 按用户实际看到的首选判断改选，只削弱该读音的排序记忆。
use crate::{Candidate, CandidateKind, Engine, Learner};

#[derive(Debug, Clone, PartialEq, Eq)]
pub(in crate::engine) struct SkippedChoice {
    pub(super) reading: String,

    pub(in crate::engine) text: String,

    pub(super) amount: u32,
}

impl Engine {
    /// 壳调整顺序后，显式改选时传实际首选。手动调序的候选由壳排除。
    pub fn commit_alternative(&mut self, candidate: &Candidate, lead: &Candidate) -> String {
        let Some((mut skipped, repeated)) = self.skipped_choice(lead, candidate) else {
            return self.commit(candidate);
        };
        let text = self.commit(candidate);
        if !text.is_empty()
            && self.composition.is_empty()
            && let Some(last) = self.recent_commits.last_mut()
            && last.text == candidate.text
            && last.chosen.is_some()
        {
            if repeated {
                skipped.amount = self.learner.reduce_choice(&skipped.reading, &skipped.text);
            }
            last.skipped = Some(skipped);
        }
        text
    }

    fn skipped_choice(&self, lead: &Candidate, pick: &Candidate) -> Option<(SkippedChoice, bool)> {
        let scope = self.composition.scope();
        if self.learner.muted()
            || scope.is_empty()
            || self.composition.text() != scope
            || !self.held.is_empty()
            || self.composition.single_chars()
            || self.english_mode
            || self.zhuyin
            || self.shuangpin.is_some()
            || self.is_code_mode()
            || lead.text == pick.text
            || lead.syllables.len() != pick.syllables.len()
            || lead.syllables.len() < 2
            || self.recent_commits.last().is_some_and(|c| c.erased > 0)
        {
            return None;
        }
        for word in [lead, pick] {
            if word.kind != CandidateKind::Chinese
                || self.is_contact(&word.text)
                || self.traditional.restore(&word.text).is_some()
                || !self.matches_reading(scope, &word.syllables)
            {
                return None;
            }
        }
        let reading = lead.syllables.concat();
        if self.learner.choice_weight(&reading, &lead.text) == 0 {
            return None;
        }
        // 只看当前输入链里最近一次对这个词的取舍。中途选回、改选其他词或离开输入框即中断。
        let previous = self.recent_commits.iter().rev().find(|c| {
            c.text == lead.text || c.skipped.as_ref().is_some_and(|s| s.text == lead.text)
        });
        let repeated = previous.is_some_and(|c| {
            c.text == pick.text
                && c.erased == 0
                && c.input
                    .bytes()
                    .eq(pick.syllables.iter().flat_map(|s| s.bytes()))
                && c.skipped.as_ref().is_some_and(|s| s.reading == reading)
        });
        Some((
            SkippedChoice {
                reading,
                text: lead.text.clone(),
                amount: 0,
            },
            repeated,
        ))
    }
}
