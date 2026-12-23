# 额度小窗 0.1.1 · Android 界面验收

**final result** `passed`

本次验收对象为中文原生 Android 应用和桌面小组件。对照三张已选效果图，修正后没有待处理的 P0、P1、P2 视觉问题。验收数据为模拟器示例，不能用于核对个人账户读数。

## 检查结果与改动记录

| 优先级 | 位置及影响 | 改动 | 修正前后证据 |
| --- | --- | --- | --- |
| P1 已解决 | 大字刻度的数字宽度取整后可能截断百分号，影响读数 | 在 Art.kt 中再次测量缩放后的字形并预留边距，检查 38%、76% 和小尺寸 | [窄组件](dist/preview-0.1.1/review-history/tiles-plus-226.png) · [双周期大卡](dist/preview-0.1.1/review-history/tiles-plus-354.png) |
| P2 已解决 | 首页及综合看板主数值过细，难以快速分辨层级 | 给 Nunito 可变字体指定字重，调整大数、标签和底部时间间距 | [首页初稿](dist/preview-0.1.1/review-history/qa1-home.png) · [第二轮](dist/preview-0.1.1/review-history/qa2-home.png) · [终稿](dist/preview-0.1.1/compare-home.png) · [看板初稿](dist/preview-0.1.1/review-history/qa1-summary.png) · [看板终稿](dist/preview-0.1.1/compare-dashboard.png) |
| P2 已解决 | 使用足迹中火焰和连续天数分离，今日数值未显示单位 | 按实际可用宽度布局火焰、数字和图例，调整色阶并补齐宽版 Token 单位 | [初稿](dist/preview-0.1.1/review-history/qa1-heat.png) · [终稿](dist/preview-0.1.1/compare-heatmap.png) |
| P2 已解决 | 已缩放组件的编辑预览仍沿用模板宽高，系统确认框也可能纵向拉伸 | 编辑已有卡片时读取桌面实际宽高，新建预览等比缩放。高卡展开近 7 天图表，窄卡优先显示主周期 | [缩窄](dist/preview-0.1.1/review-history/editor-actual.png) · [高卡](dist/preview-0.1.1/dashboard-expanded.png) · [原确认框](dist/preview-0.1.1/review-history/focus-edit.png) · [修正后](dist/preview-0.1.1/review-history/final-preview-flow.png) |

## 整体与局部对照

对比图左侧是参考图，右侧是 Android 应用截图。原图中的日期、用量和预览壁纸均为演示，图表按样例数据实时排版。

| 页面 | 参考文件及像素 | 实测全屏 | 局部对照 |
| --- | --- | --- | --- |
| Pro 概览 | `参考图` 852×1846 | [概览](dist/preview-0.1.1/overview.png) | [主环、重置、趋势、使用记录与底部导航](dist/preview-0.1.1/compare-home.png) |
| 综合看板 | `参考图` 1536×1024 | [5×3 编辑页](dist/preview-0.1.1/dashboard.png) | [环、数字、火焰、迷你图和倒计时](dist/preview-0.1.1/compare-dashboard.png) |
| 使用足迹 | `参考图` 1536×1024 | [编辑页](dist/preview-0.1.1/heatmap.png) | [月份、热力格、今日用量和色阶](dist/preview-0.1.1/compare-heatmap.png) |

- 在 Android 14 模拟器使用原生 Activity、Canvas 与桌面 RemoteViews。无浏览器或 CSS 视口。主要屏幕为 780×1810 px，320 dpi，按 2 px/dp 换算为 390×905 dp。去掉系统栏后的首页取 780×1670 px，两侧归一化到 390×844 px。组件对照取编辑页从 y=188 起的 780×514 px 区域，归一化为 525×348 px。原始实测全屏保留系统栏。
- [模拟器五列桌面截图](dist/preview-0.1.1/launcher.png)同时显示 5×2 热力图和 5×3 看板。核对卡片边距、明暗对比、圆环比例、底部单位和时间。尺寸不足时收起次要信息。[小屏深色](dist/preview-0.1.1/compact-dark.png)使用 640×1440 px、320 dpi 和 120% 字号，检查过期、空统计、多额度组与长文案。
- [应用深色与浅色桌面](dist/preview-0.1.1/review-history/mixed-theme.png)可独立工作。选中、开关和返回状态均有图形或文字标识。图标使用 Ionicons 矢量资源和原有仪表标志，预览壁纸独立于桌面。数字、图表、热力格与按钮均由应用绘制或布局。检查了换行、主次文字、色阶、分隔线、触控区域和图标对齐。

## 交互与安装复查

- [签名版 Pro / Plus 示例](dist/preview-0.1.1/release-check.png)可切换单环与双环，组件图库可打开编辑页。[选择 RGB、深色和不透明度](dist/preview-0.1.1/custom-color.png)后预览实时变化，示例模式阻止添加到真实桌面。切换或退出示例不发起账号登录。
- 独立调试包使用合成数据，已检查[双周期拖动排序及隐藏](dist/preview-0.1.1/plus-reordering.png)、单独保存组件、手动缩放、进入编辑页、[7 / 30 天切换和按日选择](dist/preview-0.1.1/trend.png)、[热力格选择、积分、模型、服务状态](dist/preview-0.1.1/details.png)和关闭状态查询。检查了无障碍描述与点击入口，未做完整读屏验收。
- 13 种组件 × 9 种宿主尺寸 × 4 种数据状态，共 468 次绘制检查。检查分配内存、透明圆角及非空中心，另对[小卡](dist/preview-0.1.1/review-history/tiles-pro-148.png)和[高卡](dist/preview-0.1.1/review-history/tiles-pro-348.png)等实际渲染逐组目测。20 项单元测试全部通过，Android Lint 为 0 错误、33 条警告。原生引擎通过未登录启动、请求校验、受限读取和关闭检查。
- 签名版 0.1.0 (1) 原地升级至 0.1.1 (2)。同一包名、同一签名证书、同一应用数据目录。系统组件编号 2 和 3 保留，点旧组件可打开新版。[旧组件仍在桌面](dist/preview-0.1.1/review-history/upgraded-widgets.png)中的上排两个卡片属于未登录的签名版，下方是独立调试包。Android 崩溃日志没有本次测试的应用崩溃记录。

## 剩余差异与验证范围

P3 · Android 中文系统字形、桌面边距和系统确认框随设备变化。Pro 概览的范围按钮保留可点的浅底。实际热力图与日期随数据变化。没有使用真实登录会话。ColorOS 实机的授权续期、账号统计可用性、桌面占格和锁屏刷新仍需在手机核对。
