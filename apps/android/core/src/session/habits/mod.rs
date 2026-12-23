//! 设置页与输入法共用同一个学习器。没有键盘实例时才读写独立文件。
#[cfg(test)]
mod mixed;
#[cfg(test)]
mod personal;
#[cfg(test)]
mod tests;

use std::any::Any;
use std::path::Path;

use qingjian_core::{Learner, candidate::Preferences};
use qingjian_learning::{FrequencyLearner, Habit, HabitUndo};
use serde_json::{Value, json};

use super::{Session, priority};

impl Session {
    pub(crate) fn manage_habits(&mut self, command: Value) -> Option<Value> {
        if command["op"] == "dictation" {
            if !self.engine.can_learn() {
                return None;
            }
            let learner = (self.engine.learner() as &dyn Any).downcast_ref::<FrequencyLearner>()?;
            return Some(json!({"words": learner.dictation_words(|w|
                !self.priorities.blocked(w) && !self.engine.is_contact(w))}));
        }
        let result = {
            let learner =
                (self.engine.learner_mut() as &mut dyn Any).downcast_mut::<FrequencyLearner>()?;
            manage(&self.user_dir, learner, &mut self.priorities, &command)
        };
        if result.is_some() && command["op"] != "list" {
            self.cancel_repair();
            self.engine
                .habits_changed(command["item"]["word"].as_str().unwrap_or_default());
        }
        result
    }

    pub(crate) fn stored_habits(dir: &Path, command: Value) -> Option<Value> {
        let mut learner = FrequencyLearner::from_path(dir.join("user.tsv")).ok()?;
        manage(dir, &mut learner, &mut Self::load_priorities(dir), &command)
    }
}

fn manage(
    dir: &Path,
    learner: &mut FrequencyLearner,
    prefs: &mut Preferences,
    cmd: &Value,
) -> Option<Value> {
    let item = &cmd["item"];
    let inverse = match cmd["op"].as_str()? {
        "dictation" => {
            return Some(json!({"words": learner.dictation_words(|w| !prefs.blocked(w))}));
        }
        "list" => {
            let mut rows = serde_json::to_value(learner.habits()).ok()?;
            for (scope, word, value) in prefs.entries() {
                let kind = match value {
                    1 => "pin",
                    -1 => "lower",
                    -2 => "blocked",
                    _ => continue,
                };
                rows.as_array_mut()?.push(json!([{
                    "word": word, "kind": kind, "scope": scope, "value": value,
                    "code": scope.split_once(':').map_or("", |(_, code)| code)
                }, 0]));
            }
            return Some(rows);
        }
        "change" => {
            let from: i8 = cmd["from"].as_i64()?.try_into().ok()?;
            let to: i8 = cmd["to"].as_i64()?.try_into().ok()?;
            let mut next = prefs.clone();
            if !next.change(item["scope"].as_str()?, item["word"].as_str()?, from, to)
                || !priority::save(dir, &next)
            {
                return None;
            }
            *prefs = next;
            return Some(json!({"op":"change","item":item,"from":to,"to":from}));
        }
        "delete" => {
            let habit: Habit = serde_json::from_value(item.clone()).ok()?;
            let record = learner.remove_habit(habit)?;
            json!({"op":"undo", "item":item, "record":record})
        }
        "undo" => {
            let record: HabitUndo = serde_json::from_value(cmd["record"].clone()).ok()?;
            learner.restore_habit(record);
            json!({})
        }
        _ => return None,
    };
    learner.flush();
    if learner.has_unsaved() {
        if let Ok(record) = serde_json::from_value(inverse["record"].clone()) {
            learner.restore_habit(record);
            learner.flush();
        }
        return None;
    }
    Some(inverse)
}
