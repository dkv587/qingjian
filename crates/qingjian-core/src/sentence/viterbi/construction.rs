//! 九键的跨词搭配。只沿实际存在的词边向前走，核对完整的局部结构后才重接来路。
use super::{Node, from_chain, predecessor_context};
use crate::sentence::{Context, Conversion, LanguageModel, Personal, transition_log_prob};

pub(crate) struct Construction {
    pub path: Conversion,

    /// 多个同码动作都通顺时仅提供备选。
    pub ambiguous: bool,
}

pub(super) fn person(word: &str) -> bool {
    matches!(word, "我" | "你" | "他" | "她")
}

fn laundry(word: &str) -> bool {
    matches!(
        word,
        "衣服" | "衣物" | "被子" | "裤子" | "床单" | "毛巾" | "袜子"
    )
}

pub(super) fn anchor(word: &str) -> bool {
    word.len() >= 9 && word.strip_suffix(['晾', '晒', '挂']).is_some_and(laundry)
}

fn direction(w: &str) -> bool {
    matches!(w, "出来" | "进去" | "出去" | "进来" | "上车" | "下车")
}

fn entrance(w: &str) -> bool {
    matches!(w, "口" | "门" | "出口" | "入口" | "路口" | "站台")
}

fn question(w: &str) -> bool {
    w.ends_with("哪个") || w.ends_with("哪一个")
}

fn location(w: &str) -> bool {
    matches!(w, "外面" | "里面" | "阳台" | "楼上" | "楼下" | "院子")
}

fn time(w: &str) -> bool {
    matches!(
        w,
        "现在"
            | "晚点"
            | "待会儿"
            | "等会儿"
            | "一会儿"
            | "等会"
            | "待会"
            | "明天"
            | "回头"
            | "马上"
    )
}

fn completed(w: &str) -> bool {
    matches!(w, "了" | "了吗" | "好了" | "好了吗")
}

fn size(w: &str) -> bool {
    matches!(
        w,
        "太大" | "太小" | "太短" | "太长" | "太紧" | "太宽" | "太松" | "太厚" | "太薄"
    )
}

fn clothes(w: &str) -> bool {
    matches!(
        w,
        "这件" | "那件" | "这条" | "那条" | "这双" | "那双" | "衣服" | "裤子" | "鞋子"
    )
}

fn account(w: &str) -> bool {
    matches!(w, "密码" | "账号" | "昵称" | "头像" | "地址" | "名字")
}

fn temperature(w: &str) -> bool {
    matches!(w, "冰" | "热" | "冷" | "凉" | "温")
}

fn dimension(w: &str) -> bool {
    matches!(w, "大" | "小" | "长" | "短" | "厚" | "薄")
}

fn request(w: &str) -> bool {
    w.ends_with(['要', '买', '选', '喝', '吃'])
}

fn reset(w: &str) -> bool {
    matches!(w, "设" | "改" | "换" | "设置" | "修改")
}

fn wear(w: &str) -> bool {
    matches!(w, "穿着" | "穿" | "戴着")
}

fn particle(w: &str) -> bool {
    w == "的"
}

// 按句末到句首列出词的角色。首个命中的词之前保留原前驱，允许任意上文。
type Role = fn(&str) -> bool;
const RULES: &[&[Role]] = &[
    &[direction, entrance, question, |w| {
        w.ends_with(['从', '在', '到', '走'])
    }],
    &[
        particle,
        temperature,
        |w| w == "还是",
        particle,
        temperature,
        request,
    ],
    &[
        particle,
        dimension,
        |w| w == "还是",
        particle,
        dimension,
        request,
    ],
    &[completed, reset, |w| w == "重新", person, account],
    &[
        |w| w == "吗",
        completed,
        reset,
        |w| w == "重新",
        person,
        account,
    ],
    &[size, wear, person, clothes],
    &[dimension, |w| w == "太", wear, person, clothes],
    &[
        size,
        wear,
        person,
        |w| matches!(w, "件" | "条" | "双"),
        |w| matches!(w, "这" | "那"),
    ],
    &[location, anchor],
    &[
        location,
        |w| matches!(w, "晾" | "挂" | "晒" | "晾在" | "晒在" | "挂在"),
        laundry,
    ],
];

