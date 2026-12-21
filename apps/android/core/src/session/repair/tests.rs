//! 直接注入工作线程回包，不依赖下载词库或调度时机。
use std::sync::{Arc, mpsc};

use qingjian_core::Engine;
use qingjian_core::nine_key::Keypad;
use qingjian_dictionary::Dictionary;

use super::{Repair, SearchResult};
use crate::Session;

fn composing() -> Session {
    let mut session = Session::new(
        Engine::new(Dictionary::default()),
        Default::default(),
        Default::default(),
        Default::default(),
    );
    session.set_nine_key(Some(Keypad::Nine));
    session.retry_keys("649242662");
    session
}

fn pending(session: &mut Session) -> mpsc::Sender<SearchResult> {
    let (sender, receiver) = mpsc::channel();
    session.repair = Some(Repair {
        keys: session.engine.composition().text().to_owned(),
        same_keys: false,
        first: String::new(),
        changes: Default::default(),
        receiver,
        results: Vec::new(),
        _live: Arc::new(()),
    });
    sender
}

#[test]
fn alternatives_skip_displayed_and_blocked_forms_before_limiting_to_three() {
    let mut s = composing();
    s.set_traditional(true);
    s.engine.set_blocked_words(vec!["禁止".into()]);
    s.candidates.items.push(qingjian_core::Candidate {
        text: "明天見".into(),
        kind: qingjian_core::CandidateKind::Chinese,
        syllables: Vec::new(),
        reading: None,
        translation: None,
        aux_code: None,
    });
    let tx = pending(&mut s);
    s.repair.as_mut().unwrap().same_keys = true;
    tx.send((
        ["明天见", "禁止", "再见", "再見", "你好", "谢谢", "晚安"]
            .map(String::from)
            .to_vec(),
        Default::default(),
    ))
    .unwrap();
    drop(tx);
    assert_eq!(s.poll_repair().unwrap(), ["再見", "你好", "謝謝"]);
    assert_eq!(s.poll_repair().unwrap(), ["再見", "你好", "謝謝"]);
    assert_eq!(s.engine.composition().text(), "649242662");
    let chosen = s.select_repair(2);
    assert_eq!(chosen.commit, "謝謝");
    assert_eq!(chosen.retry_keys, "649242662");
    assert!(s.select_repair(2).commit.is_empty());
}

#[test]
fn changing_search_tabs_drops_old_messages_and_private_mode_disables_both() {
    let mut s = composing();
    let old = pending(&mut s);
    assert!(s.start_alternatives());
    assert!(old.send((vec!["过期".into()], Default::default())).is_err());
    let next = pending(&mut s);
    s.repair.as_mut().unwrap().same_keys = true;
    assert!(s.start_repair());
    assert!(
        next.send((vec!["过期".into()], Default::default()))
            .is_err()
    );
    s.set_private(true);
    assert!(!s.start_alternatives());
    assert!(!s.start_repair());
}

#[test]
fn display_does_not_commit_and_selection_consumes_the_result_once() {
    let mut s = composing();
    s.set_traditional(true);
    s.toggle_single_chars();
    let tx = pending(&mut s);
    assert_eq!(s.poll_repair(), None);
    tx.send((vec!["你好".into(), "明天见".into()], Default::default()))
        .unwrap();
    assert_eq!(s.poll_repair().unwrap(), ["你好", "明天見"]);
    assert_eq!(s.engine.composition().text(), "649242662");
    let frame = s.select_repair(1);
    assert_eq!(frame.commit, "明天見");
    assert!(!frame.single_chars && frame.preedit.is_empty());
    assert_eq!(frame.retry_keys, "649242662");
    assert!(s.select_repair(1).commit.is_empty());
}

#[test]
fn cancellation_or_input_change_discards_both_pending_and_visible_results() {
    let mut s = composing();
    let tx = pending(&mut s);
    s.cancel_repair();
    assert!(tx.send((vec!["过期".into()], Default::default())).is_err());
    assert!(s.select_repair(0).commit.is_empty());
    for action in 0..5 {
        let mut s = composing();
        let tx = pending(&mut s);
        tx.send((vec!["过期".into()], Default::default())).unwrap();
        assert_eq!(s.poll_repair().unwrap(), ["过期"]);
        match action {
            0 => {
                s.backspace(false);
            }
            1 => {
                s.push('2');
            }
            2 => {
                s.reset();
                s.retry_keys("649242662");
            }
            3 => {
                s.set_nine_key(None);
            }
            _ => s.set_private(true),
        }
        assert!(s.select_repair(0).commit.is_empty());
    }
}

