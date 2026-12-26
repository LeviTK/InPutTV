# TVInput 1.2.0 开发指南

项目包含两个独立的 Android 应用。`:app` 是 `dev.tvinput`，`:sample` 是 `example.tvsearch`。示例没有对主模块的编译依赖或网络权限，通信使用 [普通文字 v1 和密码 v2](API.md)。修改协议时同时更新示例、这份契约和[验收记录](TESTING.md)。

密码模式要求两端同签名，不能放宽 v1 的文本检查来兼容。`InputActivity` 在加载布局前设置 `FLAG_SECURE`；只把圆点写入视图，禁用手机入口，暂停时清空草稿并结束页面。正常确认通过独立的 `password` 键回传。调用方也要保护自己的输入框和生命周期；不依赖密码页的窗口标记保护调用方。

## 原生键盘和独立输入页共用同一套交互

主模块源码位于 `app/src/main/java/dev/tvinput/`。选择 Kotlin、Android 原生 Views/XML 和 `InputMethodService`，因为 TV 端需要直接处理遥控器、输入连接和输入窗口生命周期。手机页只用原生 HTML、CSS 和 JavaScript，随 APK 打包，无需外网、构建前端或安装手机端应用。

| 文件 | 责任和不变量 |
| --- | --- |
| `SetupActivity.kt` | 观察系统设置，显示启用与选中状态，提供试输；不静默切换键盘。 |
| `TvInputService.kt` | 匹配 `EditorInfo`，普通文本才允许扫码。切换、重启、结束编辑器或收起输入视图时取消会话。`commitText` 处理选区，`sendDefaultEditorAction` 单独触发动作。 |
| `InputActivity.kt` | 校验 action、调用包、参数类型和长度，草稿只保存在内存中。只有电视确认才 `setResult`。暂停时关闭扫码；重建时取消。API 33+ 将返回交给 `OnBackInvokedDispatcher`，不在按键按下时重复取消。 |
| `KeyboardPanel.kt` | 共享的 QWERTY、数字符号、大小写和方向导航；控制扫码面板及 Job。主线程串行更新焦点、确认会话及交付文本，IO 线程启动监听、生成 ZXing 二维码、清理服务。 |
| `PhoneServer.kt` | 每次扫码一个临时 Ktor CIO 监听器、一个令牌、一次原子认领。`PhoneServerTest` 用真实回环 HTTP 验证接口。 |
| `app/src/main/assets/index.html` | 输入整行后明确提交，不同步中间选词，不读剪贴板。用服务器替换的 `{{limit}}` 显示长度和校验，粘贴超限提示修改而不静默截断。 |

同一个编辑器内，切换大小写只更新标签，切换符号页只增删行尾数量有变化的键。方向键与点击共用当前按键动作，功能键不依赖显示文案。换编辑器时重新绑定整套按键，避免复用旧连接的回调。

查网络、读网页、监听端口和生成二维码均在后台执行。ZXing 以原始模块尺寸输出，保留静区，绘制时关闭插值。旧版单是 512 × 512 的 `IntArray` 就需 1 MiB；现在临时数组随实际码宽变化。不要把此差值当作整个进程的内存降幅。

## 源码参考和取舍

