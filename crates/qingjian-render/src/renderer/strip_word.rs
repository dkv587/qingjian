//! 由宿主字体绘制的候选正文。排版和着色仍按主题计算，图标和译文留在位图中。

use bamboo_slip::Color;

/// 坐标相对候选条内容区，单位为像素。
pub struct StripWord {
    /// 在这一页的候选下标。
    pub index: usize,

    /// 正文盒子的中心（不含云端图标）。
    pub center: (f32, f32),

    /// 正文排版宽度。
    pub width: f32,

    /// 主题字号乘上缩放倍数。
    pub size: f32,

    pub color: Color,

    /// 与首选不同的片段用色。
    pub diff: Option<Color>,
}
