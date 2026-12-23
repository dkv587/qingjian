//! 拼接备选：最优路径在某个词界之前换一条来路、之后照旧，得到只在一处不同的整句。
//!
//! 末尾那批节点回溯出的 n-best 多半只差最后一两个词（长句尾巴上的 啊 / 阿 / 吖），句子中间拿不准的地方没有备选，
//! 选词模型重排时也就无从改起。这里沿最优路径的每个词界，把落在那里的其他节点接上最优路径的后半段。

use super::{Context, Conversion, LanguageModel, Node, Personal, from_chain, predecessor_context};
use crate::sentence::transition_log_prob;

/// 每个词界最多接几个节点（按接上之后的得分取最好的）。
const PER_BOUNDARY: usize = 3;

/// 沿 `nodes[n][0]` 那条最优路径拼出的备选，至多 `k` 条，按得分降序，文本可能与 n-best 重复（调用方去重）。
///
/// 接口后面两个词的转移按新的上下文重算（个人三元看前两个词，再往后的不受影响），得分与真走这条路径一致。
pub(super) fn spliced(
    nodes: &[Vec<Node>],
    n: usize,
    k: usize,
    model: &dyn LanguageModel,
    personal: Personal<'_>,
) -> Vec<Conversion> {
    with_reserve(
        nodes,
        n,
        k,
        model,
        personal,
        f64::NEG_INFINITY,
        |_, _, _| 0.0,
    )
}

/// 对接近句尾、被分差或名额截掉的拼接，额外保留一条有局部搭配支持的路径。
pub(super) fn with_reserve(
    nodes: &[Vec<Node>],
    n: usize,
    k: usize,
    model: &dyn LanguageModel,
    personal: Personal<'_>,
    cutoff: f64,
    support: impl Fn(&str, &str, Option<&str>) -> f64,
) -> Vec<Conversion> {
    // 最优路径上各词的 (终点, 下标)，从后往前
    let mut chain = Vec::new();
    let (mut position, mut index) = (n, 0);
    while position > 0 {
        chain.push((position, index));
        let node = &nodes[position][index];
        (position, index) = (node.start, node.back);
    }
    let best = &nodes[n][0];
    let transition = |previous: &str, earlier: Option<&str>, node: &Node| {
        let context = Context {
            previous: Some(previous),
            earlier,
        };
        transition_log_prob(model, personal, context, &node.text, node.fallback)
    };
    let mut picks: Vec<(f64, f64, usize, usize, usize)> = Vec::new();
    let mut reserve = None;
    let mut threshold = cutoff;
    for (j, pair) in chain.windows(2).enumerate() {
        let [(end, next_index), (boundary, base_index)] = [pair[0], pair[1]];
        let next = &nodes[end][next_index];
        // 再后一个词（有的话），它的三元上下文里有接口前那个词
        let after = j.checked_sub(1).map(|i| &nodes[chain[i].0][chain[i].1]);
        let base = &nodes[boundary][base_index];
        // 换掉接口前的词之后，接口后两个词的动态转移
        let dynamic_steps = |index: usize| {
            let alt = &nodes[boundary][index];
            let earlier = predecessor_context(nodes, boundary, index).earlier;
            let mut dynamic = transition(&alt.text, earlier, next);
            if let Some(after) = after {
                dynamic += transition(&next.text, Some(&alt.text), after);
            }
            dynamic
        };
        let old = dynamic_steps(base_index);
        let mut here: Vec<_> = nodes[boundary]
            .iter()
            .enumerate()
            .filter(|(index, _)| *index != base_index)
            .map(|(index, alt)| {
                let dynamic = dynamic_steps(index);
                let score = best.score + alt.score - base.score + dynamic - old;
                let penalty = best.penalty + alt.penalty - base.penalty;
                (score, penalty, boundary, index, j)
            })
            .collect();
        here.sort_by(|a, b| b.0.total_cmp(&a.0));
        if j < 2 && cutoff.is_finite() {
            for (rank, &entry) in here.iter().enumerate() {
                let (score, _, pos, index, _) = entry;
                if score < cutoff - 5.0 {
                    break;
                }
                if rank < PER_BOUNDARY && score >= cutoff {
                    continue;
                }
                let alt = &nodes[pos][index];
                let bonus = support(&alt.text, &next.text, after.map(|x| x.text.as_str()));
                if bonus > 0.0 && score + bonus > threshold {
                    threshold = score + bonus;
                    reserve = Some(entry);
                }
            }
        }
        here.truncate(PER_BOUNDARY);
        picks.extend(here.into_iter().filter(|p| p.0 >= cutoff));
    }
    picks.sort_by(|a, b| b.0.total_cmp(&a.0));
    picks.truncate(k);
    picks.extend(reserve);
    picks
        .into_iter()
        .map(|(score, penalty, mut pos, mut idx, suffix_end)| {
            // 前半段沿 (pos, idx) 回溯，后半段取 chain[0..=suffix_end]（逆序回正）
            let mut combined: Vec<&Node> = Vec::new();
            while pos > 0 {
                let node = &nodes[pos][idx];
                combined.push(node);
                (pos, idx) = (node.start, node.back);
            }
            combined.reverse();
            for &(p, i) in chain[..=suffix_end].iter().rev() {
                combined.push(&nodes[p][i]);
            }
            from_chain(combined, score, penalty, model)
        })
        .collect()
}

