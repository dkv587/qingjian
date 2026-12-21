//! 九键首选逐字替换。只返回原键串能拼出的整句，保留其余位置的原文与显示字形。
use std::collections::BTreeMap;

use qingjian_dictionary::SyllablePattern;

use crate::nine_key::{Keypad, complete_syllables};
use crate::sentence::{Conversion, score_text_trigram};
use crate::{Candidate, Engine};

/// 保留搜索时核对过的原文与读音。界面只回传每个位置的下标，-1 保留原字。
#[derive(Default)]
pub struct Edits {
    pub rows: Vec<Vec<String>>,

    readings: BTreeMap<String, Vec<String>>,
}

impl Edits {
    pub(super) fn remember(&mut self, path: &Conversion) {
        self.readings
            .entry(path.text.clone())
            .or_insert_with(|| path.syllables.clone());
    }

    pub fn accept(&self, engine: &mut Engine, text: &str) -> String {
        engine.accept_aligned(text, self.readings.get(text).cloned())
    }

    pub fn apply(&self, engine: &mut Engine, first: &str, picks: &[i32]) -> Option<String> {
        if picks.len() != self.rows.len() || first.chars().count() != picks.len() {
            return None;
        }
        let mut shown: Vec<_> = first.chars().collect();
        let mut combined: Option<(Vec<char>, Vec<String>)> = None;
        for (pos, &pick) in picks.iter().enumerate() {
            if pick == -1 {
                continue;
            }
            let raw = self.rows[pos].get(usize::try_from(pick).ok()?)?;
            let readings = self.readings.get(raw)?;
            let (text, sounds) =
                combined.get_or_insert_with(|| (raw.chars().collect(), readings.clone()));
            *text.get_mut(pos)? = raw.chars().nth(pos)?;
            *sounds.get_mut(pos)? = readings.get(pos)?.clone();
            shown[pos] = engine.repair_output(raw).chars().nth(pos)?;
        }
        let (chars, sounds) = combined?;
        let raw: String = chars.into_iter().collect();
        let preview: String = shown.into_iter().collect();
        if engine.repair_output(&raw) != preview
            || engine
                .blocked_words()
                .iter()
                .any(|w| raw.contains(w) || preview.contains(w))
        {
            return None;
        }
        Some(engine.accept_aligned(&raw, Some(sounds)))
    }
}

pub(super) fn choices(
    engine: &Engine,
    paths: &[Conversion],
    edits: &mut Edits,
    first: &str,
    cancelled: impl Fn() -> bool,
) -> Vec<Vec<String>> {
    let len = first.chars().count();
    if len < 2 || cancelled() {
        return Vec::new();
    }
    let Some(path) = paths.iter().find(|p| {
        p.syllables.len() == len
            && p.text.chars().count() == len
            && engine.repair_output(&p.text) == first
    }) else {
        return Vec::new();
    };
    generate(engine, &path.text, &path.syllables, edits, cancelled)
}

impl Edits {
    /// 已学首选可能不在随包模型的路径里。只接受能按完整音节回拼原键串的本地中文候选。
    pub fn include_lead(
        &mut self,
        engine: &Engine,
        lead: &Candidate,
        cancelled: impl Fn() -> bool,
    ) {
        if self.rows.is_empty() && lead.syllables.len() >= 2 {
            self.rows = generate(engine, &lead.text, &lead.syllables, self, cancelled);
        }
    }
}

