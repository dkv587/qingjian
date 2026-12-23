//! 用正式版的静态模型检查离线听写样例。只用预置例句，不接触录音或输入记录。
use std::path::Path;
use std::time::Instant;

use qingjian_core::voice::{correct_dictation, correct_personal_dictation};
use qingjian_lm::LanguageModelFiles;

fn main() {
    let files = LanguageModelFiles::find_lite(
        &Path::new(env!("CARGO_MANIFEST_DIR")).join("../../../data/generated"),
    )
    .expect("missing bundled model");
    let examples = [
        ("明天在说吧", "明天再说吧"),
        ("我以经到了", "我已经到了"),
        ("帮我查一下快地", "帮我查一下快递"),
        ("今天下午有个会意", "今天下午有个会议"),
        ("清简输入法", "青简输入法"),
        ("我再家里等你", "我在家里等你"),
        ("帮我订张鸡票", "帮我订张机票"),
        ("我想喝杯咖非", "我想喝杯咖啡"),
        ("我在想想", "我再想想"),
        (
            "2026年12月16日，下午3点20分有个会意",
            "2026年12月16日，下午3点20分有个会议",
        ),
        ("我在说话", "我在说话"),
        ("他会意地笑了", "他会意地笑了"),
        ("明天在去公司的路上", "明天在去公司的路上"),
        ("通知到了", "通知到了"),
        ("可以经济发展为主", "可以经济发展为主"),
        ("车的油箱空了", "车的油箱空了"),
        (
            "手机号13800138000，验证码0567，金额128.5元",
            "手机号13800138000，验证码0567，金额128.5元",
        ),
    ];
    let model = files.load().unwrap();
    for (input, expected) in [
        ("请打开清简云。", "请打开青简云。"),
        ("请联系张凝。", "请联系张宁。"),
        ("张凝在工作。", "张凝在工作。"),
        ("请打开青简云。", "请打开青简云。"),
    ] {
        assert_eq!(
            correct_personal_dictation(input, 2, "", "张宁\n青简云", model.as_ref()),
            expected,
        );
    }
    for (input, expected) in [
        ("计算鸡", "计算机"),
        ("我要买个充电气", "我要买个充电器"),
        ("微信支父", "微信支付"),
        ("联系方试", "联系方式"),
        ("电子邮见", "电子邮件"),
        ("乘座高铁", "乘坐高铁"),
        ("我在这里等你", "我在这里等你"),
        ("他叫张伟", "他叫张伟"),
        ("今天去火车站", "今天去火车站"),
        ("我在用手机", "我在用手机"),
        ("我们坐地铁去上班", "我们坐地铁去上班"),
        ("我想打羽毛球", "我想打羽毛球"),
    ] {
        assert_eq!(
            correct_dictation(input, 3, "", model.as_ref()),
            expected,
            "{input}"
        );
    }
    assert_eq!(
        correct_dictation("电子邮见", 3, "电子邮见", model.as_ref()),
        "电子邮见"
    );
    let mut times = Vec::new();
    for _ in 0..20 {
        for (text, expected) in examples {
            let start = Instant::now();
            let model = files.load().unwrap();
            let result = correct_dictation(text, 2, "", model.as_ref());
            times.push(start.elapsed());
            assert_eq!(result, expected, "{text}");
        }
    }
    times.sort();
    println!(
        "{} cases, {} runs, median {:?}, p95 {:?}",
        examples.len(),
        times.len(),
        times[times.len() / 2],
        times[times.len() * 95 / 100]
    );
}