/// 末词去重时仅保留得分最高的来路。非首选末词也可能和另一条来路更搭，
/// 在已有节点间重接最后一步，最多补两条。局部线索只决定是否保留，不写回路径分。
pub(super) fn rejoin(
    nodes: &[Vec<Node>],
    endings: &[Node],
    ordinary: usize,
    model: &dyn LanguageModel,
    personal: Personal<'_>,
    rule: impl Fn(&str) -> Option<fn(&str) -> f64>,
    paths: &mut Vec<Conversion>,
) {
    let lead = endings[0].score;
    let mut tail = String::new();
    let mut picks = Vec::new();
    for (rank, last) in endings.iter().enumerate() {
        if last.score < lead - 10.0 {
            break;
        }
        if last.start == 0 || last.placeholder {
            continue;
        }
        let Some(support) = rule(&last.text) else {
            continue;
        };
        let row = &nodes[last.start];
        let step = |i| {
            let context = predecessor_context(nodes, last.start, i);
            row[i].score + transition_log_prob(model, personal, context, &last.text, last.fallback)
        };
        let mut old = None;
        for (i, prev) in row.iter().take(16).enumerate() {
            // 普通末词的最佳来路已经回溯过。
            if prev.placeholder || (rank < ordinary && i == last.back) {
                continue;
            }
            // 只查相邻三词。没有搭配时不用重算转移，也不用构造整条路径。
            tail.clear();
            if prev.start > 0 {
                tail.push_str(&nodes[prev.start][prev.back].text);
            }
            tail.push_str(&prev.text);
            tail.push_str(&last.text);
            let bonus = support(&tail);
            if bonus <= 0.0 {
                continue;
            }
            let score = if i == last.back {
                last.score
            } else {
                last.score + step(i) - *old.get_or_insert_with(|| step(last.back))
            };
            if score >= lead - 10.0 && score + bonus >= lead - 4.0 {
                picks.push((score + bonus, score, last, i));
            }
        }
    }
    picks.sort_by(|a, b| b.0.total_cmp(&a.0));
    let limit = paths.len() + 2;
    // 不同分词可能给出相同文本，限制去重前的回溯量。
    for (_, score, last, i) in picks.into_iter().take(6) {
        let penalty =
            last.penalty + nodes[last.start][i].penalty - nodes[last.start][last.back].penalty;
        let mut chain = vec![last];
        let (mut pos, mut index) = (last.start, i);
        while pos > 0 {
            let node = &nodes[pos][index];
            chain.push(node);
            (pos, index) = (node.start, node.back);
        }
        chain.reverse();
        let path = from_chain(chain, score, penalty, model);
        if !paths
            .iter()
            .any(|p| p.text == path.text && p.syllables == path.syllables)
        {
            paths.push(path);
            if paths.len() == limit {
                break;
            }
        }
    }
}