fn generate(
    engine: &Engine,
    text: &str,
    syllables: &[String],
    edits: &mut Edits,
    cancelled: impl Fn() -> bool,
) -> Vec<Vec<String>> {
    let first = engine.repair_output(text);
    let len = first.chars().count();
    if text.chars().count() != len || syllables.len() != len {
        return Vec::new();
    }
    let mut result = Vec::with_capacity(len);
    for (pos, (start, ch)) in text.char_indices().enumerate() {
        if cancelled() {
            return Vec::new();
        }
        // 路径已核对过每个字母对应的按键。
        let keys: String = syllables[pos]
            .chars()
            .filter_map(|c| Keypad::Nine.code_of(c))
            .collect();
        let mut scores = Vec::new();
        for (word, reading) in pool(engine, &keys) {
            if word.starts_with(ch) {
                continue;
            }
            let phrase = format!("{}{word}{}", &text[..start], &text[start + ch.len_utf8()..]);
            let score =
                score_text_trigram(&phrase, engine.language_model()).unwrap_or(f64::NEG_INFINITY);
            scores.push((phrase, score, reading));
        }
        scores.sort_by(|a, b| b.1.total_cmp(&a.1));
        let mut row = Vec::new();
        let mut seen = Vec::new();
        for (raw, _, reading) in scores {
            let displayed = engine.repair_output(&raw);
            // 繁体词组转换可能连带改变旁边的字。
            if displayed.chars().count() != len
                || !first
                    .chars()
                    .zip(displayed.chars())
                    .enumerate()
                    .all(|(i, (a, b))| (i == pos) == (a != b))
                || engine
                    .blocked_words()
                    .iter()
                    .any(|b| raw.contains(b) || displayed.contains(b))
                || seen.contains(&displayed)
            {
                continue;
            }
            seen.push(displayed);
            let mut sounds = syllables.to_vec();
            sounds[pos] = reading.to_owned();
            edits.readings.insert(raw.clone(), sounds);
            row.push(raw);
            if row.len() == 5 {
                break;
            }
        }
        result.push(row);
    }
    if result.iter().all(Vec::is_empty) {
        Vec::new()
    } else {
        result
    }
}

fn pool<'a>(engine: &'a Engine, keys: &str) -> Vec<(&'a str, &'a str)> {
    let sounds = complete_syllables(keys, Keypad::Nine);
    let patterns = [sounds
        .iter()
        .map(|s| SyllablePattern::complete(s))
        .collect::<Vec<_>>()];
    let mut words = BTreeMap::new();
    for dict in std::iter::once(engine.dictionary()).chain(engine.extra_dictionaries()) {
        for hit in dict.lookup_exact_alt(&patterns) {
            if hit.text.chars().count() == 1
                && hit
                    .syllables()
                    .flat_map(str::chars)
                    .map(|c| Keypad::Nine.code_of(c))
                    .eq(keys.chars().map(Some))
                && let Some(sound) = hit.syllables().next()
            {
                let best = words.entry(hit.text).or_insert((hit.frequency, sound));
                if hit.frequency > best.0 {
                    *best = (hit.frequency, sound);
                }
            }
        }
    }
    let mut words: Vec<_> = words.into_iter().collect();
    words.sort_by_key(|(_, (freq, _))| std::cmp::Reverse(*freq));
    words
        .into_iter()
        .take(64)
        .map(|(text, (_, reading))| (text, reading))
        .collect()
}

#[cfg(test)]
mod tests {
    use crate::Engine;
    use crate::nine_key::repair::editable_alternatives;
    use qingjian_dictionary::Dictionary;

    #[test]
    fn traditional_output_only_changes_the_requested_character() {
        let mut engine = Engine::new(
            Dictionary::parse("明天建\tming tian jian\t9999\n见\tjian\t100\n剑\tjian\t50\n")
                .unwrap(),
        );
        engine.set_traditional(crate::TraditionalVariant::Taiwan);
        engine.set_blocked_words(vec!["劍".into()]);
        let keys = "646484265426";
        let rows = editable_alternatives(&engine, keys, "明天建", || false)
            .1
            .rows;
        assert_eq!(rows[2], ["明天见"]);
        assert_eq!(engine.repair_output(&rows[2][0]), "明天見");
        assert!(
            editable_alternatives(&engine, keys, "明天建", || true)
                .1
                .rows
                .is_empty()
        );
    }

    #[test]
    fn replaces_only_one_position_and_respects_blocking() {
        let mut engine = Engine::new(
            Dictionary::parse(
                "我去件\two qu jian\t9000\n去\tqu\t500\n取\tqu\t300\n来\tlai\t80\n见\tjian\t100\n",
            )
            .unwrap(),
        );
        let query = |e: &Engine, s| editable_alternatives(e, "96785426", s, || false).1.rows;
        let rows = query(&engine, "我去件");
        assert_eq!(rows.len(), 3);
        assert!(rows[0].is_empty());
        assert_eq!(rows[1], ["我取件"]);
        assert_eq!(rows[2], ["我去见"]);
        assert!(query(&engine, "去件").is_empty());
        engine.set_blocked_words(vec!["我取".into(), "见".into()]);
        assert!(query(&engine, "我去件").is_empty());
    }
}
