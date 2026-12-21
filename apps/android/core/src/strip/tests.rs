//! 帧里的候选换成候选条要画的东西：译文只留第一条、日文译词注假名、长译文截断、emoji 与云端标记。

use super::*;
use crate::frame::FrameSense;

/// 一个字符算 1 点宽，量得准、好算。
fn chars(text: &str, _size: f32) -> f32 {
    text.chars().count() as f32
}

fn candidate(text: &str, senses: &[(Option<&'static str>, &str, bool)]) -> FrameCandidate {
    FrameCandidate {
        text: text.to_owned(),
        senses: senses
            .iter()
            .map(|&(pos, text, fresh)| FrameSense {
                pos,
                text: text.to_owned(),
                reading: None,
                fresh,
            })
            .collect(),
        priority: None,
        forgettable: true,
        cloud: false,
        contact: false,
        contact_detail: false,
        follow_up: false,
        undo: false,
        diff: Vec::new(),
    }
}

#[test]
fn only_the_first_sense_goes_under_the_word() {
    let rows = rows(
        &[
            candidate(
                "你好",
                &[(Some("int."), "hello", false), (None, "hi", false)],
            ),
            candidate("你好像", &[(Some("phr."), "you seem", true)]),
            candidate("你哈", &[]),
        ],
        1.0,
        chars,
    );
    assert_eq!(rows[0].index, "");
    assert_eq!(
        rows[0].annotation,
        vec![
            ("int. ".to_owned(), Tone::Pos),
            ("hello".to_owned(), Tone::Gloss)
        ]
    );
    assert_eq!(rows[1].annotation[1], ("you seem".to_owned(), Tone::Fresh));
    assert!(rows[2].annotation.is_empty());
}

#[test]
fn long_glosses_are_cut_with_an_ellipsis() {
    let fit = |text: &str, room: f32| {
        fit_parts(vec![(text.to_owned(), Tone::Gloss)], room, |t| {
            chars(t, 0.0)
        })
        .into_iter()
        .map(|(text, _)| text)
        .collect::<String>()
    };
    assert_eq!(fit("hello", 5.0), "hello");
    assert_eq!(fit("hello world", 5.0), "hell…");
    assert_eq!(fit("hello", 0.0), "…");
}

#[test]
fn japanese_glosses_carry_faint_kana_after_each_kanji_run() {
    let mut word = candidate("开发", &[(Some("v."), "開発する", false)]);
    word.senses[0].reading = Some("かいはつする".to_owned());
    let rows = rows(&[word], 1.0, chars);
    assert_eq!(
        rows[0].annotation,
        vec![
            ("v. ".to_owned(), Tone::Pos),
            ("開発".to_owned(), Tone::Gloss),
            ("(かいはつ)".to_owned(), Tone::Faint),
            ("する".to_owned(), Tone::Gloss),
        ]
    );
}

#[test]
fn kana_that_does_not_fit_is_cut_with_the_gloss() {
    let mut line = candidate("床前明月光", &[(None, "床前明月光", false)]);
    line.senses[0].reading = Some("しょうぜんめいげつこう".to_owned());
    let rows = rows(&[line], 0.1, chars);
    assert_eq!(
        rows[0].annotation,
        vec![
            ("床前明月光".to_owned(), Tone::Gloss),
            ("(しょうぜん…".to_owned(), Tone::Faint),
        ]
    );
}

#[test]
fn parts_are_cut_across_segments() {
    let gloss = |t: &str| (t.to_owned(), Tone::Gloss);
    let faint = |t: &str| (t.to_owned(), Tone::Faint);
    let measure = |t: &str| chars(t, 0.0);
    let all = vec![gloss("開発"), faint("(かい)")];
    assert_eq!(fit_parts(all.clone(), 6.0, measure), all);
    assert_eq!(
        fit_parts(all.clone(), 4.0, measure),
        vec![gloss("開発"), faint("(…")]
    );
    assert_eq!(fit_parts(all.clone(), 2.0, measure), vec![gloss("開…")]);
    assert_eq!(fit_parts(all, 0.5, measure), vec![gloss("…")]);
}

#[test]
fn emoji_candidates_are_flagged() {
    assert!(has_emoji("👋"));
    assert!(has_emoji("❤️"));
    assert!(has_emoji("🇨🇳"));
    assert!(has_emoji("⌛"));
    assert!(has_emoji("⌚"));
    assert!(has_emoji("⏰"));
    assert!(!has_emoji("你好"));
    assert!(!has_emoji("hello"));
}

#[test]
fn emoji_candidates_only_hold_their_place() {
    let rows = rows(
        &[
            candidate("😄", &[]),
            candidate("👨‍👩‍👧", &[]),
            candidate("🇨🇳🇯🇵", &[]),
            candidate("微笑", &[]),
        ],
        1.0,
        chars,
    );
    assert_eq!(rows[0].text, "\u{3000}");
    assert_eq!(rows[1].text, "\u{3000}".repeat(3));
    assert_eq!(rows[2].text, "\u{3000}".repeat(2));
    assert_eq!(rows[3].text, "微笑");
}

#[test]
fn cloud_candidates_carry_the_cloud_mark() {
    let mut cloud = candidate("空间改造方案", &[]);
    cloud.cloud = true;
    let rows = rows(&[candidate("空间", &[]), cloud], 1.0, chars);
    assert!(!rows[0].cloud);
    assert!(rows[1].cloud);
}

#[test]
fn pinned_syllables_are_their_own_underlined_segment() {
    let frame = Frame {
        commit: String::new(),
        replace: 0,
        retry_keys: String::new(),
        preedit: "开kai'fa".into(),
        preedit_cursor: 7,
        preedit_pinned: (1, 4),
        notice: String::new(),
        pinyin_choices: Vec::new(),
        candidates: Vec::new(),
        expression: false,
        single_chars: false,
    };
    let preedit = preedit(&frame);
    let parts: Vec<(&str, PreeditStyle)> = preedit
        .segments
        .iter()
        .map(|s| (s.text.as_str(), s.style))
        .collect();
    assert_eq!(
        parts,
        [
            ("开", PreeditStyle::Typed),
            ("kai", PreeditStyle::Pinned),
            ("'fa", PreeditStyle::Typed)
        ]
    );
    assert_eq!(preedit.text(), "开kai'fa");
}

#[test]
fn board_strip_follows_language_setting_and_keeps_hits_below_preedit() {
    use qingjian_core::Engine;
    use qingjian_core::dictionary::Dictionary;
    use qingjian_render::KeyboardColors;

    use crate::{InputOptions, Session, appearance};

    let Ok(mut painter) = StripPainter::new() else {
        eprintln!("没有系统字体，跳过");
        return;
    };
    let engine = Engine::new(Dictionary::parse("你\tni\t9000\n").unwrap());
    let mut session = Session::new(
        engine,
        Default::default(),
        Default::default(),
        Default::default(),
    );
    let mut options: InputOptions = serde_json::from_str(
        r#"{"full_width_punctuation":true,"english_in_chinese":false,"chinese_first":true,"learning_language":"off"}"#,
    )
    .unwrap();
    session.set_options(&options);
    let mut follow_up = session.clear();
    follow_up.candidates = vec![candidate("好", &[]), candidate("们", &[])];
    session.push('n');
    let frame = session.push('i');
    for entry in appearance::themes() {
        let theme = appearance::theme(&entry.id, false);
        for size in [0.88_f32, 1.0, 1.15, 1.3] {
            painter.set_appearance(theme.id(), size);
            for dark in [false, true] {
                painter.show(&frame);
                let meta = painter
                    .paint(Some(0), 4.0, dark, session.hide_glosses)
                    .unwrap();
                let colors = KeyboardColors::of(&theme.with_dark(dark));
                assert!(meta.on_board, "{}", theme.id());
                assert_eq!(meta.background, appearance::argb(colors.board));
                let first = &meta.hits[0];
                let word = &meta.words[0];
                assert_eq!(word.index, 0);
                assert!((word.size - 72.0 * size).abs() < 0.01);
                assert!(word.y > first.y && word.y < first.y + first.height);
                assert!(first.y - meta.preedit_bottom >= 16.0, "{meta:?}");
                assert!(
                    first.y + first.height <= 62.0 * size.max(1.0) * 4.0,
                    "{meta:?}"
                );
                assert_eq!(meta.preedit_edges.len(), frame.preedit.chars().count() + 1);

                // 选词后只清掉拼音，候选格和展开箭头的位置不变。
                painter.show(&follow_up);
                painter.reserve_preedit_line();
                let next = painter
                    .paint(Some(0), 4.0, dark, session.hide_glosses)
                    .unwrap();
                assert!(next.on_board && next.preedit_edges.is_empty());
                assert_eq!(next.candidates_top, meta.candidates_top, "{}", theme.id());
                assert_eq!(next.hits[0].y, first.y);
                assert_eq!(next.hits[0].height, first.height);
                assert_eq!(next.words[0].y, word.y);
                assert_eq!(next.words[0].size, word.size);

                let plain = painter
                    .paint(None, 4.0, dark, session.hide_glosses)
                    .unwrap();
                assert_eq!(plain.words[0].color, plain.words[1].color);
                assert_eq!(plain.hits[0].y, next.hits[0].y);
                assert_eq!(plain.hits[0].width, next.hits[0].width);
            }
        }
    }
    // 独立补全不留拼音行，仍由壳居中。
    painter.show(&follow_up);
    let next = painter
        .paint(Some(0), 4.0, false, session.hide_glosses)
        .unwrap();
    assert!(next.on_board);
    assert_eq!(next.candidates_top, 0);

    // 带中文释义的英文补全保留译文行。
    follow_up.candidates = vec![candidate("hi", &[(None, "你好", false)])];
    painter.show(&follow_up);
    assert!(
        !painter
            .paint(Some(0), 4.0, false, session.hide_glosses)
            .unwrap()
            .on_board
    );

    // 切回英语，即使没有安装释义表，也不套用关闭学习时的样式。
    options.learning_language = "en".into();
    painter.show(&session.set_options(&options));
    assert!(
        !painter
            .paint(Some(0), 4.0, false, session.hide_glosses)
            .unwrap()
            .on_board
    );
}

#[test]
fn system_word_uses_utf16_for_difference_highlights() {
    let mut row = Row::plain(0, "𠀀名字");
    row.diff.push(4..7);
    let word = Word::new(
        qingjian_render::StripWord {
            index: 0,
            center: (50.0, 28.0),
            width: 54.0,
            size: 18.0,
            color: qingjian_render::Color::rgb(0, 0, 0),
            diff: Some(qingjian_render::Color::rgb(255, 0, 0)),
        },
        &row,
        (2, 1),
    );
    assert_eq!(word.diff, [[2, 3]]);
    assert_eq!((word.x, word.y), (52.0, 29.0));
    assert_eq!(word.diff_color, 0xffff0000);
}
