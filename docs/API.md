# TVInput API v1 · Android TV 接入

适用 TVInput 1.0.0 至 1.1.1，Android 8.0（API 26）起。1.1.1 沿用相同的请求和结果，接入方无需修改。只传递普通单行文字。**自绘搜索页、无法更换默认键盘的设备，优先选择 Activity Result。** 如果应用已有标准编辑器且用户已选用 TVInput，直接使用 IME 即可。

| 入口 | 依赖 TVInput 为当前键盘 | 谁收到文字 | 何时提交 |
| --- | --- | --- | --- |
| `dev.tvinput.action.INPUT` | 否，安装即可 | 发起请求的 Activity | 电视预览后按「确认发送」 |
| 标准 `showSoftInput` | 是，否则显示其他键盘 | 当前系统编辑器 | 键盘逐键写入；手机发送一次写入 |
| `dev.tvinput.action.SHOW_QR` | 是，且有活动的文本编辑连接 | 同上 | 只预选「手机输入」，电视按确定才开端口 |

1.1.0 把混合键盘的「手机输入」移到左侧。`SHOW_QR` 预选后，按确定开始扫码，按 → 返回原按键。若产品有独立的「手机输入」按钮且不能依赖默认键盘，使用 `mode="qr"`。请勿模拟方向键或依赖坐标，键位不属于 API 契约。

## 独立调用：一次请求，一次结果

在前台 Activity 内，由用户主动触发。调用方无需网络权限、TVInput SDK、绑定服务或 `<queries>`。固定目标包 `dev.tvinput`，避免无关应用响应；不要使用 `NEW_TASK`、`startActivity()`、广播或设置页。不要硬编码实现类名。以下示例使用 AndroidX `ComponentActivity`，假设 `query` 是当前页面的 `EditText`。纯平台项目可直接参考[能独立编译的示例](../sample/src/main/java/example/tvsearch/SearchActivity.kt)。

```kotlin
private val input = registerForActivityResult(
    ActivityResultContracts.StartActivityForResult()
) { result ->
    if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
    val data = result.data ?: return@registerForActivityResult
    if (data.getIntExtra("apiVersion", 0) != 1) return@registerForActivityResult
    val text = data.getStringExtra("text") ?: return@registerForActivityResult
    if (text.isBlank() || text.length > 64 || text.any { it.isISOControl() }) return@registerForActivityResult
    query.setText(text)
    query.setSelection(text.length)
}

private fun requestInput() {
    val request = Intent("dev.tvinput.action.INPUT").setPackage("dev.tvinput")
        .putExtra("apiVersion", 1)
        .putExtra("mode", "both")
        .putExtra("title", "搜索影片")
        .putExtra("hint", "输入片名、演员或导演")
        .putExtra("maxLength", 64)
    try {
        input.launch(request)
    } catch (_: ActivityNotFoundException) {
        showSystemKeyboard()
    } catch (_: SecurityException) {
        showSystemKeyboard()
    }
}

private fun showSystemKeyboard() {
    if (query.requestFocus()) query.post {
        getSystemService(InputMethodManager::class.java).showSoftInput(query, 0)
    }
}
```

用 `android.app.Activity`、`android.content.Intent`、`android.content.ActivityNotFoundException`、`android.view.inputmethod.InputMethodManager` 和 `androidx.activity.result.contract.ActivityResultContracts`。在 Activity 创建前注册 launcher；多字段页面自行绑定请求与字段，避免并发请求，页面重建后只填仍有效的目标。自绘页可用原来的字母墙回退。若要先查询安装状态，Android 11+ 按需在 manifest 的 `<queries>` 中声明 `<package android:name="dev.tvinput" />`，仍要处理启动异常。

### 请求 extras

所有字段可省略，名字区分大小写。显式 `null`、类型错误及越界均拒绝；未知 extras 忽略。长度按 UTF-16 代码单元计，等同 Kotlin `String.length`，例如 `中🎬` 长度为 3。

