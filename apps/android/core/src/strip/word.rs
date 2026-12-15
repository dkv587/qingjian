//! 留给 Android 用系统字体绘制的候选正文。把渲染器的颜色和差异范围换成 Canvas 的单位。

use qingjian_render::{Row, StripWord};
use serde::Serialize;

use crate::appearance::argb;

#[derive(Debug, Serialize)]
pub struct Word {
    pub index: usize,

    /// 字框中心相对位图左上角的位置和排版宽度（像素）。
    pub x: f32,

    pub y: f32,

    pub width: f32,

    pub size: f32,

    pub color: u32,

    pub diff_color: u32,

    /// 与首选不同的片段，按 UTF-16 码元计，左闭右开。
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub diff: Vec<[usize; 2]>,
}

impl Word {
    pub fn new(word: StripWord, row: &Row, offset: (u32, u32)) -> Self {
        let diff = row
            .diff
            .iter()
            .map(|range| {
                let start = row.text[..range.start].encode_utf16().count();
                let end = start + row.text[range.clone()].encode_utf16().count();
                [start, end]
            })
            .collect();
        Self {
            index: word.index,
            x: word.center.0 + offset.0 as f32,
            y: word.center.1 + offset.1 as f32,
            width: word.width,
            size: word.size,
            color: argb(word.color),
            diff_color: argb(word.diff.unwrap_or(word.color)),
            diff,
        }
    }
}
