# 青简输入法 Android 独立版私人更新站

0.4.8 起，`io.github.dkv587.qingjian` 的 arm64 正式版只连接 `https://qingjian.dkv587.de`。0.4.7 使用原 GitHub 地址，需手动覆盖一次。见[手机使用说明](../user/platforms/android-settings.md#在线更新)和[打包命令](../../apps/android/README.md#dkv587-独立签名版)。

## 服务与凭据

- DNS 使用 Cloudflare 代理。Caddy 独立站点终止 HTTPS，再转发到 `127.0.0.1:18447`。仅允许更新域名，HTTP 重定向到 HTTPS。站点示例在 `apps/android/update-server/Caddyfile`，修改前备份已有配置，校验通过再热加载。单独验证同机原站点。
- 在仓库根运行 `apps/android/update-server/bundle.sh`。脚本先跑 Go 测试，再为 Linux amd64 构建服务。两个随机凭据在首次打包时创建，只在发布机的 `~/.android/qingjian-dkv587/` 中保留原文。服务包只含摘要、清单公钥、程序及 systemd 单元。传输前后核对脚本打印的 SHA-256。
- 将服务包解到 `/opt/qingjian-update`，目录和 server 为 0755，update-public.pem 为 0644，auth.env 为 0600，归 root。将 qingjian-update.service 安装到 `/etc/systemd/system/`，执行 `systemctl daemon-reload` 和 `systemctl enable --now qingjian-update`。程序由 systemd 动态用户运行，状态放在 `/var/lib/qingjian-update`。不需要 Docker。
- 读取账号为 `qj`，使用 update-access.txt。持有访问码即可下载，不绑定设备。上传账号为 `publish`，只供发布脚本读取 update-publish.txt。两者均通过 HTTPS Basic 认证。禁止记录认证头，不要将凭据写入 URL、脚本或 APK，不配置强制缓存。代理能接触请求，服务端回复 `Cache-Control: private, no-store`。
- 凭据泄露时在发布机移走对应文件，重新运行 bundle.sh，仅安全替换服务端 auth.env 并重启更新服务，确认旧凭据返回 401 或 403。更换下载码后，在手机「关于」里重新输入。轮换访问码无需更换 APK 签名和清单密钥。

## 发布与恢复

每次发布只改本机版本、说明和代码。脚本核验 Ed25519 签名与本地文件，向 `/publish` 查询断点，随后按偏移上传。服务器在动用暂存空间前验证上传凭据、清单签名和版本。每块最多 2 MiB，整包验 SHA-256 成功后将 pending 原子替换为 current。失败时仍提供原版。重复上传同一份签名清单只复验，拒绝同号替换和降级。修复线上问题时发布更高版本。

清单、签名和对应版本的 APK 使用同一份完整文件。根路径供有访问码的浏览器下载最新版。客户端只请求固定清单、签名和指定版本的文件，下载后校验包名、版本和签名证书。下载中途换版，旧文件已下架时重新检查更新即可。

## 验收

1. 匿名请求根路径、清单、签名和 APK 均返回 401，读取凭据访问发布接口返回 403。未发布时有权读取的用户得到 404。
2. 在发布机执行 `apps/android/scripts/publish.sh --verify-online`，核对线上清单、签名、分段下载和整包哈希。上传中断时用原文件续传。
3. 同签名旧版直接覆盖后输入私人访问码。错误码应有明确提示，正确码可保存并显示当前版本。重启设置后再次检查，确认无需重新输入。再用装有新版更新逻辑的低版本测试包验证下载、系统安装及升级后的设置保留。
