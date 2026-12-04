# Changelog

## 版本一览

| 版本 | tag | 一行改动 | 提交 |
| --- | --- | --- | --- |
| `0.4.7-ws.1` | `0.4.7-ws.1` | fork 构建入口与版本规则；QuickJS 2026-06-04、Yoga 3.2.1 落地 | `bd8e344f` |
| `0.4.7-ws.2` | `0.4.7-ws.2` | `Image.tint` 下沉到 Hummer，普通与圆角路径同时生效 | `facdb5b0` |
| `0.4.7-ws.3` | `0.4.7-ws.3` | `HummerContext` 增加资源根/基路径 API，页面相对图片有正式入口 | `c0bfadc7` |
| `0.4.7-ws.4` | `0.4.7-ws.4` | 默认 HTTP 适配器改用正常 TLS 校验，删除 accept-all | `cdb2181e` |
| `0.4.7-ws.5` | `0.4.7-ws.5` | JNI 暴露引擎中断与内存上限接口 | `de1292c0` |
| `0.4.7-ws.6` | `0.4.7-ws.6` | QuickJS 中断快路径：请求在下一个检查点生效 | 见下 |
| `0.4.7-ws.7` | `0.4.7-ws.7` | Text 增加 `lineHeight`（相邻两行基线的距离），字号变化后保持 | 见下 |

长期发布分支为 `ws`；`t53/*` 是历史分支，已归档，内容都在 `ws`。

## 0.4.7-ws.7（2026-12-05，tag `0.4.7-ws.7`）

- 上游基线：`didi/Hummer` `ba0d5be2`（0.4.7）。
- 改动：`Text` 增加样式 `lineHeight`（`@JsAttribute` 与 `setStyle` 两处）。取值是数字，
  单位与 `fontSize` 相同（样式里的数字按 dp→px 转换），语义是相邻两行基线的距离。
  Android 9（API 28）及以上调用 `TextView.setLineHeight(px)`；Android 8 用
  `setLineSpacing(行高 − 字体高度, 1f)` 补差值（与 `setLineHeight` 内部相同）。
  字号变化后按记下的行高重新设置（先设行高再改字号、反过来，结果一致）。
  `lineSpacingMulti` 仍按倍数；写了它之后不再按 `lineHeight` 覆盖。`letterSpacing`
  保持不变，单位是 em（`TextView.setLetterSpacing` 的语义）。
- 测试：`hummer-component` 增加 JVM 单元测试 `TextLineHeightTest`（差值换算），
  组件没有现成的设备测试入口；真实绘制由宿主的页面设备验收覆盖。
- Java/JNI/QuickJS 不变，发布物版本均为 `0.4.7-ws.7`。

## 0.4.7-ws.6（2026-12-03，tag `0.4.7-ws.6`）

- 上游基线：`didi/Hummer` `ba0d5be2`（0.4.7）。
- 改动：只换 QuickJS 压缩包，Java/JNI 接口不变。QuickJS fork 在 `JSRuntime`
  增加中断请求标志，`js_poll_interrupts` 每次检查先做一次 relaxed 原子读；
  `NAPIRequestInterrupt` 同时置位该标志，`NAPIClearInterrupt` 与中断回调清除。
  每轮检查点少、轮内长时间停在原生内建（如大数组 `fill`）的脚本，不再等
  `interrupt_counter` 的 10000 次轮询，请求在下一个检查点就停。
- QuickJS：OrangeLab 2.1.8 桥 + QuickJS 2026-06-04（`3d5e064`）加上述 fork 补丁
  （`hummer-virtual-js-engine` 分支 `t58/interrupt` 的 `patches/quickjs/`，子模块仍是上游 `3d5e064`）；四 ABI 仍导出 60 个
  `NAPI*`/`napi_*`，无 `JS_*`；压缩包 SHA256 `789bdcc3…`。
- 构建参数：JDK 11 / Gradle 6.7.1 / AGP 4.2.2 / NDK 28.2 / CMake 3.22.1。

## 0.4.7-ws.5（2026-12-02，tag `0.4.7-ws.5`）

