//! 离线听写结束后统一整理文本。预览、云服务、普通打字和粘贴不经过这里。

mod numbers;
mod punctuation;

#[cfg(test)]
mod tests;

mod options;
pub use options::DictationOptions;
