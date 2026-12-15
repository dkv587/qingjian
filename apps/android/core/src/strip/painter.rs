//! 候选条的画笔：记住最新一帧要显示的内容，壳要画时按宽度倍数与深浅色出一张位图。

use std::cell::OnceCell;

use qingjian_render::{
    Color, FontLibrary, Frame as RenderFrame, KeyboardColors, Layout, Mode, Rendered, Renderer,
    Theme, ThemeError,
};
use serde_json::json;

use super::{StripHit, StripMeta, has_emoji, preedit, rows};
use crate::appearance;
use crate::error::AndroidError;
use crate::frame::Frame;

/// 中日同形字按简体选字形；学习语言是日语时译文里的汉字也用简体字形，与桌面端一致。
const LOCALE: &str = "zh-CN";

pub struct StripPainter {
    renderer: Renderer,

    light: Theme,

    dark: Theme,

    /// 关译词后的浅、深色候选条。按需派生一次，打字时复用。
    board_themes: [OnceCell<Option<Theme>>; 2],

    /// 字号档：候选字与译文一起的倍数，1 是主题自己的字号。
    text_scale: f32,

    /// 最新一帧要画的内容。
    content: RenderFrame,

    /// `content` 里有 emoji 的候选下标。
    emoji: Vec<usize>,

    /// 上次画的位图，等壳来拷。
    last: Option<Rendered>,
}

impl StripPainter {
    /// 加载字体（只按清单读几个系统字体文件，不扫目录）；在装配 Engine 的后台线程里建。
    pub fn new() -> Result<Self, AndroidError> {
        let renderer = Renderer::new(FontLibrary::system(LOCALE)?);
        // 高亮移动的过渡要壳按帧回调，候选条先不播
        Ok(Self {
            renderer,
            light: Theme::light().with_animations(false),
            dark: Theme::dark().with_animations(false),
            board_themes: Default::default(),
            text_scale: 1.0,
            content: RenderFrame::default(),
            emoji: Vec::new(),
            last: None,
        })
    }

    /// 换主题（内置主题 id，没有的退回缺省）与字号档；下一帧起生效。
    pub fn set_appearance(&mut self, theme: &str, text_scale: f32) {
        let sized = |dark: bool| {
            let theme = appearance::theme(theme, dark);
            theme
                .with_text_sizes(appearance::text_sizes(&theme, text_scale))
                .with_animations(false)
        };
        self.light = sized(false);
        self.dark = sized(true);
        self.board_themes = Default::default();
        self.text_scale = text_scale;
    }

    /// 记下一帧要显示的拼音、提示与候选。
    pub fn show(&mut self, frame: &Frame) {
        self.emoji = frame
            .candidates
            .iter()
            .enumerate()
            .filter(|(_, candidate)| has_emoji(&candidate.text))
            .map(|(i, _)| i)
            .collect();
        self.content = RenderFrame {
            preedit: (!frame.preedit.is_empty()).then(|| preedit(frame)),
            rows: rows(&frame.candidates, self.text_scale, |text, size| {
                self.renderer.measure_points(text, size)
            }),
            highlighted: None,
            footer: None,
            previous_page: false,
            next_page: false,
            sentence: None,
            status: (!frame.notice.is_empty()).then(|| frame.notice.clone()),
            mode: Mode::default(),
            columns: 0,
            column_ems: Vec::new(),
            reversed: false,
            keep_annotation_line: false,
        };
    }

    /// 拼音和提示在主题里共用一行、同一字号。联想时留空提示行，沿用实际行高，不生成光标和拼音触点。
    pub(crate) fn reserve_preedit_line(&mut self) {
        self.content.status.get_or_insert_default();
    }

