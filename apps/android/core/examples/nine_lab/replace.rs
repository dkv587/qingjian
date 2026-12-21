//! 九键首选局部换字实验。每个位置独立查找，生成列表后才用目标句计分。
use std::collections::BTreeMap;
use std::time::Instant;

use qingjian_android::Session;
use qingjian_core::Engine;
use qingjian_core::nine_key::{Keypad, complete_syllables, repair};
use qingjian_core::sentence::{SpanCache, score_text_trigram};
use qingjian_dictionary::SyllablePattern;

use crate::{GROUPS, codes, mobile, rank};

const EXTRA: &str = include_str!("errands.tsv");

// 只用原按键的完整音节。两字词可能重新分音节，所以尝试每个内部分界。
fn replacements(engine: &Engine, keys: &str, width: usize) -> Vec<String> {
    let mut pool = BTreeMap::new();
    let mut collect = |parts: &[&str]| {
        let sounds: Vec<_> = parts
            .iter()
            .map(|p| complete_syllables(p, Keypad::Nine))
            .collect();
        if sounds.iter().any(Vec::is_empty) {
            return;
        }
        let patterns: Vec<Vec<_>> = sounds
            .iter()
            .map(|row| row.iter().map(|s| SyllablePattern::complete(s)).collect())
            .collect();
        for dict in std::iter::once(engine.dictionary()).chain(engine.extra_dictionaries()) {
            for hit in dict.lookup_exact_alt(&patterns) {
                if hit.text.chars().count() == width
                    && hit
                        .syllables()
                        .flat_map(str::chars)
                        .map(|c| Keypad::Nine.code_of(c))
                        .eq(keys.chars().map(Some))
                {
                    let freq = pool.entry(hit.text).or_insert(0);
                    *freq = hit.frequency.max(*freq);
                }
            }
        }
    };
    if width == 1 {
        collect(&[keys]);
    } else {
        for split in 1..keys.len() {
            collect(&[&keys[..split], &keys[split..]]);
        }
    }
    let mut words: Vec<_> = pool.into_iter().collect();
    words.sort_by_key(|(_, freq)| std::cmp::Reverse(*freq));
    words
        .into_iter()
        .take(64)
        .map(|(text, _)| text.to_owned())
        .collect()
}

fn compare(
    engine: &Engine,
    text: &[char],
    pos: usize,
    syllables: &[String],
) -> (Vec<String>, Vec<String>, Vec<String>) {
    let keys = codes(&syllables.concat());
    let end = pos + syllables.len();
    let before: String = text[..pos].iter().collect();
    let after: String = text[end..].iter().collect();
    let original: String = text[pos..end].iter().collect();
    let score = |w: String| {
        let phrase = format!("{before}{w}{after}");
        let score =
            score_text_trigram(&phrase, engine.language_model()).unwrap_or(f64::NEG_INFINITY);
        (phrase, score)
    };
    let mut words: Vec<_> = replacements(engine, &keys, syllables.len())
        .into_iter()
        .filter(|w| w != &original)
        .map(score)
        .collect();
    let frequency = words.iter().map(|(s, _)| s.clone()).collect();
    words.sort_by(|a, b| b.1.total_cmp(&a.1));
    let context = words.iter().map(|(s, _)| s.clone()).collect();
    // 两个连续单字未必收录成词，再查原键串下的两音节组合，保留两侧文字。
    if syllables.len() == 2 {
        for w in repair::alternatives(engine, &keys, || false) {
            if w != original && w.chars().count() == 2 {
                let pair = score(w);
                if !words.iter().any(|(s, _)| s == &pair.0) {
                    words.push(pair);
                }
            }
        }
        words.sort_by(|a, b| b.1.total_cmp(&a.1));
    }
    (
        frequency,
        context,
        words.into_iter().map(|(s, _)| s).collect(),
    )
}

pub(super) fn run(session: &mut Session, engine: &Engine) {
    println!(
        "group\tgoal\tkeys\tfirst\tbase\talt\tmapped\twidth\tpos\tfreq\tcontext\tcombined\tms\tsample"
    );
    for (group, cases) in GROUPS.into_iter().chain([("errands", EXTRA)]) {
        for line in cases.lines() {
            let (letters, goal) = line.split_once('\t').unwrap();
            let keys = codes(letters);
            let current = mobile(session, &keys);
            let first = current.first().map_or("", String::as_str);
            let base = rank(&current, goal);
            let (alternatives, changes) =
                repair::editable_alternatives(engine, &keys, first, || false);
            let alt = rank(
                &alternatives
                    .into_iter()
                    .filter(|s| !current.contains(s))
                    .take(3)
                    .collect::<Vec<_>>(),
                goal,
            );
            let chars: Vec<_> = first.chars().collect();
            let path = repair::full_paths(engine, &keys, &mut SpanCache::default())
                .into_iter()
                .find(|p| p.text == first && p.syllables.len() == chars.len());
            let prefix = format!("{group}\t{goal}\t{keys}\t{first}\t{base}\t{alt}");
            let Some(path) = path else {
                println!("{prefix}\t0\t0\t0\t0\t0\t0\t0\t");
                continue;
            };
            for width in 1..=2 {
                for pos in 0..chars.len().saturating_sub(width - 1) {
                    let start = Instant::now();
                    let (freq, context, combined) =
                        compare(engine, &chars, pos, &path.syllables[pos..pos + width]);
                    let ms = start.elapsed().as_secs_f64() * 1000.;
                    if width == 1 && chars.len() > 1 {
                        let actual = changes.rows.get(pos).map(Vec::as_slice).unwrap_or_default();
                        assert_eq!(actual, &context[..context.len().min(5)], "{first} at {pos}");
                    }
                    println!(
                        "{prefix}\t1\t{width}\t{pos}\t{}\t{}\t{}\t{ms:.3}\t{}",
                        rank(&freq, goal),
                        rank(&context, goal),
                        rank(&combined, goal),
                        combined[..combined.len().min(5)].join("|")
                    );
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use qingjian_dictionary::Dictionary;

    #[test]
    fn same_keys_preserve_the_rest_of_the_sentence() {
        let dict = Dictionary::parse("去\tqu\t30\n取\tqu\t20\n来\tlai\t40\n").unwrap();
        let engine = Engine::new(dict);
        let text = ['我', '去', '件'];
        let (a, b, c) = compare(&engine, &text, 1, &["qu".into()]);
        assert_eq!(a, ["我取件"]);
        assert_eq!(b, a);
        assert_eq!(c, a);
    }

    #[test]
    fn all_inputs_unique() {
        let mut seen = std::collections::BTreeSet::new();
        for (_, cases) in GROUPS.into_iter().chain([("errands", EXTRA)]) {
            for line in cases.lines() {
                let (letters, goal) = line.split_once('\t').unwrap();
                assert!(letters.bytes().all(|c| c.is_ascii_lowercase()));
                assert!(!goal.is_empty() && seen.insert(codes(letters)), "{goal}");
            }
        }
        assert_eq!(seen.len(), 192);
    }
}