const AMBIGUOUS: &[&[Role]] = &[
    &[
        person,
        |w| matches!(w, "发" | "给" | "找" | "问" | "联系" | "告诉" | "通知"),
        time,
    ],
    &[
        completed,
        |w| matches!(w, "发车" | "开车" | "到站" | "起飞" | "登机"),
        |w| w.ends_with("就要") || matches!(w, "马上" | "快要" | "准备" | "即将"),
    ],
];

/// 每条词边原分里含有词频、个人权重等。只把原来那一步转移替换为新上下文下的转移。
fn assemble(
    nodes: &[Vec<Node>],
    tail: &[&Node],
    model: &dyn LanguageModel,
    personal: Personal<'_>,
) -> Conversion {
    let first = tail[tail.len() - 1];
    let mut chain = vec![first];
    let mut node = first;
    while node.start > 0 {
        node = &nodes[node.start][node.back];
        chain.push(node);
    }
    chain.reverse();
    let mut score = first.score;
    let mut penalty = first.penalty;
    for &next in tail.iter().rev().skip(1) {
        let old = &nodes[next.start][next.back];
        let step = |ctx| transition_log_prob(model, personal, ctx, &next.text, next.fallback);
        let mut left = chain.iter().rev().map(|n| n.text.as_str());
        let current = Context {
            previous: left.next(),
            earlier: left.next(),
        };
        score += next.score - old.score + step(current)
            - step(predecessor_context(nodes, next.start, next.back));
        penalty += next.penalty - old.penalty;
        chain.push(next);
    }
    from_chain(chain, score, penalty, model)
}

pub(super) fn find(
    nodes: &[Vec<Node>],
    extra: &[(usize, Node)],
    end: usize,
    model: &dyn LanguageModel,
    personal: Personal<'_>,
) -> Option<Construction> {
    let mut best: Option<Construction> = None;
    let mut tail = Vec::new();
    // 所有规则共用上限，避免同音分支叠加时遍历整张词图。
    let mut budget = 32;
    for (rule, ambiguous) in RULES
        .iter()
        .map(|r| (r, false))
        .chain(AMBIGUOUS.iter().map(|r| (r, true)))
    {
        visit(
            nodes,
            extra,
            end,
            rule,
            &mut tail,
            &mut budget,
            &mut |matched| {
                // 两个选项必须不同。
                if let [end, right, link, _, left, _] = matched
                    && end.text == "的"
                    && link.text == "还是"
                    && left.text == right.text
                {
                    return;
                }
                let path = assemble(nodes, matched, model, personal);
                if !path.has_placeholder()
                    && !path.altered()
                    && best.as_ref().is_none_or(|old| old.path.score < path.score)
                {
                    best = Some(Construction { path, ambiguous });
                }
            },
        );
    }
    best
}

fn visit<'a>(
    nodes: &'a [Vec<Node>],
    extra: &'a [(usize, Node)],
    end: usize,
    rule: &[Role],
    tail: &mut Vec<&'a Node>,
    budget: &mut usize,
    found: &mut impl FnMut(&[&Node]),
) {
    if end == 0 || *budget == 0 {
        return;
    }
    let saved = extra
        .iter()
        .filter_map(|(at, node)| (*at == end).then_some(node));
    for node in nodes[end].iter().chain(saved) {
        if !node.placeholder && rule[0](&node.text) {
            *budget -= 1;
            tail.push(node);
            if rule.len() == 1 {
                found(tail);
            } else {
                visit(nodes, extra, node.start, &rule[1..], tail, budget, found);
            }
            tail.pop();
            if *budget == 0 {
                return;
            }
        }
    }
}
