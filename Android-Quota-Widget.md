# Android 桌面额度小组件开发方案

**核实日期 2026-12-21　·　按前次对话暂以 OPPO / ColorOS 为目标　·　交付阶段为技术调研**

**建议先做手机端只读验证，再决定小组件标题。** 已有 ARM64 安卓真机案例支持独立登录、查询和重启恢复。安装后手机直接访问 OpenAI 服务，无需电脑常开、自建中转服务或 Root。能否分别显示 ChatGPT 和 Codex，取决于账户实际计量方式和接口提供的分组。无法保证每个账户都有两个独立百分比。

本次核实覆盖官方文档、指定版本源码和离线协议样例。未访问个人账户，未调用需要登录的线上额度接口，未编译或安装 APK。下文的百分比均为模拟值。

## 1. 桌面应该显示什么

| 同一账户、同一工作区的证据 | 桌面展示 | 不能据此推断 |
| --- | --- | --- |
| 官方用量页明确共享，服务只返回周窗口 | ChatGPT 与 Codex 共享额度 · 每周剩余 76% | 另有一个 5 小时窗口 |
| 官方确认共享，服务返回 5 小时和每周两项 | 5 小时剩余 38% · 每周剩余 76%，各列重置时间 | 两个百分比分属两个产品，或可以取平均数 |
| 只有默认组，归属尚不明确 | 账户额度 · 数据来自 Codex。显示实际周期，提供“查看官方用量”入口 | ChatGPT 另有独立百分比，或一定共享 |
| 返回多个组 | 先按服务名称列出。仅当两组的产品含义都能核实时，分别标为 ChatGPT 和 Codex | 第二组必然属于 ChatGPT |
| 无有效窗口或权限不足 | 显示“暂未提供额度”或“需重新登录”，给出下一步 | 剩余为 0% 或 100% |

