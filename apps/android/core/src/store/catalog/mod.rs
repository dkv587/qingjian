//! 符号 / 表情面板的内容：手机的前四类按四列排，余下沿用 Core 目录。

mod section;

pub use section::CatalogSection;

use std::path::Path;

use qingjian_core::{PanelGroup, catalog_sections, common_items};
use qingjian_learning::PanelUsage;

/// 全部分类，按面板里的顺序。
pub fn catalog() -> Vec<CatalogSection> {
    let mut pages: Vec<_> = include_str!("symbols.tsv")
        .lines()
        .map(|line| {
            let (name, items) = line.split_once('\t').expect("invalid symbol row");
            CatalogSection {
                group: "符号",
                name,
                items: items.split_whitespace().collect(),
            }
        })
        .collect();
    for section in catalog_sections() {
        if section.group == PanelGroup::Symbols {
            let slot = match section.name.as_str() {
                "常用" => Some(0),
                "中文标点" => Some(1),
                "英文标点" => Some(2),
                _ => None,
            };
            if let Some(i) = slot {
                let items = &mut pages[i].items;
                for item in &section.items {
                    if !items.contains(&item.text.as_str()) {
                        items.push(&item.text);
                    }
                }
                continue;
            }
        }
        pages.push(CatalogSection {
            group: section.group.label(),
            name: &section.name,
            items: section
                .items
                .iter()
                .map(|item| item.text.as_str())
                .collect(),
        });
    }
    pages
}

pub(crate) fn catalog_json() -> String {
    serde_json::to_string(&catalog()).expect("面板目录总能序列化")
}

/// 「符号」或「表情」组的「常用」该显示的条目：用户用过的在前（见 [`common_items`]）；组名不认识返回空。
pub fn common(user_dir: &Path, group: &str) -> Vec<String> {
    let group = match group {
        "符号" => PanelGroup::Symbols,
        "表情" => PanelGroup::Emoji,
        _ => return Vec::new(),
    };
    let usage = PanelUsage::open(user_dir);
    let mut items = common_items(group, usage.uses());
    if group == PanelGroup::Symbols {
        // 保留 Core 按频率排好的使用记录。未使用的格子由手机默认顺序补齐。
        items.retain(|text| usage.uses().iter().any(|u| u.item == *text && u.count > 0));
    }
    items
}

/// 面板里点了一格：记一次，下次打开面板时排进「常用」。
pub fn record_use(user_dir: &Path, item: &str) {
    if let Err(error) = PanelUsage::open(user_dir).record(item) {
        tracing::warn!(%error, "面板使用记录写不进去");
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn catalog_has_symbols_then_emoji() {
        let sections = catalog();
        assert_eq!(
            sections[..4].iter().map(|s| s.name).collect::<Vec<_>>(),
            ["常用", "中文", "英文", "括号"]
        );
        assert_eq!(&sections[0].items[..4], &["，", "。", "？", "！"]);
        assert_eq!(sections[3].items.len() % 4, 0);
        assert!(sections.iter().any(|s| s.name == "数学"));
        for source in catalog_sections()
            .iter()
            .filter(|s| s.group == PanelGroup::Symbols)
        {
            for item in &source.items {
                assert!(
                    sections
                        .iter()
                        .any(|s| s.group == "符号" && s.items.contains(&item.text.as_str()))
                );
            }
        }
        assert!(
            sections
                .iter()
                .any(|s| s.group == "表情" && s.items.contains(&"😂"))
        );
        assert!(sections.iter().all(|s| !s.items.is_empty()));
    }
}
