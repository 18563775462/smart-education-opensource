# 智慧教育 Agent 桌面端白板视频

> 发版与联调规则见 [部署与联调硬性规范](../docs/education-deployment-rules.md)：桌面端只允许连接线上 `https://edu.example.com`（`AGENT_DESKTOP_SERVER`），不要指向本地 `48080` / `48090`，也不要在开发机启动本地后端做联调。

课堂演示页面中的直播按钮会请求分享当前应用窗口。用户在桌面对话框中确认后才会开始采集。麦克风由课堂演示页面按用户选择单独请求，macOS 可能要求在「系统设置 → 隐私与安全性」中允许麦克风和屏幕录制。

## 为每个安装配置身份密钥

直播启动和高于 360p 的回放需要后端认可的 Ed25519 安装密钥。请为每个受信任的安装分别生成密钥，并保持私钥仅对该设备的桌面应用运行账号可读。使用 OpenSSL 生成 PKCS#8 PEM 私钥并导出用于服务端登记的 Base64 SPKI 公钥。

```sh
openssl genpkey -algorithm Ed25519 -out whiteboard-video-private-key.pem
openssl pkey -in whiteboard-video-private-key.pem -pubout -outform DER | openssl base64 -A
```

1. 在桌面应用菜单中选择「文件 → 打开配置文件」，将私钥文件放在配置文件所在目录。管理员也可以在启动桌面应用时通过 `AGENT_DESKTOP_WHITEBOARD_PRIVATE_KEY_PATH` 指定独立的私钥文件绝对路径。
2. macOS 和 Linux 上将私钥权限设置为 `0600`。Windows 上使用文件 ACL 将读取权限限制到应用运行账号和设备管理员。
3. 将导出的公钥加入后端 `EDU_WHITEBOARD_VIDEO_DESKTOP_PUBLIC_KEYS` 的逗号分隔列表。更换设备或撤销访问时，从服务端列表删除旧公钥。安装包由各安装共用，私钥由管理员单独配置。
4. 桌面签名默认绑定 `https://edu.example.com` 服务源。使用其他服务源的安装应在应用启动时设置 `AGENT_DESKTOP_SERVER`，且桌面配置的服务地址应与该设置同源。开发模式允许 `localhost`、`127.0.0.1` 和 `[::1]` 通过 HTTP 连接。

每次授权都使用后端签发并校验的一次性挑战。私钥由 Electron 主进程读取，页面只接收针对本次挑战的签名。普通网页可以申请 360p 回放票据。桌面客户端申请更高画质时，后端将票据绑定到签发所用的公钥。Electron 主进程仅为受信任回放页面发往指定服务的原生媒体请求附加该安装的签名，后端每次验证签名。将高画质播放链接复制到浏览器后，仅凭链接无法播放。

## 部署白板视频服务

1. 应用数据库迁移 [education_whiteboard_video.sql](../sql/mysql/education_whiteboard_video.sql)，创建录像和上传分片索引。
2. 设置 `EDU_WHITEBOARD_VIDEO_STORAGE_DIR` 为可写的持久化绝对路径。它包含直播源文件和回放文件，应由后端进程私有访问。多实例部署时，各实例需要挂载同一支持文件锁的存储目录，并共享业务数据库及 Redis。
3. 安装支持 `libx264` 和 AAC 的 FFmpeg，并确保 Java 进程可以运行 `ffmpeg` 与 `ffprobe`。二进制位置可通过 `EDU_WHITEBOARD_VIDEO_FFMPEG` 和 `EDU_WHITEBOARD_VIDEO_FFPROBE` 指定。请监控私有目录容量和录像的转码状态。
4. 通过前述步骤登记桌面端安装公钥，然后构建并发布网页和桌面端。现有客户端下载使用站内 `/downloads/education-agent-macos-arm64.dmg`、`/downloads/education-agent-macos-x64.dmg` 和 `/downloads/education-agent-windows-x64.exe`。桌面自动检查更新使用 `/desktop/update.json`。
5. 使用已关联班级的白板，从桌面端开播并用该班级学生账号进入实时白板。结束后，等待转码完成，再从白板列表打开视频回放。网页端使用流畅档，已登记的桌面端可选择实际生成的更高档位。提高采集窗口分辨率后会生成更多可用档位。

## 桌面端增量更新

- `0.3.9` 用户通过旧版 `/desktop/update.json` 收到安装提醒，覆盖安装一次支持增量更新的版本。从下一次升级起，客户端通过安装包内的 HTTPS 更新源检查版本。下载可在设置或托盘菜单启动，完成后由用户确认重启。
- Windows x64 在对应环境运行 `pnpm dist:win`。macOS arm64 和 x64 分别在对应架构的 Node 环境运行 `pnpm dist:mac`。macOS 正式发布需要 Developer ID 签名和公证。
- 将三套产物汇总到 `desktop/release/<平台>/<架构>/`，运行 `pnpm stage:update`。从 `release/site/desktop/releases/` 先发布版本化安装包和 `.blockmap`，再发布 `latest.yml` 与 `latest-mac.yml`，最后发布 `release/site/desktop/update.json` 供旧版使用。保留旧版本的安装包和块映射，发布同一版本号时使用同一组产物。
- 正式 Nginx 配置从站点持久目录的 `desktop/releases/` 提供更新文件。旧版 `update.json` 沿用网站发布目录。容器部署把暂存文件合入静态根目录。确认更新包 URL 支持 HTTP Range，并在内测时验证差量与整包回退。
- 首次增量更新缺少本地基包时，更新器会下载整包。之后有缓存时可按块下载。macOS 更新取用 ZIP，DMG 供初次安装和旧客户端覆盖安装。

## 原生模块与性能

桌面端包含一个自研 Node-API 原生模块（`native/memory`），提供进程内存指标、空闲页归还和原生 SHA-256。

- 启动与内存优化的实测结论、N-API 与 native addon 的原理：[docs/native-and-performance.md](docs/native-and-performance.md)
- 桌面端功能扩展、原生模块承接边界、Agent V2 完善方向：[docs/roadmap.md](docs/roadmap.md)
- 白板直播 IM 通讯方案与免费 SDK 选型：[docs/whiteboard-im-plan.md](docs/whiteboard-im-plan.md)

```sh
cd desktop
node scripts/verify-native.mjs   # 原生模块可用性与哈希正确性
node scripts/verify-lazy.mjs     # 设备模块延迟加载
EDU_BENCH_RUNS=6 node scripts/bench-startup.mjs   # 启动与内存基准
```

构建要求：macOS 需要 Xcode Command Line Tools，Windows 需要 MSVC Build Tools。缺少 C 工具链时可用 `EDU_NATIVE_SKIP=1 npm run build` 跳过原生编译，客户端会自动降级到纯 JS 实现。
