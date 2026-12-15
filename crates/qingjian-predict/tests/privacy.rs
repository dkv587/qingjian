//! 在独立进程中验证实际聊天客户端被拦截，测试只监听本机，不向外发请求。

use std::net::TcpListener;

use qingjian_predict::{ConnectionTest, PredictConfig, PredictError, set_cloud_blocked};

#[test]
fn blocked_connection_test_never_connects() {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    listener.set_nonblocking(true).unwrap();
    let config = PredictConfig {
        enabled: true,
        api_key: Some("mock".into()),
        base_url: format!("http://{}", listener.local_addr().unwrap()),
        timeout_ms: 500,
        ..PredictConfig::default()
    };
    set_cloud_blocked(true);
    let result = ConnectionTest::start(&config).unwrap().wait();
    set_cloud_blocked(false);
    assert!(matches!(result, Err(PredictError::Blocked)));
    assert_eq!(
        listener.accept().unwrap_err().kind(),
        std::io::ErrorKind::WouldBlock
    );
}
