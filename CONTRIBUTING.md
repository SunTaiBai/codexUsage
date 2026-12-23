# 额度小窗开发与发布

默认分支为 `main`。新功能使用 `feat/简短名称`，修复使用 `fix/简短名称`。首次克隆后，确认 `python` 指向 Python 3，再在项目根目录启用提交检查，仅影响本仓库。

```sh
git config --local core.hooksPath .githooks
```

## 提交信息

标题格式为 `类型(范围): 摘要`，使用英文冒号和一个空格。范围可省略，填入时用小写英文或数字开头，可含 `._/-`。摘要优先用中文说明具体变化。每次提交只解决一件事。破坏兼容性时在冒号前加 `!`，正文写明迁移方式。保留 Git 自动生成的合并和回退标题。

| 用途 | 类型 | 示例 |
| --- | --- | --- |
| 功能、修复、性能 | feat、fix、perf | `feat(widget): 支持五列桌面看板` |
| 重构、格式、测试 | refactor、style、test | `test(quota): 覆盖单周期额度返回` |
| 文档、构建、持续集成 | docs、build、ci | `build(android): 校验 ARM64 引擎摘要` |
| 维护、回退、发布 | chore、revert、release | `release(android): 发布 v0.1.1` |

## 发布前检查

1. 检查 `git diff --cached`，排除本机路径、密钥、登录数据、真实账户截图和构建产物。提交前运行 `./gradlew.bat :app:testDebugUnitTest :app:lintDebug`。
2. 沿用原签名运行 `./scripts/build-release.ps1`。脚本成功后会把 `release.properties` 推进到下一版。标签必须使用已签名 APK 的实际版本，不能使用更新后的版本号。
3. 更新说明与下载地址，校验 `python scripts/verify-apk.py`，在发布提交创建 `v主版本.次版本.补丁版本` 标签。GitHub Release 附上 ARM64 APK 和同名 `.sha256`，已发布的标签和附件不覆盖。
