//! 上屏后的联想（#861）：中文词上屏、组句结束后，候选条接着放可能跟在后面的词，点了直接上屏并接着联想。
//! 联想词由 Core 的 [`qingjian_core::Engine::follow_ups`] 给；只在候选条上显示，空格、回车、标点照常交给应用。

use super::Session;
use crate::frame::{Frame, FrameCandidate};

/// 候选条上一次放几个联想词：一屏放得下，再多的排在后面也很少有人往后翻。
const FOLLOW_UP_COUNT: usize = 8;

impl Session {
    /// 关闭译词时，联想词要接在原候选行的位置。邮箱、算式等独立补全仍然居中。
    pub(crate) fn keep_preedit_line(&self) -> bool {
        self.hide_glosses && self.follow_up_at.is_some()
    }

    /// 刚上屏了 `committed`、组句也结束了：把联想词接在 `frame` 的候选后面。开关关着、工具框开着、日语模式不给。
    pub(super) fn offer_follow_ups(&mut self, committed: &str, frame: &mut Frame) {
        if !self.follow_ups
            || self.tools_open
            || self.kana.is_some()
            || committed.is_empty()
            || !self.engine.composition().is_empty()
        {
            return;
        }
        let words = self.engine.follow_ups(FOLLOW_UP_COUNT);
        self.show_follow_ups(committed, words, frame);
    }

    fn show_follow_ups(&mut self, committed: &str, words: Vec<String>, frame: &mut Frame) {
        let mut words = words;
        words.retain(|w| !self.priorities.blocked(w));
        if words.is_empty() {
            return;
        }
        self.follow_up_at = Some(self.completions.len());
        for word in words {
            frame.candidates.push(FrameCandidate {
                follow_up: true,
                ..FrameCandidate::plain(&word)
            });
            self.completions.push((0, word));
        }
        self.after_commit = Some(committed.to_owned());
    }

    /// 仅在本轮已有普通联想时调用。退格不会触发云请求、重写输入框或记作一次选词。
    pub(super) fn refresh_follow_ups(&mut self, before: &str, frame: &mut Frame) {
        if self.follow_ups
            && !self.tools_open
            && self.kana.is_none()
            && let Some((suffix, words)) =
                self.engine.follow_ups_after_delete(before, FOLLOW_UP_COUNT)
        {
            self.show_follow_ups(&suffix, words, frame);
        }
    }

    /// 点了联想词 `word`：上屏并记学习，接着给它后面的联想。
    pub(super) fn select_follow_up(&mut self, word: &str) -> Frame {
        let commit = self.engine.commit_follow_up(word);
        let mut frame = self.refresh(commit.clone());
        self.offer_follow_ups(&commit, &mut frame);
        frame
    }
}
