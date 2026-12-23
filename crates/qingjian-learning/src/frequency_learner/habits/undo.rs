//! 单笔删除的逆操作。仅由设置页短时保存在内存。
use super::Habit;
use crate::frequency_learner::decay::Decay;
use qingjian_core::sentence::WordTransitions;
use serde::{Deserialize, Serialize};

#[derive(Serialize, Deserialize)]
pub struct HabitUndo {
    pub(super) habit: Habit,

    #[serde(default)]
    pub(super) automatic: bool,

    pub(super) count: Option<Decay>,

    pub(super) choices: Vec<(String, u32)>,

    pub(super) transitions: WordTransitions,

    pub(super) english: Option<Decay>,
}
