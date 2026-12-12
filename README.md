# 轻隧面板 · TunnelDeck

**不是宝塔面板**，但长得像、用起来像：深侧栏 + KPI + 卡片表格的运维面板。
真正干的事是**内网穿透**——把本机高位端口上的服务，通过 frpc 系内核映射到公网；顺带在本地跑起 Nginx / PHP / MariaDB 三件套。

**不需要 root。** 全新独立项目，与之前的统一启动器互不影响。

---

## 一句话架构

```
公网域名 ──(frpc 隧道内核)──> 127.0.0.1:8080  Nginx
                                ├─ 静态站点 filesDir/www
                                ├─ *.php → 127.0.0.1:9000 php-cgi
                                └─ /__panel/ → 127.0.0.1:8090 内置面板
                              127.0.0.1:3306 mariadbd
```

四层（照宝塔的分层缩了一套，但没有 root、没有 systemd）：

| 层 | 实现 |
|---|---|
| 常驻层 | `CoreService` 前台服务，START_STICKY，3 秒探活自动拉起 |
| 路由层 | `MainActivity` 八段导航 + Web 面板 `/__bt/` 与 `/api/*` |
| 工具层 | `Store`(SQLite/签名)、`LogBus`(日志)、`Notif`(开始时刻+运行时长) |
| 执行层 | `NativeStack`、`TunnelEngine`、`WebPanel` |

## 无 root 的三条硬规则

1. **W^X**：Android 10（targetSdk 29+）起，应用可写目录一律不可执行。所以二进制必须随 APK 进 `jniLibs/<abi>/`，装到 `nativeLibraryDir`（`apk_data_file`），运行时用 `ProcessBuilder` 直接 exec；**绝不**下载后写进 filesDir 再 chmod。
2. **Bionic + PIE + 16KB 页**：普通 Linux glibc 二进制不能直接用。组件取自 Termux 官方 Android/Bionic 包（PIE），AGP 8.5+ 用 `zipalign -P 16` 对齐，满足 Android 15+ 的 16KB 页设备。
3. **只绑高位端口**：8080 / 8090 / 9000 / 3306。<1024 需要 root，公网入口由隧道域名提供，天然绕开。

明文 HTTP 只在环回和局域网放行（见 `network_security_config.xml`）；公网探活走裸 Socket 手写 HTTP/1.1，不受 `Cleartext HTTP traffic not permitted` 影响。

## 功能

- **八段导航**：首页 / 网站 / 隧道 / 文件 / 监控 / 日志 / 终端 / 设置
- **隧道**：`libfrpc.so -c frpc.toml` 启停、进程守护、ME Frp 官方 API 拉配置（`Bearer` + 合规 UA）、`/auth/proxy/list` 回查、裸 Socket 链路探活、vhost 404 归因
- **本地栈**：Nginx 静态+反代、php-cgi FastCGI、MariaDB 数据目录全在 filesDir；`daemon off`、`master_process off`，配置运行时生成
- **内置面板** `/__bt/`：绿顶栏深侧栏、KPI、5 秒自动刷新、窄屏 `data-label` 卡片表格
- **只读文件站**：SAF 多选导入，访客只能 GET/HEAD 下载，其它方法 405（含正确 Content-Length），文件名安全化 + 路径穿越校验
- **通知**：开始时刻 + 秒级已运行时长 + 访问次数，一键停止
- **保活**：前台服务 specialUse、PARTIAL_WAKE_LOCK、电池白名单弹窗、厂商设置入口、开机自启开关
- **终端**：白名单指令，不执行任意 shell

## 签名铁律（每个新项目都照做，别再犯）

同包名 + 不同签名证书 = 手机安装器必报「软件包与现有软件包存在冲突 / 开发者签名有异常」。
早期 CI 每次在全新 runner 上 `keytool -genkeypair`，就踩了这个坑。现在：

- `signing/tunneldeck.jks.base64` 是**固定证书**，CI 只解码、绝不重新生成；也支持 Actions Secret `SIGNING_KEYSTORE_B64` 覆盖
- 新项目开工先跑 `./signing/new_project.sh /path/to/new-repo`，会自动复制证书、CI 片段和检查清单
- 发布前比对 APK 签名 SHA-256 与证书指纹；设置页「签名证书」也显示本机指纹
- 图标铁律：Manifest 必须写 `android:icon="@mipmap/ic_launcher"`，不要拿系统 drawable 顶替

> 演示证书用于保证覆盖安装一致性；正式分发请换自己的证书并放进 Actions Secrets。

## v1.3.0 修了什么

- **503 / 隧道离线**：内核输出里 `start error` 被当成普通日志，进程活着就显示「运行中」——现在区分「进程活着」与「隧道在线」，被节点拒绝会给一句中文原因并停止自动重启
- **探测超时 / 回查失败**：3 秒探活和回查跑在主线程，Socket/HTTP 被 `NetworkOnMainThreadException` 掐断，实际是假故障 → 移到后台 HandlerThread
- **本机服务未起导致 503**：探活先查本机端口，再查公网域名；节点返回 503 明确写「隧道离线(503)」
- **官方配置不同步端口**：拉到官方 TOML 后按自定义 `localPort / localIP / serverAddr / serverPort / token` 覆盖
- **隧道 ID 难填**：留空时自动从 `/auth/proxy/list` 挑一条并写入域名
- **db 进程已退出刷屏**：数据目录未初始化不再硬启动、不参与探活；探活只重拉异常退出的组件
- **可自定义端口**：设置页「端口与连接」可改 Nginx / 面板 / PHP / DB / 隧道目标 / 节点端口 / 公网 HTTP 端口 / 节点地址 / 域名，保存后重启生效
- **UI 去文字**：状态条只留一行状态 + 一句原因，删掉长引导/说明卡，ANSI 颜色码不再进日志条