- 上游基线：`didi/Hummer` `ba0d5be2`（0.4.7）。
- fork 提交：`de1292c0`。
- 改动：`JSEngine.cpp` / `JSEngine.java` 暴露 T58 的中断与内存上限接口：
  `runtimeHandle()`（JS 线程取当前 runtime 句柄）、`requestInterrupt(long)` /
  `clearInterrupt(long)`（任意线程）、`setMemoryLimit(long)`（JS 线程，负数或超出
  `size_t` 表示不限制）、`queryAndClearMemoryLimitExceeded()`（JS 线程）。
  JNI 维护有效 runtime 句柄集合，`ctxCount` 归零时先摘除句柄再释放 runtime，
  晚到的请求直接丢弃。
- QuickJS：OrangeLab 2.1.8 桥 + QuickJS 2026-06-04（`3d5e064`）；`libqjs.so`
  新增 `NAPISetRuntimeMemoryLimit`、`NAPIRequestInterrupt`、`NAPIClearInterrupt`、
  `NAPIQueryAndClearMemoryLimitExceeded`，四 ABI 共导出 60 个 `NAPI*`/`napi_*`，
  无 `JS_*`；压缩包 SHA256 `4a62b82a…`。
- 构建：`fetch_napi_qjs_libs.gradle` 对本地 file URL 把源压缩包作为输入，
  源包更新后不再复用旧缓存；JDK 11 / Gradle 6.7.1 / AGP 4.2.2 / NDK 28.2 /
  CMake 3.22.1。

## 0.4.7-ws.4（2026-11-30，tag `0.4.7-ws.4`）

- 上游基线：`didi/Hummer` `ba0d5be2`（0.4.7）。
- fork 提交：`cdb2181e`。
- 改动：`DefaultHttpAdapter` 去掉
  `FakeX509TrustManager.allowAllSSL()`，改用 OkHttp 默认 TLS（校验证书链与主机名）；
  删除 `FakeX509TrustManager`。
- QuickJS / Yoga：同 ws.1；发布物版本均为 `0.4.7-ws.4`。

## 0.4.7-ws.3（2026-11-30，tag `0.4.7-ws.3`）

- 上游基线：`didi/Hummer` `ba0d5be2`（0.4.7）。
- fork 提交：`c0bfadc7`。
- 改动：`HummerContext` 增加资源根/基路径 API；`ImageRenderUtil`、`YogaDrawableUtil`、
  `CanvasView` 的本地图片解析走同一基路径，宿主不再靠改 `jsSourcePath` 猜目录。
- QuickJS / Yoga：同 ws.1；发布物版本均为 `0.4.7-ws.3`。

## 0.4.7-ws.2（2026-11-30，tag `0.4.7-ws.2`）

- 上游基线：`didi/Hummer` `ba0d5be2`（0.4.7）。
- fork 提交：`facdb5b0`。
- 改动：`RoundedImageView` 增加 `setTintColor`/`clearTint`，同时设置
  `ImageView.colorFilter` 与圆角/圆形路径的 `mBitmapPaint.colorFilter`；
  `Image` 支持 `tint` 属性与 `style = { tint }`。
- QuickJS / Yoga：同 ws.1；发布物版本均为 `0.4.7-ws.2`。

## 0.4.7-ws.1（2026-11-30，tag `0.4.7-ws.1`）

- 上游基线：`didi/Hummer` `ba0d5be2`（0.4.7）。
- fork 提交：`bd8e344f`（构建入口与版本规则）、`44ce7f59`（Yoga 3.2.1）、
  `01eafff8`（qjs 2.1.8 暂缓说明）、`ad654d51`（NDK r28）、
  `b6c23c39`（排除 demo）、`efeb01d5`（移除 bintray）。
- QuickJS：`Hummer-Virtual-JS-Engine` 2.1.8 的 N-API 桥 + QuickJS 2026-06-04
  （commit `3d5e064e9dd67c70f7962836505a7fa067bf0a4e`）；四 ABI `libqjs.so` 由
  `tools/build-qjs-cli.sh` 构建，arm64/x86_64 16 KB。
- Yoga：`com.facebook.yoga:yoga:3.2.1` 官方 AAR；Android View 壳由
  `android/yoga-android-shim` 提供（源码来自 `facebook/yoga` `v1.19.0`，MIT）。
- 构建：NDK `28.2.13676358`；`libqjs.so`/`libyoga.so` 的 4 个 `PT_LOAD`
  `p_align=0x4000`；AGP 4.2.2、Gradle 6.7.1、JDK 11。
- 发布物：`hummer-core`、`hummer-sdk`、`hummer-component`、`hummer`、
  `yoga-android-shim`，版本均为 `0.4.7-ws.1`。
