//! 进程级云请求开关。每个客户端保留创建时的订阅，切换后旧任务不能随新会话恢复。

use std::future::Future;
use std::sync::LazyLock;

use tokio::sync::watch;

use crate::PredictError;

static BLOCKED: LazyLock<watch::Sender<bool>> = LazyLock::new(|| watch::channel(false).0);

/// 壳在切换隐私模式时调用。重复设置相同值不影响正在使用的客户端。
pub fn set_cloud_blocked(blocked: bool) {
    BLOCKED.send_if_modified(|current| {
        let changed = *current != blocked;
        *current = blocked;
        changed
    });
}

pub(crate) fn subscribe() -> watch::Receiver<bool> {
    BLOCKED.subscribe()
}

pub(crate) async fn guarded<T>(
    mut state: watch::Receiver<bool>,
    request: impl Future<Output = Result<T, PredictError>>,
) -> Result<T, PredictError> {
    if *state.borrow() {
        return Err(PredictError::Blocked);
    }
    tokio::select! {
        biased;
        _ = state.changed() => Err(PredictError::Blocked),
        result = request => result,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn blocked_and_stale_requests_never_start() {
        let (tx, old) = watch::channel(false);
        let forbidden = || async { panic!("request started") };
        tx.send(true).unwrap();
        assert!(matches!(
            guarded::<()>(tx.subscribe(), forbidden()).await,
            Err(PredictError::Blocked)
        ));
        tx.send(false).unwrap();
        assert!(matches!(
            guarded::<()>(old.clone(), forbidden()).await,
            Err(PredictError::Blocked)
        ));
        assert_eq!(guarded(tx.subscribe(), async { Ok(7) }).await.unwrap(), 7);
    }

    #[tokio::test]
    async fn switching_cancels_an_active_request() {
        let (tx, state) = watch::channel(false);
        let request = async {
            tx.send(true).unwrap();
            std::future::pending().await
        };
        assert!(matches!(
            guarded::<()>(state, request).await,
            Err(PredictError::Blocked)
        ));
    }
}
