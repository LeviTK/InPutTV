# InPutTV · 电视英文键盘与手机扫码输入

在 Android TV 上用遥控器打英文，或用手机扫码输入中文、片名和网址。手机浏览器直接连接电视，无需安装手机 App、注册账号或经过云端。支持 Android 8.0 及以上电视和盒子。

[![下载最新版本](https://img.shields.io/badge/Download-Latest%20release-7DE7D0?style=for-the-badge&logo=github&logoColor=white&labelColor=202B3C)](https://github.com/LeviTK/InPutTV/releases/latest) [![下载 v1.2.0 测试 APK](https://img.shields.io/badge/Test%20APK-v1.2.0-40536B?style=for-the-badge&logo=android&logoColor=7DE7D0&labelColor=202B3C)](https://github.com/LeviTK/InPutTV/releases/download/v1.2.0/TVInput-1.2.0-local.apk)

![电视上选中「手机输入」，手机浏览器输入「沙丘 2 / Dune」后点「发送到电视」](docs/images/keyboard-phone.png)

## 在电视上开始使用

1. 从[最新版本](https://github.com/LeviTK/InPutTV/releases/latest)下载并安装 **TVInput** 主包。电视上的应用名是 **TVInput**，无需安装 TVSearch 示例。
2. 打开 TVInput，在「输入法设置」中启用，再用「切换键盘」选中。如果没有选择弹窗，请到电视的语言与输入法设置中切换。
3. 打开搜索框。从默认的 `q` 按 **←、确定** 显示二维码。手机连接同一可信局域网，扫码后在浏览器输入文字，点「发送到电视」。

**扫码使用明文 HTTP，请勿发送密码、验证码或私人信息。** 密码框和 PIN 输入框不显示扫码入口。断网时仍可使用遥控器键盘。

系统输入法直接在光标处插入文字或替换选区，按电视上的「搜索」才发送搜索动作。部分应用会随文字变化即时搜索。独立调用时，先核对电视右上角的接收应用，再按「确认发送」。

> **安装与升级**：v1.2.0 的 `-local.apk` 使用调试签名，只用虚构数据测试。首次改装正式签名版时不能覆盖安装，请先切换到其他键盘，确认可以清除旧应用数据后再卸载旧包。[查看签名与校验方式](docs/DEVELOPMENT.md#交付和升级)

## 遥控器怎么按

| 想做什么 | 操作 |
| --- | --- |
| 从默认 `q` 打开扫码 | 按 **←、确定**。从其他行的最左键也能按 ← 选中「手机输入」。仅选中不会联网。 |
| 放弃扫码，继续打字 | 按返回关闭二维码，按 → 回到之前的键。倒计时结束也会回到手机入口，按确定可生成新码。 |
| 插入空格后回到原字母 | 例如从 `t` 连按三次 ↓，按确定输入空格，再连按三次 ↑ 回到 `t`。 |
| 改错字 | 选中「退格」，短按确定删除一次；支持按键重复的遥控器可长按连续删除。长按字母或确认发送不连发。 |
| 手机发送后检查内容 | 混合模式自动选中「确认发送」，按 ← 可退格；仅扫码模式按 ← 可选择「重新扫码替换文字」。重新扫码后取消不会丢失旧稿。 |

## 扫码连不上怎么办？

电视可以接网线或 Wi-Fi，手机必须能直接访问电视。请检查是否使用了访客网络、客户端隔离、蜂窝网络或纯 IPv6 网络。二维码两分钟内有效，只能提交一次。没有收到回复时先看电视，避免重复输入。不要分享二维码或发送带密钥的链接。TVInput 不保存输入历史。

## 开发者接入

[接入 API 与 Kotlin 示例](docs/API.md) · [TVSearch 源码](sample/src/main/java/example/tvsearch/SearchActivity.kt) · [构建与发布](docs/DEVELOPMENT.md) · [验收记录](docs/TESTING.md)

标准输入框可使用系统输入法。自绘字母墙如果没有系统输入连接，安装输入法不会自动接管它。应用可以用 **Activity Result** 直接调用 TVInput，无需更改默认键盘。

### 用 TVSearch 试用普通文字接口 v1

1. 在电视安装 TVInput 和可选的 TVSearch 示例包。打开「TVInput 接入示例」，选择「键盘与扫码」「仅键盘」或「仅扫码」。前三个入口直接调用 TVInput，第四个入口使用当前系统键盘。
2. 核对电视右上角接收应用是 `example.tvsearch`。方向键选择、确定键输入；选择「手机输入」或「开启扫码」，手机扫码后用浏览器发送 `沙丘 2 / Dune`。
3. 电视预览无误后按「确认发送」。示例只回填搜索框，不联网搜索。扫码时按返回先关闭二维码，再按返回退出；取消不会清空原搜索词。

### 同签名应用的本地密码输入 v2

从 v1.2.0 起，**只有同签名应用**可以直调本地密码键盘。密码仅用遥控器输入，返回或切到后台会取消。ZY TV 1.3.0 的测试版可从登录页密码框右侧的「TVInput」入口调用同签名测试版，无法直调改用正式签名的 TVInput。普通文字 v1 和系统输入法没有同签名限制。

从当前源码一起构建主包和示例，用同一证书签名。运行 TVSearch，按 ↓ 选择「测试密码输入」，示例只显示收到的位数。v1.1.0 发布页的旧示例没有这个入口。

## 快速构建

Android Studio 打开本目录，配置 SDK 36 和 JDK 后运行 `./gradlew assembleDebug testDebugUnitTest lintDebug`（Windows 用 `.\gradlew.bat`）。首次构建需要联网。输出为 `app/build/outputs/apk/debug/app-debug.apk` 和 `sample/build/outputs/apk/debug/sample-debug.apk`。`assembleRelease` 默认输出未签名包。项目不包含发布密钥。
