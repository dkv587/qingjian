//! 九键离线对照实验。只读仓库生成的词库和合成样本，不写用户目录，不改变产品配置。
//! 在根目录运行 cargo run -p qingjian-android --example nine_lab。
mod alternatives;
mod context;
mod continuation;
mod personal;
mod ranking;
mod repairs;
mod replace;
mod touch;

use std::path::Path;

use qingjian_android::{Session, assemble};
use qingjian_core::Engine;
use qingjian_core::nine_key::{Keypad, repair::full_paths};
use qingjian_core::sentence::{SearchLimits, SpanCache};
use qingjian_dictionary::Dictionary;
use qingjian_lm::LanguageModelFiles;

const DATA: &str = "data/generated";
const CASES: &str = include_str!("cases.tsv");

const GROUPS: [(&str, &str); 3] = [
    ("original", CASES),
    ("extra", include_str!("extra.tsv")),
    ("daily", include_str!("daily.tsv")),
];

fn engine(with_model: bool, wide: bool) -> Engine {
    let data = Path::new(DATA);
    let mut engine = Engine::new(Dictionary::from_path(data.join("dict.qj")).unwrap());
    let mut general = Dictionary::from_path(data.join("dicts/general.qj")).unwrap();
    general.set_secondary(true);
    let idioms = Dictionary::from_path(data.join("dicts/idioms.qj")).unwrap();
    engine.set_extra_dictionaries(vec![general, idioms]);
    if with_model {
        let model = LanguageModelFiles::find_lite(data).unwrap().load().unwrap();
        engine = engine.with_language_model(Box::new(model));
    }
    if wide {
        engine.set_search_limits(SearchLimits {
            span_candidates: 12,
            abbreviated_span_candidates: 40,
            beam_width: 32,
        });
    }
    engine.set_nine_key(true);
    engine
}

fn codes(letters: &str) -> String {
    letters
        .chars()
        .map(|c| Keypad::Nine.code_of(c).unwrap())
        .collect()
}

fn query(engine: &mut Engine, keys: &str) -> Vec<String> {
    engine.clear();
    engine.break_chain();
    engine.history_mut().clear();
    engine.set_input(keys);
    engine
        .query()
        .unwrap()
        .candidates
        .items
        .into_iter()
        .take(60)
        .map(|c| c.text)
        .collect()
}

fn rank(list: &[String], target: &str) -> usize {
    list.iter().position(|s| s == target).map_or(0, |i| i + 1)
}

// 基准走真实会话，逐键输入，禁用译文。其余变体直接查引擎，避免同时改变输入框状态。
fn android_session(user: &Path) -> Session {
    let data = Path::new(DATA);
    let core = assemble(data, user).unwrap();
    let mut session = Session::new(core, data.join("wubi86.qj"), data.into(), user.into());
    let options = serde_json::from_str(
        r#"{"full_width_punctuation":true,"english_in_chinese":true,"chinese_first":false,"learning_language":"off"}"#,
    ).unwrap();
    session.set_options(&options);
    session.set_nine_key(Some(Keypad::Nine));
    session
}

fn mobile(session: &mut Session, keys: &str) -> Vec<String> {
    session.reset();
    let mut frame = session.clear();
    for key in keys.chars() {
        frame = session.push(key);
    }
    frame.candidates.into_iter().map(|c| c.text).collect()
}

fn main() {
    if std::env::args().any(|a| a == "--personal") {
        return personal::run(engine(true, false));
    }
    if std::env::args().any(|a| a == "--context") {
        return context::run(&mut engine(true, false));
    }
    if std::env::args().any(|a| a == "--learned") {
        return ranking::words(true);
    }
    if std::env::args().any(|a| a == "--words") {
        return ranking::words(false);
    }
    if std::env::args().any(|a| a == "--touch") {
        return touch::run(&engine(true, false));
    }
    if std::env::args().any(|a| a == "--manual") {
        return repairs::manual(&engine(true, false));
    }
    if std::env::args().any(|a| a == "--gate") {
        return repairs::evaluate(
            &engine(true, false),
            std::env::args().any(|a| a == "--margin"),
        );
    }
    if std::env::args().any(|a| a == "--follow") {
        return continuation::run(&mut engine(true, false));
    }
    let user = std::env::temp_dir().join(format!("qingjian-nine-lab-{}", std::process::id()));
    std::fs::create_dir(&user).unwrap();
    let mut session = android_session(&user);
    let current = engine(true, false);
    if std::env::args().any(|a| a == "--sequence") {
        ranking::sequence(&mut session);
    } else if std::env::args().any(|a| a == "--ranking") {
        ranking::run(&mut session);
    } else if std::env::args().any(|a| a == "--replace") {
        replace::run(&mut session, &current);
    } else if std::env::args().any(|a| a == "--alternatives") {
        alternatives::run(
            &mut session,
            &current,
            &engine(false, false),
            std::env::args().any(|a| a == "--placement"),
        );
    } else {
        baseline(&mut session, &current);
    }
    drop(session);
    std::fs::remove_dir_all(user).unwrap();
}

fn baseline(session: &mut Session, current: &Engine) {
    let mut wide = engine(true, true);
    let mut simple = engine(false, false);
    let mut cache = SpanCache::default();
    println!("goal\tinput\tfirst\trank\twide\tno_lm\tfull5\tfull_rank");
    for line in CASES.lines() {
        let (pinyin, goal) = line.split_once('\t').unwrap();
        let keys = codes(pinyin);
        let base = mobile(session, &keys);
        let broad = query(&mut wide, &keys);
        let plain = query(&mut simple, &keys);
        let paths: Vec<_> = full_paths(current, &keys, &mut cache)
            .into_iter()
            .map(|c| c.text)
            .collect();
        println!(
            "{goal}\t{keys}\t{}\t{}\t{}\t{}\t{}\t{}",
            base.first().map_or("", String::as_str),
            rank(&base, goal),
            broad.first().map_or("", String::as_str),
            plain.first().map_or("", String::as_str),
            paths.join("|"),
            rank(&paths, goal),
        );
    }
}
