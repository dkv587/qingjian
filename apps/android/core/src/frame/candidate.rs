//! 帧里的一个候选。
use std::ops::Range;

use qingjian_core::{Candidate, CandidateKind};
use serde::Serialize;

use super::sense::FrameSense;

/// 候选条画一个候选要的东西；Core 的 `Candidate` 不直接过 JNI，免得 Kotlin 侧跟着 serde 形状走。
#[derive(Debug, Serialize)]
pub struct FrameCandidate {
    pub text: String,

    /// 学习语言下的译文，最多两条；下标就是 `Session::select_translation` 的 `sense`。
    pub senses: Vec<FrameSense>,

    /// 长按能不能删（Core 的 `CandidateKind::forgettable`）。
    pub forgettable: bool,

    /// 可调序时为置顶、普通或降低优先级；缺省时隐藏菜单项。
    #[serde(skip_serializing_if = "Option::is_none")]
    pub priority: Option<i8>,

    /// 来自云联想（云端词或整句补全）：候选条上画小云朵、用云端色。
    pub cloud: bool,

    /// 是通讯录里的名字：候选条在词的右上角画一个人头。
    pub contact: bool,

    /// 姓名上屏后提供的电话或邮箱，候选条可单独收起。
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub contact_detail: bool,

    /// 上屏后的联想词，与同一行的联系人详情、邮箱等补全分开。
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub follow_up: bool,

    /// 清空后的撤销操作，和普通的「撤销」候选词分开。
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub undo: bool,

    /// 和首选不一样的字（`text` 的字节范围，Core 的 `differs_from_lead`）；画候选条时再转为 UTF-16 范围。
    #[serde(skip)]
    pub diff: Vec<Range<usize>>,
}

impl FrameCandidate {
    /// 没有译文的候选（补全）。
    pub fn plain(text: &str) -> Self {
        Self {
            text: text.to_owned(),
            senses: Vec::new(),
            forgettable: false,
            priority: None,
            cloud: false,
            contact: false,
            contact_detail: false,
            follow_up: false,
            undo: false,
            diff: Vec::new(),
        }
    }

    pub fn with_priority(mut self, priority: Option<i8>) -> Self {
        self.priority = priority;
        self
    }

    pub fn with_diff(mut self, diff: Vec<Range<usize>>) -> Self {
        self.diff = diff;
        self
    }

    pub fn with_contact(mut self, contact: bool) -> Self {
        self.contact = contact;
        self
    }
}

impl From<&Candidate> for FrameCandidate {
    fn from(candidate: &Candidate) -> Self {
        Self {
            text: candidate.text.clone(),
            senses: candidate
                .translation
                .iter()
                .flat_map(|translation| translation.senses())
                .map(FrameSense::from)
                .collect(),
            forgettable: candidate.kind.forgettable(),
            priority: None,
            cloud: candidate.kind == CandidateKind::Cloud,
            contact: false,
            contact_detail: false,
            follow_up: false,
            undo: false,
            diff: Vec::new(),
        }
    }
}