    /// 画最新一帧。`scale` 是 dp → 像素的倍数（`displayMetrics.density`）。
    pub fn paint(
        &mut self,
        highlighted: Option<usize>,
        scale: f32,
        dark: bool,
        hide_glosses: bool,
    ) -> Result<StripMeta, AndroidError> {
        self.content.highlighted = highlighted.filter(|&i| i < self.content.rows.len());
        let theme = if dark { &self.dark } else { &self.light };
        // 上屏后的联想也沿用底板色。英文补全等仍可能带中文释义，保留原来的译文行。
        let plain = hide_glosses
            && self
                .content
                .rows
                .iter()
                .all(|row| row.annotation.is_empty());
        let board = if plain {
            self.board_themes[usize::from(dark)]
                .get_or_init(|| {
                    board_theme(theme, dark, self.text_scale)
                        .inspect_err(|error| tracing::warn!(%error, "候选条退回原主题"))
                        .ok()
                })
                .as_ref()
        } else {
            None
        };
        let theme = board.unwrap_or(theme);
        let rendered = self
            .renderer
            .render(&self.content, Layout::Strip, theme, scale)?;
        let offset = (rendered.content_x, rendered.content_y);
        let background = theme.variable("surface").map_or(0, appearance::argb);
        let meta = StripMeta {
            width: rendered.pixmap.width(),
            height: rendered.pixmap.height(),
            candidates_top: rendered.candidates_top(),
            background,
            on_board: board.is_some(),
            hits: rendered
                .hits
                .iter()
                .filter_map(|region| StripHit::new(region, offset))
                .collect(),
            preedit_edges: rendered.preedit.as_ref().map_or_else(Vec::new, |hit| {
                hit.edges.iter().map(|x| x + offset.0 as f32).collect()
            }),
            preedit_top: rendered
                .preedit
                .as_ref()
                .map_or(0.0, |hit| hit.y + offset.1 as f32),
            preedit_bottom: rendered
                .preedit
                .as_ref()
                .map_or(0.0, |hit| hit.y + hit.height + offset.1 as f32),
            emoji: self.emoji.clone(),
        };
        self.last = Some(rendered);
        Ok(meta)
    }

    /// 把上次画的像素拷进 `out`；没画过或 `out` 不够大返回 `false`。
    pub fn copy_pixels(&self, out: &mut [u8]) -> bool {
        let Some(rendered) = &self.last else {
            return false;
        };
        let data = rendered.pixmap.data();
        match out.get_mut(..data.len()) {
            Some(target) => {
                target.copy_from_slice(data);
                true
            }
            None => false,
        }
    }
}

/// 复用主题的拼音、光标、候选格与点击区域。标准字号下拼音行 24dp，候选格 32dp。
fn board_theme(base: &Theme, dark: bool, scale: f32) -> Result<Theme, ThemeError> {
    let colors = KeyboardColors::of(base);
    let hex = |c: Color| format!("#{:02x}{:02x}{:02x}{:02x}", c.r, c.g, c.b, c.a);
    let lead = if colors.dark {
        colors.brand.lerp(colors.on_brand, 0.48)
    } else {
        colors.brand
    };
    let mut spec = json!({
        "extends": base.id(),
        "variables": {
            "surface": hex(colors.board), "accent": hex(colors.key), "gloss": hex(colors.text),
            "hl_text": hex(lead), "hl_cloud": hex(lead), "hl_diff": base.variable("diff").map(hex)
        },
        "components": {
            "strip_top": { "padding": [4, 8, 5, 8] },
            "strip_cell": { "padding": [4.5, 11, 4.5, 11] }
        },
        "windows": { "strip": {
            "padding": 0,
            "children": [
                { "type": "use", "component": "strip_top" },
                { "type": "frame", "when": "candidates", "padding": [0, 6, 0, 6],
                  "children": [{ "type": "repeat", "bind": "candidates", "component": "strip_cell" }] }
            ]
        } }
    });
    // 手机专用样式没有注册到桌面的内置主题表，按相同的父主题合成候选条。
    if let Some(mut mobile) = appearance::mobile_spec(base.id()) {
        let vars = spec["variables"].take();
        mobile["variables"]
            .as_object_mut()
            .unwrap()
            .extend(vars.as_object().unwrap().clone());
        mobile["components"] = spec["components"].take();
        mobile["windows"] = spec["windows"].take();
        spec = mobile;
    }
    let theme = Theme::from_json(&spec.to_string(), dark)?;
    Ok(theme
        .with_text_sizes(appearance::text_sizes(base, scale))
        .with_animations(false))
}