| 名称 | Android 类型 | 默认值 | 取值与行为 |
| --- | --- | --- | --- |
| `apiVersion` | Int | `1` | 只接受 `1`，与 APK 的 `versionCode` 无关 |
| `mode` | String | `both` | `keyboard` 仅本地；`qr` 仅扫码；`both` 两者可混用 |
| `title` | String | 输入文字 | 非空白单行，最多 40；过长时显示省略号 |
| `hint` | String | 试试输入片名或网址 | 非空白单行，最多 80；只在空草稿展示 |
| `maxLength` | Int | `1024` | 1 至 1024；超限不截断，保留原稿 |
| `inputType` | Int | `1` | 只允许 `InputType.TYPE_CLASS_TEXT` 原值；密码、PIN、其他变体或标志位均拒绝 |

`qr` 模式先在电视上按「开启扫码」，重新扫码成功会替换草稿。`both` 模式从空草稿开始，手机文字追加到末尾，网页显示剩余额度，退格按 Unicode 码点删除。电视不把原输入内容、标题或提示传给手机。不可提交空白、控制字符、U+2028 至 U+202E 或 U+2066 至 U+2069。文本不去除首尾空格。

### 结果与取消

| 结果 | extras | 调用方处理 |
| --- | --- | --- |
| `Activity.RESULT_OK`（−1） | `text: String`、`apiVersion: Int = 1` | 验证后填入原目标，业务动作另行确认 |
| `Activity.RESULT_CANCELED`（0） | `error: String = "invalid_request"` | 检查参数；不含文字 |
| `Activity.RESULT_CANCELED`（0） | 可能无 Intent | 用户退出、界面重建等，保留原值，不自动重试 |
| 启动抛异常 | 无可靠结果 | 未安装、旧版或被系统限制，使用本地备用方案；系统还可能补发取消回调 |

按返回先关扫码，再按返回取消请求。二维码超时（120 秒）、输入页暂停或网络启动失败不回传文本，仍在输入页时可手动重试。输入页重建按取消处理，不持久化草稿。无 `callingPackage` 或错误 action 直接结束。`callingPackage` 来自系统，标题和提示由调用方提供，不代表可信身份。调用方须把结果视为用户输入，禁止直接执行命令、自动打开链接或自动提交订单。

## 系统 IME：沿用现有编辑器

```kotlin
query.setSingleLine(true)
query.inputType = InputType.TYPE_CLASS_TEXT
query.imeOptions = EditorInfo.IME_ACTION_SEARCH
// 可选：在连接建立前设置，去掉这一行即默认选中 q。
query.privateImeOptions = "dev.tvinput.action.SHOW_QR"
openSearch.setOnClickListener { showSystemKeyboard() }
query.setOnEditorActionListener { field, action, _ ->
    if (action == EditorInfo.IME_ACTION_SEARCH) {
        runSearch(field.text.toString()) // 调用方自己的搜索逻辑
        true
    } else false
}
```

若输入法已经显示，可在用户按下手机输入快捷键时请求重新预选：

```kotlin
getSystemService(InputMethodManager::class.java)
    .sendAppPrivateCommand(query, "dev.tvinput.action.SHOW_QR", null)
```

该命令无返回值，不接收文字、令牌或回调地址。没有连接、键盘未显示、不是 TVInput、已在扫码中或输入类型不允许时，不保证生效。不要覆盖已有的其他 `privateImeOptions` 协议。IME 遵循应用的 `InputConnection` 与 `InputFilter`；手机提交成功表示提交给编辑器，无法保证应用未过滤或截断。`maxLength` 参数仅适用于独立调用。

## 安全和兼容性

- 仅用于可信家庭网络的搜索词、公开网址等。局域网 HTTP 没有加密或防篡改能力。禁止用于密码、验证码、带有凭证的链接等，调用方不能把敏感字段伪装为普通文本。
- Android 包名限定不等于签名认证。公开分发时从可信渠道安装；有身份要求时由合作方校验发行证书。不要固定本地测试证书。
- TVInput 不提供任意文本注入广播、后台常驻 HTTP API 或模拟按键服务。扫码页内部协议随 APK 更新，不作为第三方兼容契约。旧版 0.1.0 仅支持标准 IME。v1 新增可选字段应保留默认行为；改变字段含义或必填项须另定版本。

参考：[Android Activity Result](https://developer.android.com/training/basics/intents/result)、[InputMethodManager](https://developer.android.com/reference/android/view/inputmethod/InputMethodManager)、[键盘可见性](https://developer.android.com/develop/ui/views/touch-and-input/keyboard-input/visibility)。