[OpenAI 共享额度说明](https://help.openai.com/en/articles/20001625-understanding-chatgpt-and-codex-shared-usage-limits)和[各套餐的适用范围](https://help.openai.com/en/articles/11369540-using-codex-with-your-chatgpt-plan)指出，已启用共享用量的 Plus 和适用的 Business Standard 同时受 5 小时与每周限制，Pro 和适用的 Business Premium 的共享额度仅按周限制。独立功能限制、另购积分和普通订阅额度应分开理解。剩余百分比不能折算为固定的消息数。

**关键源码证据**　[项目锁定的 Codex 客户端](https://github.com/openai/codex/blob/3ba0f711642a888aec92a611a3f3b2211157ff89/codex-rs/backend-client/src/client.rs#L535-L555)和[较新上游实现](https://github.com/openai/codex/blob/c97bbfb31ff9580524d3d2f6441fe7e51f94825f/codex-rs/backend-client/src/client.rs#L775-L792)都会给默认用量组填入 `codex`，额外组另行解析。故 `limitId = "codex"` 本身无法判断共享关系。即使两个数值偶然相同，也不能证明共享。首版默认显示“账户额度”，允许用户对照 ChatGPT 的“设置 → 用量”确认共享标识，换账户或工作区后清除该确认。

## 2. 接入方式与证据

| 路线 | 已核实的能力 | 取舍 |
| --- | --- | --- |
| **在 APK 内嵌 Codex App Server** | [官方协议](https://learn.chatgpt.com/docs/app-server)提供账户登录、额度读取和退出。[Usage Ring 的验证记录](https://github.com/yunhyok/codex-usage-ring-android/blob/3020a6a09efd16e019bc2a33d9dee370b58a1e28/docs/VALIDATION_STATUS.md)涵盖 Android API 36 ARM64 设备码登录、额度读取、离线恢复、重启及部分续期测试 | 推荐做个人自用原型。需要维护 Rust、JNI 和 Android 补丁。项目仍标记 `release_ready=false`，其测试无法代替目标 OPPO 机型验收 |
| 直接访问 HTTP 用量路径 | [上游客户端](https://github.com/openai/codex/blob/c97bbfb31ff9580524d3d2f6441fe7e51f94825f/codex-rs/backend-client/src/client/rate_limit_resets.rs#L69-L82)和[路径选择](https://github.com/openai/codex/blob/c97bbfb31ff9580524d3d2f6441fe7e51f94825f/codex-rs/backend-client/src/client/rate_limit_resets.rs#L127-L133)可核实 ChatGPT 后端使用 `GET https://chatgpt.com/backend-api/wham/usage`。[Codex Usage Android](https://github.com/guberm/Codex-Usage-Android) 和 [Codex Quota Widget](https://github.com/LoggeL/codex-quota-widget) 提供实现参考 | 内部路径，认证和响应结构可能变动。首版不直接调用，也不作为无提示降级途径 |
| 通用登录或 API 平台用量 | [Sign in with ChatGPT](https://developers.openai.com/siwc/quickstart)说明身份和获准的推理权限。[API 平台和订阅分别计费](https://help.openai.com/en/articles/9039756-managing-billing-for-chatgpt-and-the-api-platform) | 本次未找到可用通用登录权限或 API Key 查询个人订阅全部额度的公开 REST 接口。无需向用户索取 API Key |

在推荐方案中，App Server 是 APK 进程里的本地组件。`account/rateLimits/read` 是调用它的方法名，不能拼成 OpenAI 的 HTTPS 地址。内嵌方式沿用上游的网络客户端和认证逻辑，仍会受到上游服务变更影响。官方有协议文档，Android 移植和打包由项目自行负责。

## 3. 登录与只读查询

[官方认证文档](https://learn.chatgpt.com/docs/auth)将设备码登录列为测试阶段功能。个人账户可能需要先在安全设置允许设备码登录，组织账户可能需要管理员开放权限。手机系统浏览器与应用都要能正常访问官方服务。授权页只输入本次由自己发起的设备码，应用不接触密码或浏览器 Cookie。

| 顺序 | App Server 调用或事件 | 客户端处理 |
| --- | --- | --- |
| 1 | `initialize` → `initialized` | 每条新连接完成一次握手。[进程内客户端](https://github.com/openai/codex/blob/3ba0f711642a888aec92a611a3f3b2211157ff89/codex-rs/app-server-client/src/lib.rs)负责初始化，Kotlin 无需重复发送 |
| 2 | `account/read` | 检查 `account.type`。已有有效的 `chatgpt` 会话可直接读额度。普通检查用 `refreshToken=false` |
| 3 | `account/login/start` | 由用户点击发起。保留 `loginId`，校验返回的 HTTPS 官方登录地址，展示 `userCode`，用系统浏览器打开 `verificationUrl` |
| 4 | `account/login/completed`、`account/updated` | 关联本次 `loginId`，核实成功并等待会话就绪。返回前台本身不表示成功。取消或超时用 `account/login/cancel`，忽略迟到事件 |
| 5 | `account/rateLimits/read` | 首次登录完成、手动刷新和后台任务均走此读取。在线时可监听 `account/rateLimits/updated` 触发合并刷新，单组事件不能覆盖全部分组 |
| 6 | `account/logout` | 阻止新查询，作废进行中的结果，退出并清理本地凭据、缓存、提醒和任务，立即重绘所有组件 |

以上为协议能力。[上游账户处理逻辑](https://github.com/openai/codex/blob/c97bbfb31ff9580524d3d2f6441fe7e51f94825f/codex-rs/app-server/src/request_processors/account_processor.rs#L1241-L1268)对默认 Codex 后端要求有效的账户认证。示例工程的 JNI 仅开放少量专用方法，账户检查与取消应放在 Rust 登录控制逻辑中处理，避免给界面开放通用 RPC 通道。

只读功能不创建会话任务，不发模型请求，不消耗重置券，不触发购买或通知工作区管理员。`account/usage/read` 提供历史 Token 活动，无法代替剩余额度读取。方法与事件见[App Server 账户协议](https://learn.chatgpt.com/docs/app-server)。

### 协议样例

以下为握手后一次登录成功的消息节选。第一、二、五行由客户端发送，第三、四行由服务返回。实际交互要等待对应响应和账户就绪。一次性码为虚构占位符。

```jsonl
{"id":1,"method":"account/read","params":{"refreshToken":false}}
{"id":2,"method":"account/login/start","params":{"type":"chatgptDeviceCode"}}
{"id":2,"result":{"type":"chatgptDeviceCode","loginId":"demo-login","verificationUrl":"https://auth.openai.com/codex/device","userCode":"DEMO-ONLY"}}
{"method":"account/login/completed","params":{"loginId":"demo-login","success":true,"error":null}}
{"id":3,"method":"account/rateLimits/read"}
```

取消属于另一个分支，仅向仍在等待的登录请求发送。

```json
{"id":4,"method":"account/login/cancel","params":{"loginId":"demo-login"}}
```

下面是第 3 号查询的模拟响应。为突出字段关系，省略无关可选字段。第一组在两个视图里各出现一次，`example_extra` 是虚构的附加组。

```json
{
  "id": 3,
  "result": {
    "rateLimits": {
      "limitId": "codex",
      "primary": {"usedPercent": 62, "windowDurationMins": 300, "resetsAt": 1797840000},
      "secondary": {"usedPercent": 24, "windowDurationMins": 10080, "resetsAt": 1798137000}
    },
    "rateLimitsByLimitId": {
      "codex": {
        "limitId": "codex",
        "primary": {"usedPercent": 62, "windowDurationMins": 300, "resetsAt": 1797840000},
        "secondary": {"usedPercent": 24, "windowDurationMins": 10080, "resetsAt": 1798137000}
      },
      "example_extra": {
        "limitId": "example_extra",
        "limitName": "附加额度示例",
        "primary": {"usedPercent": 10, "windowDurationMins": 60, "resetsAt": null}
      }
    }
  }
}
```

**预期结果**　以北京时间 2026-12-21 14:30 为查询时刻，组件显示 5 小时剩余 **38%**，当天 16:00 重置。每周剩余 **76%**，12 月 25 日 02:30 重置（还有 3 天 12 小时）。详情另列附加额度 **90%**，重置时间未知。合计两组、三个窗口。

## 4. 解析、缓存与提示规则

1. **先取完整分组。** 优先使用非空的 `rateLimitsByLimitId`，为空或缺失才回退到 `rateLimits`。按组键保留身份，优先显示 `limitName`。不重复合并兼容视图，不依赖字典顺序。同一组的 `primary` 和 `secondary` 均可为空。
2. **用时长命名。** `windowDurationMins` 的单位是分钟。300 显示“5 小时”，10080 显示“每周”，其他正数按实际时长显示，缺失显示“周期未知”。保留原始窗口位置作为区分键。若只有一个周窗口，即使它在 `primary` 也只显示每周。
3. **只计算有效值。** `usedPercent` 为 0–100 的整数时，剩余百分比为 `100 - usedPercent`。缺失、类型不符或越界时该窗口显示“—”，保留其余有效窗口。`resetsAt` 为 Unix 秒，转本地时间只换算一次。未知时间不猜日期，越过重置点标为“待更新”，重新查询后才报告新余额。
4. **区分余额和可用状态。** `credits`、`rateLimitResetCredits` 分别表示积分信息和重置权益，均不参与百分比计算。尊重 `rateLimitReachedType`、`spendControlReached` 和可用时的 `ordinaryUsageAllowed`。即使周余额大于零，另一窗口用尽时也要注明限制。未知状态不承诺可以继续使用。
5. **隔离账户。** 单账户起步。用本地登录代次隔离缓存，切换账号或工作区前清空旧数据并作废旧请求。新版本若返回 `accountId`，只在能取得同类标识时校验匹配，不与用户 ID 混用。只有成功响应才能推进“最后更新”。将错误发生时间和最后成功时间分别保存。

**版本差异**　[Usage Ring 的依赖](https://github.com/yunhyok/codex-usage-ring-android/blob/3020a6a09efd16e019bc2a33d9dee370b58a1e28/native/Cargo.toml#L22-L55)锁定 Codex `3ba0f71`，并包含本地补丁。其[返回类型](https://github.com/openai/codex/blob/3ba0f711642a888aec92a611a3f3b2211157ff89/codex-rs/app-server-protocol/schema/typescript/v2/GetAccountRateLimitsResponse.ts)已有多组额度，但缺少[上游对照版 `c97bbfb` 的返回类型](https://github.com/openai/codex/blob/c97bbfb31ff9580524d3d2f6441fe7e51f94825f/codex-rs/app-server-protocol/schema/typescript/v2/GetAccountRateLimitsResponse.ts)中的 `ordinaryUsageAllowed` 和 `accountId`。首版用无参数查询。升级后若[对应参数定义](https://github.com/openai/codex/blob/c97bbfb31ff9580524d3d2f6441fe7e51f94825f/codex-rs/app-server-protocol/schema/typescript/v2/GetAccountRateLimitsParams.ts)支持，可在后台查询传 `excludeResetCreditDetails=true`，省去额外的重置权益明细请求。不要把新字段设为旧版本必填项。

## 5. 推荐改造路径

按 [Usage Ring `3020a6a`](https://github.com/yunhyok/codex-usage-ring-android/blob/3020a6a09efd16e019bc2a33d9dee370b58a1e28/README.md) 评估，优先复用 Kotlin、Compose、Glance、WorkManager 和进程内 Rust 客户端。[原工程配置](https://github.com/yunhyok/codex-usage-ring-android/blob/3020a6a09efd16e019bc2a33d9dee370b58a1e28/app/build.gradle.kts#L12-L40)的最低系统版本为 Android 10（API 29），原生变体只打包 `arm64-v8a`，编译和目标 SDK 为 36，NDK 为 `28.2.13676358`。这些是选用该工程的条件。开始移植前核对目标机系统与 ABI。

| 改动位置 | 现状与拟改动 |
| --- | --- |
| [runtime.rs](https://github.com/yunhyok/codex-usage-ring-android/blob/3020a6a09efd16e019bc2a33d9dee370b58a1e28/native/src/runtime.rs#L270-L305) | 读取后只传递 `response.rate_limits`，会丢失附加组。改为提取多组快照，在 Rust 层过滤无关字段，保留认证续期状态。登录、刷新和退出串行化 |
| [boundary.rs](https://github.com/yunhyok/codex-usage-ring-android/blob/3020a6a09efd16e019bc2a33d9dee370b58a1e28/native/src/boundary.rs#L232-L275) 与 [NativeCodexBridge.kt](https://github.com/yunhyok/codex-usage-ring-android/blob/3020a6a09efd16e019bc2a33d9dee370b58a1e28/app/src/main/java/io/github/yunhyok/usagering/data/NativeCodexBridge.kt) | 现有结构仅留 5 小时和 7 天字段。改为带版本号的组列表，每组保存标识、名称、限制状态和窗口列表。两端统一时间单位，对旧缓存做迁移或清除 |
| [AppGraph.kt](https://github.com/yunhyok/codex-usage-ring-android/blob/3020a6a09efd16e019bc2a33d9dee370b58a1e28/app/src/main/java/io/github/yunhyok/usagering/app/AppGraph.kt) 与 [UsageRepository.kt](https://github.com/yunhyok/codex-usage-ring-android/blob/3020a6a09efd16e019bc2a33d9dee370b58a1e28/app/src/main/java/io/github/yunhyok/usagering/data/UsageRepository.kt) | 保留模拟和真实数据源分离。缓存最近一次有效快照及时间，首次无数据明确显示登录或待刷新。合并同时到达的手动与后台请求 |
| [UsageRingWidget.kt](https://github.com/yunhyok/codex-usage-ring-android/blob/3020a6a09efd16e019bc2a33d9dee370b58a1e28/app/src/main/java/io/github/yunhyok/usagering/widget/UsageRingWidget.kt) | 沿用 [Glance](https://developer.android.com/develop/ui/compose/glance/glance-app-widget) 生成 RemoteViews，按启动器分配的实际尺寸布局。多个组件共用快照，按实例保存所选组 |
| [UsageWorkScheduler.kt](https://github.com/yunhyok/codex-usage-ring-android/blob/3020a6a09efd16e019bc2a33d9dee370b58a1e28/app/src/main/java/io/github/yunhyok/usagering/worker/UsageWorkScheduler.kt) 与 [UsageRefreshWorker.kt](https://github.com/yunhyok/codex-usage-ring-android/blob/3020a6a09efd16e019bc2a33d9dee370b58a1e28/app/src/main/java/io/github/yunhyok/usagering/worker/UsageRefreshWorker.kt) | 原工程使用串联的一次性作业。首版改成一个具备联网约束的唯一周期作业，移除原任务的接续逻辑和旧链，另设合并点击的手动刷新作业 |

### 凭据保护与权限

- [当前运行配置](https://github.com/yunhyok/codex-usage-ring-android/blob/3020a6a09efd16e019bc2a33d9dee370b58a1e28/native/src/runtime.rs#L745-L750)指定 `file`。[锁定版存储实现](https://github.com/openai/codex/blob/3ba0f711642a888aec92a611a3f3b2211157ff89/codex-rs/login/src/auth/storage.rs#L163-L222)会将认证对象序列化为 `auth.json`。应用私有目录和禁用备份有帮助，仍需处理明文凭据。
- 建议在锁定版 [AuthStorageBackend 创建处](https://github.com/openai/codex/blob/3ba0f711642a888aec92a611a3f3b2211157ff89/codex-rs/login/src/auth/storage.rs#L498-L524)接入 Android 专用存储，覆盖登录、读取、续期写回与删除。由 [Android Keystore](https://developer.android.com/privacy-and-security/keystore)保护不可导出密钥，加密后的认证数据原子写入 [noBackupFilesDir](https://developer.android.com/identity/data/autobackup)。密钥不可用时要求重新登录，禁止回退明文。调试和发布日志均不记录令牌、验证码、原始登录响应或邮箱。
- 登录仅由用户从前台发起。保留[短时登录服务](https://github.com/yunhyok/codex-usage-ring-android/blob/3020a6a09efd16e019bc2a33d9dee370b58a1e28/app/src/main/java/io/github/yunhyok/usagering/data/LoginPollingService.kt)时遵守[后台启动限制](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)，成功、取消、超时即停止。进程被杀后先检查已有会话，未成功再重新授权。
- 限定为账户操作，禁用模型调用、命令执行、插件、MCP 和无关遥测，不向局域网开放端口。使用独立包名和密钥。复用源码时保留[许可证](https://github.com/yunhyok/codex-usage-ring-android/blob/3020a6a09efd16e019bc2a33d9dee370b58a1e28/LICENSE)和[署名说明](https://github.com/yunhyok/codex-usage-ring-android/blob/3020a6a09efd16e019bc2a33d9dee370b58a1e28/NOTICE)，不以官方客户端名义发布。

### 小组件与后台行为

| 场景 | 建议行为 |
| --- | --- |
| 2×2 / 4×2 | 小版突出用户所选组和周期，若另一周期已耗尽需同时提示。大版展示同组两个周期、进度、重置时刻和上次成功时间。点卡片进入中文详情，点刷新单独查询，跟随系统深浅色 |
| 自动刷新 | 默认 30 分钟，可选 15 分钟或仅手动。`updatePeriodMillis=0` 避免双重调度。[系统小组件定时更新](https://developer.android.com/develop/ui/views/appwidgets/advanced)最短 30 分钟，[WorkManager 周期任务](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)最短 15 分钟，系统省电可推迟。依靠[持久任务](https://developer.android.com/develop/background-work/background-tasks/persistent)在重启后恢复，应用启动时核对任务 |
| 倒计时与过期 | 桌面优先显示绝对重置时刻，详情页本地计算倒计时。自动刷新超过两个周期未成功时标“数据可能已过期”。仅手动模式始终标注快照日期和时间。不通过每分钟联网维持倒计时 |
| 断网、超时、服务异常 | 保留上次成功值并显示时间和失败状态，按指数退避。遇 429 尊重服务端等待时间，避免反复点击绕过等待。过了重置时刻的值不能作为当前值 |
| 认证或权限错误 | 401 由客户端尝试受控续期，确认失效后停止轮询并提示登录。403 提示检查账户、工作区或访问权限。无法确认账户身份时隐藏旧值 |
| 低额度提醒 | 用户主动开启后，指定窗口首次低于 20% 时通知一次，按登录代次、组、窗口和重置周期去重。重置时间未知时等正常值恢复后再允许提醒。过期数据不提醒。[Android 13 及以上通知权限](https://developer.android.com/develop/ui/compose/notifications/notification-permission)被拒绝时保留桌面提示 |

## 6. 验证结果与开发顺序

**本次离线验证已通过。** 分别使用[锁定版本的 JSON Schema](https://github.com/openai/codex/tree/3ba0f711642a888aec92a611a3f3b2211157ff89/codex-rs/app-server-protocol/schema/json/v2)和[上游对照版本的 JSON Schema](https://github.com/openai/codex/tree/c97bbfb31ff9580524d3d2f6441fe7e51f94825f/codex-rs/app-server-protocol/schema/json/v2)，按 Draft 7 校验第 3 节的参数与结果对象。未包含 JSON-RPC 外层、网络授权、真实返回值或设备运行测试。

| 检查内容 | 锁定版 3ba0f71 | 对照版 c97bbfb |
| --- | --- | --- |
| 账户读取参数、设备码登录参数、登录结果、完成通知、取消参数、[额度结果](https://github.com/openai/codex/blob/3ba0f711642a888aec92a611a3f3b2211157ff89/codex-rs/app-server-protocol/schema/json/v2/GetAccountRateLimitsResponse.json) | 6/6 通过 | [6/6 通过](https://github.com/openai/codex/blob/c97bbfb31ff9580524d3d2f6441fe7e51f94825f/codex-rs/app-server-protocol/schema/json/v2/GetAccountRateLimitsResponse.json) |
| 未知登录类型、窗口缺失 `usedPercent` | 2/2 被拒绝 | 2/2 被拒绝 |

**后续开发按以下顺序验收。** 首先验证凭据保护和真实数据是否满足需求，再投入完整桌面布局开发。

| 阶段 | 操作 | 通过标准与失败处理 |
| --- | --- | --- |
| 1 · 无账户测试 | 模拟单周、双窗口、附加组、缺失时长、越界百分比、旧缓存和换号期间迟到的响应 | 与第 3 节预期一致，未知数据不误报，旧账户数据不会重新出现。确认没有明文登录文件或敏感日志后进入真机测试 |
| 2 · 手机独立授权 | 在目标 OPPO 上断开电脑，以移动网络或 Wi-Fi 从应用打开浏览器，分别测试取消、过期、成功、退出和重新登录 | 回到应用可读取额度。若设备码功能被禁用，明确提示检查账户设置，保留打开官方用量页的入口 |
| 3 · 额度对账 | 同一时间、同一工作区，对照 ChatGPT“设置 → 用量”，记录组名、周期、剩余值和重置时刻。正常使用后再次比较，并跨一次重置复核 | 排除刷新延迟、时区和取整差异。共享证据不足时保留“账户额度”。若仍缺少独立 ChatGPT 数据，明确显示未提供，停止开发推算逻辑 |
| 4 · 桌面和后台 | 绑定两种布局，切换深浅色、调大字体、锁屏、开省电、切换网络、重启并首次解锁，持续观察至少 24 小时 | 记录实际刷新间隔和耗电，手动刷新可恢复，多个实例不重复请求。系统延迟时能看到数据时间。若使用分应用网络配置，同时检查 APK 与浏览器的连通性 |
| 5 · 长期运行 | 等待一次自然令牌续期，测试账户撤销、密钥失效、退出、重装和通知拒绝 | 续期后仍能读数，失败时能重新授权。退出立即清除组件、通知与缓存。以目标安装包的结果为准，不能沿用他人测试记录 |

**首版范围**　中文单账户、手机登录退出、动态周期、两种桌面尺寸、手动与周期刷新、重置时刻和可选低额度提醒。暂不加入积分购买、自动消耗重置权益、常驻通知或多账户聚合。
