# 额度小窗

给 OPPO / ColorOS 准备的个人测试版。Android 10 及以上，设备和系统均须支持 ARM64（arm64-v8a）。包名为 `cn.usage.pocket`。这是非官方客户端，开发方案和代码中出现的产品名用来说明兼容的服务。

## 0.1.1 更新

[覆盖安装包](https://github.com/SunTaiBai/codexUsage/releases/download/v0.1.1/PocketQuota-0.1.1-arm64.apk) · [SHA-256](https://github.com/SunTaiBai/codexUsage/releases/download/v0.1.1/PocketQuota-0.1.1-arm64.apk.sha256) · [手机操作说明](dist/OPPO-测试说明.md) · [界面实测](design-qa.md)

- 「概览」展示账户实际返回的用量周期、重置时间和倒计时。只有周额度时展示单环，有 5 小时与周额度时展示双环。点卡片可看全部额度组。
- Token 柱状图支持近 7 天和 30 天。点柱子选择日期，点数字查看完整值。「使用足迹」可以逐日查询，显示最近 16 周的热力图及最近 30 天记录。未返回的日期留空，真实的 0 单独显示。
- 「组件」保留 2×2、4×2，新增 5×2、5×3。可编辑每个桌面实例的样式、内容、周期、顺序、时间格式、外观、配色、RGB 自定义色和背景不透明度。桌面最终分配的空间决定排版。
- 13 种样式包括综合看板、圆环仪表、大字刻度、双行进度、使用足迹、用量趋势、Token 用量、连续使用、重置倒计时、积分与重置、使用成就、服务状态、模型列表。
- 使用成就、积分余额、额外重置次数和模型推理等级都只读。缺失项显示「未提供」或横线。额外统计失败时仍可查看已有的额度，过期的周期不会自动变成满额。

## 从 GitHub 构建

[提交规范和发版流程](CONTRIBUTING.md) · [版本记录](https://github.com/SunTaiBai/codexUsage/releases)

普通调试包可直接运行 `./gradlew.bat :app:assembleDebug`。需要 ARM64 引擎时，请下载上方 APK 与同名校验文件并放入 `dist`。仓库只跟踪引擎清单，原生库从安装包恢复。使用 Python 3.11 或更高版本执行以下命令。

```powershell
python scripts/restore-runtime.py dist/PocketQuota-0.1.1-arm64.apk
python scripts/verify-apk.py dist/PocketQuota-0.1.1-arm64.apk
```

恢复脚本只提取清单指定的库，验证 SHA-256 后才写入。已有文件若不匹配，脚本会停止。原始签名密钥仅由维护者保管。

## 日常打包和覆盖安装

维护者本机已验证的 0.1.0 仍保存在 `dist`。业务、界面和桌面组件改完后，在项目根目录用 PowerShell 7 执行下面的命令。

```powershell
./scripts/build-release.ps1
```

- 脚本运行单元测试、组装 release、使用原签名、校验成品并输出 `dist/PocketQuota-版本号-arm64.apk` 和校验文件。0.1.1 的 versionCode 为 2。成功发布后，[release.properties](release.properties) 自动递增补丁版本和 versionCode，已有同名包会保留。请一直沿用最新的版本记录。
- 用 `./scripts/build-release.ps1 -CheckOnly` 试签，产物只放在 `app/build/tmp`，不递增版本。Android 依赖缓存完整时可加 `-Offline`。仅在需要额外核对 DEX 和文件校验值时用 Python 3.11+ 运行 `python scripts/verify-apk.py`，可附加 APK 文件路径。
- 把新 APK 传到手机，直接点“更新”或“覆盖安装”。请保留已安装的应用和数据。不要卸载旧版，也不要用 debug APK 更新。
- Windows 下需要 JDK 17、Android SDK 36 和 Build Tools 36.0.0。脚本支持本机现有的 `local.properties` 和 SDK 旁的 `jdk-17`、`gradle-home` 目录。恢复到其他环境时设置 `ANDROID_HOME` 和 `JAVA_HOME`。日常打包无需安装 Rust、Cargo、CMake 或编译 Codex。

### 需要保留的文件

1. [当前清单](prebuilt/runtime.json) 锁定 `prebuilt/codex-0.148.0-insights/arm64-v8a` 下的 ARM64 引擎、原包名和证书指纹。0.1.1 因新增两个 JNI 方法更新了一次引擎。手机验证过的 0.1.0 引擎仍单独保存在维护者本机的 `prebuilt/codex-0.148.0/arm64-v8a`，其摘要在[旧清单](prebuilt/runtime-0.1.0.json)中。编译前和签名后都会校验库文件，清理 Gradle 构建输出不会删除它。后续业务更新直接用当前清单。
2. 原签名文件位于 `%USERPROFILE%\.android\PocketQuotaTest\`，包括 `test.p12` 和 `keystore.dpapi`。签名密码受 Windows DPAPI 保护，依赖当前 Windows 用户配置。请保留该用户配置，换机或重装系统前单独安排安全迁移。源码与引擎备份均不含密钥。缺少密钥、证书或包名不匹配时脚本会停止。
3. 如需更换 Rust 库，先按文末说明生成候选库，单独验证接口兼容性。通过后再放入新的版本目录并更新清单中的库路径、源码版本及库摘要，保留原包名、签名指纹和历史版本文件。

## 在手机测试

1. 将 [PocketQuota-0.1.1-arm64.apk](https://github.com/SunTaiBai/codexUsage/releases/download/v0.1.1/PocketQuota-0.1.1-arm64.apk) 传到手机，使用系统安装器打开，原用户选“更新”。应用不需要 Root、电脑常开或单独的服务器。
2. 仍处于登录状态时直接打开「概览」刷新。首次登录选择“使用 ChatGPT 登录”，在手机浏览器的 `auth.openai.com` 页面完成授权。只输入自己刚刚发起的设备码。若设备码选项被禁用，检查 ChatGPT 的安全设置或工作区权限。“体验 Pro 和 Plus 示例”仅用于预览，不会写入用量缓存或桌面组件。
3. 返回应用并刷新，对照同一账户、同一工作区的 ChatGPT“设置 → 用量”。只看到每周一项也可能是正常情况。默认组名为“账户额度”，确认官方页面显示共享后，可在“共享额度标识”改名。5 小时和每周是计量周期，不能用来判断两个产品分别剩多少。
4. 打开“组件”，在“推荐 / 额度 / 统计 / 更多”中点预览，选尺寸和外观，点“完成”并在桌面确认。也可长按桌面空白处，在“小组件 / 插件”中搜索“额度小窗”。点已添加的卡片可编辑，右上角可刷新。双周期在宽度允许时支持拖动排序，窄版优先显示一个周期。
5. 可选每 15 分钟、30 分钟或仅手动。系统省电可能延迟执行。若锁屏后长时间不更新，检查应用耗电管理和后台联网权限。若使用按应用配置的网络连接，请确认浏览器及“额度小窗”都能访问所需服务。
6. 提醒默认关闭，启用后会在所选默认组任一有效窗口首次低于 20% 时通知。Android 13 及以上需允许通知。退出登录会清除本机凭据、用量缓存和提醒设置。

### 建议核对

- 首次登录、手动刷新和退出后重新登录是否正常。遇到错误可记录中文提示、错误代号、机型、系统版本及发生时间。请勿发送设备码、令牌、账号信息或登录页截图。
- 小组件能否绑定、缩放，亮色和暗色下是否能读清数值，点击刷新后时间是否变化。若桌面没有对应周期，请在应用内核对所有分组。
- 检查断网、重启后首次解锁、锁屏过夜和下一次实际重置。上次读数不会自动变成 100%，需要服务返回新的快照。

## 工程说明

源码位于 `app`、`native`、`scripts` 和 `third_party`。[最初调研](Android-Quota-Widget.md)记录选型依据。测试版沿用 Usage Ring 的 Rust 进程内客户端、Android 适配补丁与证书验证器，重新实现了中文 Activity、RemoteViews 小组件和 WorkManager 调度。账户访问通过八个封闭的 JNI 方法进行。除登录和额度读取外，`readUsage` 调用 `account/usage/read` 获取汇总及日数据，`readModels` 调用 `model/list` 获取名称及推理等级。模型列表自动更新间隔为 24 小时，点手动刷新时也会查询。服务状态单独从 [OpenAI 公开状态页](https://status.openai.com/api/v2/summary.json) 汇总，不带账户凭据，可在设置关闭。系统可能推迟倒计时重绘和后台联网。

Android Keystore 包装随机数据密钥，Rust 在认证存储读写层对登录资料做 AES-GCM 加解密。统计缓存保存在应用私有区，桌面数字对能看到桌面的人可见。设备码只在主动点选复制时进入系统剪贴板。退出登录清除本机凭据、各类账户缓存和组件配置。

- 上游 Usage Ring 固定于 `3020a6a09efd16e019bc2a33d9dee370b58a1e28`，Codex 固定于 `3ba0f711642a888aec92a611a3f3b2211157ff89`。保留 [Usage Ring 声明](third_party/UsageRing-NOTICE)、[许可证](third_party/UsageRing-LICENSE) 和各依赖的来源说明。此版本独立测试签名，不是上游签发的发行包。
- `scripts/prepare_native.py` 在 `.local/engine` 生成隔离的构建副本，应用移植补丁并替换凭据文件的明文读写，保留原始 checkout。生成的原生入口为 `.local/native/Cargo.toml`。直接使用上游 `native/Cargo.toml` 不会应用上述改动。
- `scripts/localize_age.py` 针对 GNU Windows 编译器加载本地化过程宏时的崩溃，改用同一 Fluent 库的运行时字符串查询，仅改 `age` 副本的 `src/i18n.rs`。
- `scripts/expand_sql.py` 为同一主机的 SQLx 宏加载问题生成显式 SQLite 行映射，并按原文件顺序和 SQLx 的构造器嵌入迁移。账户小组件本身不创建对话或执行 SQL 迁移。
- Android 14 模拟器的 ARM64 转译环境在 JNI 读数组长度和调用类加载器时出现异常。此版在库加载时初始化 JavaVM，向 Rust 传入应用的 Context 与 ClassLoader，由 `rustls-platform-verifier` 通过 `init_with_refs` 使用 Android 的系统信任链。32 字节的本地存储密钥按大端顺序拆为四个 64 位参数，独立于 JSON 请求。登录令牌保留在 Rust 层。
- 调试包使用独立的 `cn.usage.pocket.dev`，默认不带 ARM64 账户引擎。用 `-PcheckArmEngine` 可让调试包带上当前引擎。交付给手机的安装包来自 release 变体，打包前要求存在原生库。签名密钥仅由本机用户持有，保存在用户目录下的 `.android/PocketQuotaTest`，不在源码或 APK 内。保留同一密钥才能覆盖更新。

### 回归测试

下面的设备测试只在专用 Android 测试模拟器上运行。用 `adb -s` 指定设备，示例中的端口按实际情况调整。第二次运行使用临时目录检查未登录的引擎，不需要账号。

```powershell
./gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest -PcheckArmEngine
adb -s emulator-5584 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5584 install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s emulator-5584 shell am instrument -w cn.usage.pocket.dev.test/cn.usage.pocket.PocketChecks
adb -s emulator-5584 shell am instrument -w -e arm true cn.usage.pocket.dev.test/cn.usage.pocket.PocketChecks
```

### 仅在更新 Rust 引擎时使用

需要 JDK 17、Android SDK 36、Build Tools 36.0.0、NDK 28.2.13676358、CMake 3.22.1、Python 3.12、Git、PowerShell 7、Rust 1.95.0（GNU Windows，安装 aarch64-linux-android 标准库）。使用可执行上述工具的终端，并设置 ANDROID_HOME 与 JAVA_HOME。初次原生构建须获取依赖，建议在内存较紧张时关闭模拟器并降低并发。

```powershell
./scripts/build-native.ps1 -Jobs 2
```

如果已完成 ARM64 原生构建，可用 `./scripts/build-native.ps1 -StageOnly` 重新剥离符号并核对 JNI 导出。结果写入 `.local/jni`，不会更新已保存的引擎。打包脚本不会自动上传文件，也不需要输入 ChatGPT 凭据。
