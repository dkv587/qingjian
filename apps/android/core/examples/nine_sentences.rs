//! 在仓库根比较同一主词库下的九键首选，全部是合成例句，不读用户历史。
use qingjian_android::Session;
use qingjian_core::{Engine, nine_key::Keypad};
use qingjian_dictionary::Dictionary;
use qingjian_lm::LanguageModelFiles;
use std::path::Path;

const INPUTS: &[(&str, &str)] = &[
    ("womenyiqiquchifan", "我们一起去吃饭"),
    ("nizaiganma", "你在干嘛"),
    ("woxianzaizaijiashangban", "我现在在家上班"),
    ("womingtianzaishuo", "我明天再说"),
    ("jintianwanshangjian", "今天晚上见"),
    ("mingtianjidiankaihui", "明天几点开会"),
    ("nishenmeshihoudao", "你什么时候到"),
    ("wozaiditiezhandengni", "我在地铁站等你"),
    ("huitoulianxi", "回头联系"),
    ("womashangjiudao", "我马上就到"),
    ("daojialegaosuwo", "到家了告诉我"),
    ("qingbangwokanyixia", "请帮我看一下"),
    ("zhegewentijiejuelema", "这个问题解决了吗"),
    ("xiabanzhihouyiqizou", "下班之后一起走"),
    ("dengyixiawogeinidadianhua", "等一下我给你打电话"),
    ("gangcaimeikandao", "刚才没看到"),
    ("jintiantianqizhenhao", "今天天气真好"),
    ("womenmingtianzailiao", "我们明天再聊"),
    ("nixianzaiyoukongma", "你现在有空吗"),
    ("hengaoxingrenshini", "很高兴认识你"),
];

fn main() {
    let data = Path::new("data/generated");
    for mode in 0..3 {
        let mut engine = Engine::new(Dictionary::from_path(data.join("dict.qj")).unwrap());
        if mode > 0 {
            let model = LanguageModelFiles::find_lite(data).unwrap().load().unwrap();
            if mode == 2 {
                engine.set_phrase_model(Some(model.clone()));
            }
            engine = engine.with_language_model(Box::new(model));
        }
        let mut s = Session::new(
            engine,
            data.join("wubi86.qj"),
            data.into(),
            data.join("unused"),
        );
        s.set_nine_key(Some(Keypad::Nine));
        let mut hits = 0;
        for &(keys, goal) in INPUTS {
            s.reset();
            let mut f = s.clear();
            for key in keys.chars().filter(|c| c.is_ascii_lowercase()) {
                f = s.push(Keypad::Nine.code_of(key).unwrap());
            }
            let top = f.candidates.first().map_or("", |w| w.text.as_str());
            hits += usize::from(top == goal);
            println!("{mode}\t{goal}\t{top}");
        }
        println!("mode={mode} hits={hits}/{}", INPUTS.len());
    }
}