| 参考项目 | 源码中的做法 | TVInput 的选择 |
| --- | --- | --- |
| [LeanKeyKeyboard · LeanbackImeService](https://github.com/yuliskov/LeanKeyKeyboard/blob/abe39bd25889ea9006402273b36db9bdf38c05e4/leankeykeyboard/src/main/java/com/liskovsoft/leankeyboard/ime/LeanbackImeService.java) | 电视键盘控制器处理按键，使用 `InputConnection.commitText` 与 `sendDefaultEditorAction`。 | 将键盘交互与写入目标分开，重用相同键盘；输入文字不隐式触发搜索。 |
| [LeanKeyKeyboard · KeyMapperImeService](https://github.com/yuliskov/LeanKeyKeyboard/blob/abe39bd25889ea9006402273b36db9bdf38c05e4/leankeykeyboard/src/main/java/com/liskovsoft/leankeyboard/ime/KeyMapperImeService.java) | 接收广播形式的文字与按键并交给当时活动的连接。 | 不实现广播注入，防止请求跨越焦点变更。私有提示只移动高亮，独立调用只回传发起者。 |
| [TVKeyboard · TvInputMethodService](https://github.com/f1uke76/TVKeyboard/blob/master/app/src/main/java/com/tvkeyboard/tv/TvInputMethodService.java) | 手机网页与 WebSocket 协作，用 `setComposingText` 实时更新。 | 保留手机浏览器与局域网直连；改用单次 POST，减少多客户端抢写、拼音中间态及断线重放。 |
| [ZXing · IntentIntegrator](https://github.com/zxing/zxing/blob/master/android-integration/src/main/java/com/google/zxing/integration/android/IntentIntegrator.java) | 限定目标包、启动外部 Activity、解析返回结果。 | 借鉴调用模式。`INPUT`、`SHOW_QR` 和参数均为 TVInput 自有协议，不要求合作方引入 ZXing，也不声称兼容上述项目接口。 |

## 搜狗 TV 版对照：先缩短扫码路径

2026-12-26 查阅公开资料，未安装厂商提取包，未取得其源码或私有协议。不同电视厂商的定制版本可能不同。

| 证据 | 能确认的范围 | TVInput 的选择 |
| --- | --- | --- |
| [搜狗开放平台 · TV 定制版](https://open.shurufa.sogou.com/product/1004?from=nav) | 官方列出遥控器布局优化、扫码绑定、手机跨屏输入、语音、拼音和影视词库。页面提供商务联系，未给出可直接调用的跨屏 Intent、SDK 或网络协议。 | 第三方沿用 [TVInput API v1](API.md)，不依赖厂商包名或私有广播。 |
| [康佳 R3 报道](http://www.pjtime.com/2020/11/133066496842.shtml)与[海信定制版体验](https://www.fenxm.com/1262.html) | 两者都提到键盘左侧扫码。后者演示输入框获焦、选择入口放大二维码、手机微信扫码、粘贴并点「发送到设备」。作者还报告蜂窝网络可用。 | 保留显式发送、按需开码。跨网体验不能证明云中转、WebSocket 或具体鉴权方式；本项目只在可信局域网直连，不要求微信。 |
| [搜狗专利申请 CN109144285A](https://patents.google.com/patent/CN109144285A/zh) | 以电视搜索为例，描述本地与服务器候选合并、去重、排序，再由用户选词。这是候选词方案，不能证明某款电视安装包采用它。 | 影片联想更适合由有片库的搜索应用在本地完成。英文键盘不上传打字过程，不保存输入历史。 |

**1.1.0 已把扫码移到键盘左侧。** 从混合键盘初始 `q` 到二维码，旧版需下三次、右四次、确定，新版按左、确定。仅扫码模式和 `SHOW_QR` 预选后仍只需按一次确定。单纯高亮不会开端口，禁止扫码的编辑器不会留下空列或隐藏焦点。

## 遥控器导航与返回

- 手机入口独立于字符区。选中时保留原行列，按右恢复；成功接收文字后改选确认或搜索，仍需用户主动执行。仅扫码模式重新扫码成功才替换草稿。
- 上下穿过不同宽度的行时，始终以起始键中心的相对横坐标定位，避免连续取整造成偏移。横向移动或切换页面后重新定位。字符和确认动作忽略重复事件；只有在退格键开始的同一次长按才允许连删，识别系统长按标记及按键时间。
- 生成二维码时立即显示准备状态，显示二维码后按单调时钟倒数。两个宿主共用 `KeyboardPanel`：扫码时消费返回键按下，在松开时取消；API 33+ 还临时注册 `PRIORITY_OVERLAY` 处理系统返回。关闭扫码时撤销回调，避免同一次返回关闭整个键盘。取消、超时或启动失败保留原稿和扫码入口。

## 局域网会话不对第三方开放

电视确认后检查当前 Wi-Fi 或以太网的私有 IPv4，用随机端口生成 `http://地址:端口/#令牌`。令牌位于 fragment，GET 不发送令牌，网页加载后用 `history.replaceState` 移除。请求页面禁止缓存和嵌入，仅数字长度进入页面模板。手机不能读取原编辑器文字。

`POST /input` 只接收同 Host、同 Origin、匹配 Bearer 令牌的 `text/plain`，要求 Content-Length 为 1 至 4096 字节，不允许 Transfer-Encoding。先严格解码 UTF-8，再检查长度、空白和控制字符，通过后才原子认领，主线程核实会话仍活动。204 表示电视接受文字，独立模式尚需用户确认；400 可更正后重试，403 为来源或令牌不符，410 为已认领或目标失效。认领后即使编辑器抛出运行时异常或响应发送失败，也会结束本次等待，禁止重放。端口已经关闭时可能直接断连。网络超时不自动重发。

二维码显示后 120 秒超时，停止时取消会话并在 IO 线程关闭端口。局域网明文不能抵御旁路监听和篡改，令牌不提供加密。不要记录二维码地址、请求体或令牌，不要开启常驻服务。目标 SDK 升至 37 前，按 [Android 局域网权限指南](https://developer.android.com/privacy-and-security/local-network-permission) 实现 `ACCESS_LOCAL_NETWORK` 运行时授权和拒绝回退，另测 Android 17。当前 target 36。

## 从源码构建

Android Studio 打开包含 `settings.gradle.kts` 的目录。Gradle Wrapper 9.9.4 锁定 SHA-256；AGP 9.5.3 使用内建 Kotlin，Java 字节码 17。本机验证使用 Android Studio 自带 JBR 25、SDK Platform 36、Build Tools 36.0.0、Platform Tools。Ktor CIO 3.6.3、Coroutines Android 1.11.0、ZXing Core 3.5.4 和 JUnit 4.13.2 版本见 `app/build.gradle.kts`。

```powershell
$env:JAVA_HOME = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'User')
$env:ANDROID_HOME = 'D:\Android\Sdk'  # 其他机器换成实际路径
$env:Path = "$env:ANDROID_HOME\platform-tools;" + $env:Path
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug assembleRelease
```

首次构建联网，缓存完成可加 `--offline`。也可用本机 `local.properties` 指定 `sdk.dir`，不要随源码分发。`app/build/reports` 和 `sample/build/reports` 下查看报告。Release 主模块开启 R8 和资源压缩，`proguard-rules.pro` 只豁免可选调试探测使用的 Java 管理类。

## 用独立模拟器做端到端回归

本机 AVD 为 `TVInput_API_26`（x86）和 `TVInput_API_36`（x86_64），Android TV 1080p。新机器在 Device Manager 创建对应 TV 镜像，启动并等桌面就绪。仅在专用模拟器运行：脚本会重新打开示例、发送遥控键、读取 UI 并短时转发端口。`adb devices` 确认序列号，以下以 `emulator-5584` 为例。

```powershell
$tv = 'emulator-5584'
adb -s $tv install -r app\build\outputs\apk\debug\app-debug.apk
adb -s $tv install -r sample\build\outputs\apk\debug\sample-debug.apk
# 测试机装有 Chrome、Node.js 24；测试依赖不进入 APK。
npm.cmd install --prefix .\build\smoke --no-save --no-package-lock jsqr@1.4.0 pngjs@7.0.0 playwright-core@1.66.1
$env:NODE_PATH = (Resolve-Path .\build\smoke\node_modules).Path
node tools\smoke.cjs $tv
```

先用系统自带键盘跑一次，验证独立模式不改变默认输入法。然后在电视设置中选用 TVInput 再跑一次，自动增加 IME 预选、扫码写入和搜索动作断言。可在序列号后加本地截图目录，截图可能包含有效二维码，失效前不要分享。模拟器的 10.0.2.x 地址通常不能由实体手机直连，脚本解码屏幕上的实际二维码，临时 `adb emu redir` 并只在测试 Chrome 中映射地址，保留原 Host 和 Origin。真实家庭网络无需转发。

## 交付和升级

正式构建位于各模块 `build/outputs/apk/release/*-release-unsigned.apk`，由发行方使用受控的专用密钥签名，运行 `apksigner verify --verbose` 并在签名包上复测。`*-local.apk` 仅供本地安装验证：Release 构建使用本机 Android 调试证书签名，不能作为公开发行证书。签名不同不能覆盖安装；测试设备卸载前先切回其他键盘，确认可丢弃原应用数据。发布升级须保持密钥及包名，递增 `versionCode`。API 版本与应用版本分开维护。

### GitHub Actions 构建与发布

[Android 工作流](../.github/workflows/android.yml) 在每次推送分支或手动运行时执行 `testDebugUnitTest lintDebug assembleRelease`。从 Actions 运行页面下载 **InPutTV** 产物（保留 14 天）。其中 `-test.apk` 每次使用临时证书，适合独立测试设备，不能覆盖上次的安装。`unsigned` 是签名前的中间产物，仅保留 1 天。CI 不执行模拟器或实机验收。

签名库保存在 GitHub 的 `release` 环境中（Settings → Environments → release）。只允许 **Tag** 类型的 `v*.*.*`，不要添加同名分支规则。分支和手动构建使用无密钥的 `ci` 环境。正式签名使用两个 Environment secrets：

- `ANDROID_KEYSTORE_BASE64`：专用 PKCS#12 签名库的单行 Base64，密钥别名 `inputtv`。
- `ANDROID_KEYSTORE_PASSWORD`：签名库与密钥共用的密码。离线备份签名库和密码，不要提交到仓库。仅授予可信维护者仓库写权限。

两个正式 APK 的签名证书 SHA-256 必须是 `9136aedd57c1e70a63d3404c604844d502f750c905cb86172f9f970a0eb6bd1a`。可用 `apksigner verify --print-certs 文件名.apk` 核对。此指纹标识签名证书，与每次构建改变的文件哈希不同。

1. 递增 `app/build.gradle.kts` 的 `versionCode`，设置三段数字的 `versionName`。示例包单独维护版本。完成验收后合入 `main`。
2. 在对应提交上创建并推送 `v` 加主包版本号的标签，例如主包为 `1.2.1` 时执行 `git tag v1.2.1`、`git push origin v1.2.1`。推送标签即授权发布。手动运行工作流即使选择标签也只构建测试包。
3. 工作流检查提交属于 `main` 历史、标签与实际 APK 版本一致，签名并验证两个 APK。只有发布任务有写权限，它创建新的 GitHub Release，附上两个 APK、源码交付 ZIP 和 `SHA256SUMS.txt`。下载四个附件后可用 `sha256sum -c SHA256SUMS.txt` 校验。ZIP 内的校验文件只覆盖两个 APK。

签名配置缺失、证书不符或标签移动时不会发布。修复配置后可以重新运行失败的标签任务。已发布版本不会被覆盖；已有同名草稿时先检查附件和失败日志。v1.2.0 及此前的 `-local.apk` 使用调试证书，无法覆盖升级到正式签名版。密码直调 v2 要求调用方也使用相同证书，不能与旧签名的 ZY TV 1.3.0 配对。普通文字 v1 和标准 IME 不要求同签名。