#[test]
fn requires_a_whole_unpinned_chinese_nine_key_buffer() {
    let mut s = composing();
    assert!(s.can_repair());
    s.engine.move_cursor_left();
    assert!(!s.can_repair());
    s.engine.move_cursor_end();
    s.clear();
    s.retry_keys("ni'426");
    assert!(!s.start_repair());
    s.clear();
    s.set_nine_key(Some(Keypad::Fourteen));
    s.retry_keys("649242662");
    assert!(!s.start_repair());
}

#[test]
fn dictionary_absence_keeps_original_input() {
    let mut s = composing();
    assert!(s.start_repair());
    let end = std::time::Instant::now() + std::time::Duration::from_secs(3);
    while s.poll_repair().is_none() {
        assert!(std::time::Instant::now() < end);
        std::thread::sleep(std::time::Duration::from_millis(5));
    }
    assert!(s.select_repair(0).commit.is_empty());
    assert_eq!(s.engine.composition().text(), "649242662");
}

#[test]
fn second_page_uses_original_indices_after_conversion_and_filtering() {
    let mut s = composing();
    s.set_traditional(true);
    s.engine.set_blocked_words(vec!["禁止".into()]);
    let tx = pending(&mut s);
    tx.send((
        ["你好", "明天见", "明天見", "谢谢", "禁止", "现在"]
            .map(String::from)
            .to_vec(),
        Default::default(),
    ))
    .unwrap();
    assert_eq!(s.poll_repair().unwrap(), ["你好", "明天見", "謝謝", "現在"]);
    let frame = s.select_repair(3);
    assert_eq!(frame.commit, "現在");
    assert_eq!(frame.retry_keys, "649242662");
    assert!(s.select_repair(3).commit.is_empty());
}

#[test]
fn last_visible_repair_cannot_commit_after_deletion() {
    let mut s = composing();
    let tx = pending(&mut s);
    tx.send((
        ["甲", "乙", "丙", "丁", "戊", "己"]
            .map(String::from)
            .to_vec(),
        Default::default(),
    ))
    .unwrap();
    assert_eq!(s.poll_repair().unwrap().len(), 6);
    s.backspace(false);
    assert!(s.select_repair(5).commit.is_empty());
}

fn editing() -> Session {
    let mut s = composing();
    s.candidates.items.push(qingjian_core::Candidate {
        text: "我去件".into(),
        kind: qingjian_core::CandidateKind::Sentence,
        syllables: Vec::new(),
        reading: None,
        translation: None,
        aux_code: None,
    });
    let tx = pending(&mut s);
    let job = s.repair.as_mut().unwrap();
    job.same_keys = true;
    job.first = "我去件".into();
    let dict = Dictionary::parse("我去件\two qu jian\t9000\n取\tqu\t20\n").unwrap();
    let (_, edits) = qingjian_core::nine_key::repair::editable_alternatives(
        &Engine::new(dict),
        "96785426",
        "我去件",
        || false,
    );
    tx.send((vec![], edits)).unwrap();
    assert!(s.poll_repair().unwrap().is_empty());
    s
}

#[test]
fn replacement_requires_the_same_composition_and_valid_indices() {
    let mut s = editing();
    s.backspace(false);
    assert!(s.replacement_preview().is_none());
    assert!(s.select_replacements(&[-1, 0, -1]).commit.is_empty());
    let mut s = editing();
    s.candidates.items.clear();
    assert!(s.select_replacements(&[-1, 0, -1]).commit.is_empty());
    assert!(
        editing()
            .select_replacements(&[-1, 1, -1])
            .commit
            .is_empty()
    );
    assert!(
        editing()
            .select_replacements(&[-1, -1, -1, 0])
            .commit
            .is_empty()
    );
}

#[test]
fn replacement_only_commits_once_after_explicit_selection() {
    let mut s = editing();
    let (preview, changes) = s.replacement_preview().unwrap();
    assert_eq!(preview, "我去件");
    assert_eq!(changes[1], ["我取件"]);
    assert_eq!(s.engine.composition().text(), "649242662");
    let frame = s.select_replacements(&[-1, 0, -1]);
    assert_eq!(frame.commit, "我取件");
    assert_eq!(frame.retry_keys, "649242662");
    assert!(s.select_replacements(&[-1, 0, -1]).commit.is_empty());
}
