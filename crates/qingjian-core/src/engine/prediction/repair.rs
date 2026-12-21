//! 九键手动换字和纠错的字形恢复、音节校验与明确上屏。
use crate::engine::input_log::InputSource;
use crate::{Candidate, CandidateKind, Engine, sentence};

impl Engine {
    /// 取回首选的原始字形，供后台按读音逐字替换。排除通讯录、简拼和未输完的候选。
    pub fn editable_lead(&self, lead: &Candidate) -> Option<Candidate> {
        if self.private
            || self.is_contact(&lead.text)
            || !matches!(lead.kind, CandidateKind::Sentence | CandidateKind::Chinese)
            || !lead
                .syllables
                .iter()
                .flat_map(|s| s.chars())
                .map(|c| self.keypad().code_of(c))
                .eq(self.composition.text().chars().map(Some))
        {
            return None;
        }
        let mut raw = lead.clone();
        raw.text = self
            .traditional
            .restore(&lead.text)
            .unwrap_or_else(|| lead.text.clone());
        raw.translation = None;
        (self.repair_output(&raw.text) == lead.text).then_some(raw)
    }

    /// 预览纠错时只转换字形，不改动普通候选还原表。
    pub fn repair_output(&self, text: &str) -> String {
        self.traditional.convert(text)
    }

    /// 手动选中的本地纠错整句。学习按实际读音反查，不能把错码记成用户词。
    pub fn accept_repair(&mut self, simplified: &str) -> String {
        self.accept_aligned(simplified, None)
    }

    /// 只有明确确认的同码句才沿用完整读音学习。错键建议仍按原有分词规则处理。
    pub(crate) fn accept_aligned(
        &mut self,
        simplified: &str,
        readings: Option<Vec<String>>,
    ) -> String {
        let aligned = readings.filter(|s| {
            self.is_nine_key()
                && (2..=sentence::MAX_WORD_SYLLABLES).contains(&s.len())
                && s.len() == simplified.chars().count()
                && s.iter()
                    .flat_map(|p| p.chars())
                    .map(|c| self.keypad().code_of(c))
                    .eq(self.composition.text().chars().map(Some))
        });
        let text = self.traditional.convert_remember(simplified);
        self.accept_sentence(&text, InputSource::Sentence, aligned)
    }
}