## v1.2.0 修了什么

- **安装冲突**：固定 CI 签名证书，后续版本可覆盖安装（v1.0.0/v1.1.0 装过的需卸载一次，先导出配置）
- **没有 App 图标**：补上 5 档 mipmap PNG + 自适应图标（绿渐变底 + 白色隧道拱门/节点），Manifest 引用
- **UI**：状态横幅随状态变色、KPI 按状态着色、导航胶囊/按钮按压反馈、分区标题品牌竖条、状态栏配色对齐
- **功能**：打开面板前自动拉起服务、配置导出/导入（卸载重装后恢复密钥）、设置页显示证书指纹、Web 面板加刷新按钮

## v1.1.0 修了什么

- **粘贴密钥没反应** → 保存后自动触发官方配置拉取并启动；新增「隧道 ID」输入
- **打开面板打不开** → 改为内置 WebView 面板页，不再甩给外部浏览器
- **Nginx/PHP/MariaDB 启动即退** → 注入脚本补上 `libssl.so.3` 这类带版本后缀的依赖库；失败给中文原因与建议
- **按钮点了像没动** → 延迟 900ms 刷新真实状态；状态签名变化才重绘，不再每 2 秒闪烁
- **停止全部还弹一条通知** → 修掉
- **状态横幅**：开始时刻、已运行时长、最近一条告警/错误常驻显示
- 终端输出改卡片展示（不再一闪而过的 Toast）、清空/复制/打开下载页按钮补齐
- `/api/status` 增加 clock / sites / domain / files 真值

## 出 APK（GitHub Actions）

```bash
export GH_TOKEN=ghp_你的token   # 勾选 repo 权限
./setup_repo.sh tunnel-deck 你的用户名
```

脚本会创建公开仓库、推送源码、抹掉 remote 里的 token。仓库的 `.github/workflows/build.yml` 会自动：
装 JDK17 + Android SDK 35 + NDK 27 → `native/build_all.sh` 注入三件套 → 生成签名 → `gradle assembleRelease` → 校验 16KB 对齐与证书 → 上传 Artifact，打 `v*` tag 还会发 Release。

取 APK：
```bash
gh run download --repo 你的用户名/tunnel-deck -n TunnelDeck-release
```

本地自己编译：需 JDK 17 + Android SDK 35 + build-tools 35（CI 环境同款），先 `./native/build_all.sh`，再 `gradle assembleRelease`。

## 组件注入脚本

`native/build_all.sh` 从 `packages.termux.dev` 的 Packages 索引按 Depends 递归解析并下载 `nginx / php / mariadb / frp` 及其运行库 deb，解包后把主程序改名为 `libnginx.so`、`libphpcgi.so`、`libmariadbd.so`、`libfrpc.so`，依赖 `lib*.so` 一并放进 `app/src/main/jniLibs/<abi>/`（`arm64-v8a / armeabi-v7a / x86_64`）。
任一组件失败只跳过它，APK 仍会产出，面板对应行显示「未内置」——不假装成功。注入清单会随构建归档到 `apk` 分支的 `dist/inject-report.txt`。

## 如实说的边界

- **单点在手机**：关机、进程被杀、隧道掉线，公网入口就断；国产 ROM 深度清理需手动加白名单。
- **MariaDB 是可选重组件**：占内存、易被低内存杀手回收；GPLv2 分发需附带对应源码（见 NOTICE）。
- **官方在线状态由服务端判定**，本地只能同步/探活/展示真实原因。
- **凭据只放 App 私有目录与 SQLite**，不进 APK；`debug.keystore` 是 CI 演示签名，正式发布请换自己的证书。
- 内置面板 8090 默认绑 `0.0.0.0`（局域网可达），公网暴露请自行确认网络环境。

## 你账号下可复用的现成资产

检索 `lyu323` 的公开仓库时看到几个和本项目同路子的东西，做二期时可以对接：

- `aurora-termux` / `zerotermux-aurora`：Termux 图形化派生版，天然带 Bionic 运行环境与包管理，可作为「高级模式」的宿主
- `cf-console`：只读 Cloudflare 控制台 Android App（zones / tunnels），隧道侧信息可互为补充
- `unified-launcher`：旧版统一启动器，本项目刻意与之独立，但可以复制它的凭据保险箱与前台保活经验

## 许可

本项目源码 MIT。第三方组件各自许可见 `NOTICE`：nginx BSD-2-Clause、PHP License、MariaDB GPLv2、OpenSSL/PCRE2/zlib 等。分发 APK 时请保留 NOTICE 并遵守对应许可证义务。
