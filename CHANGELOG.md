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
| `0.4.7-ws.8` | `0.4.7-ws.8` | 原生 ES 模块加载：JNI 暴露 `evaluateModule` 等，QuickJS 新增四个模块加载导出 | `cb772cc1` |
| `0.4.7-ws.9` | `0.4.7-ws.9` | **E10 实验构件**：QuickJS 原生 JSX 与拒绝顶层 await；不作稳定发布 | 见下 |

长期发布分支为 `ws`；`t53/*` 是历史分支，已归档，内容都在 `ws`。

## 0.4.7-ws.9（2026-12-11 更新，本地 tag `0.4.7-ws.9`，未推送；**E10 实验构件**）

- **这不是稳定发布**：只用于 ADR-0047 实验 E10（QuickJS 直接解析作者 JSX，替代运行期
  acorn）。是否采纳等负责人看过模拟器数字再决定；本分支不合并、不推远端。
- 上游基线：`didi/Hummer` `ba0d5be2`（0.4.7）。
- Hummer Java/JNI 与 ws.8 相同；只换 QuickJS 压缩包。构建脚本以
  `QJS_COMMIT=a58dc9a21e5da15203af44a6c265d6bbe29edfe2` 校验 QuickJS 分叉提交。
- QuickJS：分叉仓 `yjhenan/quickjs` 的 `e10-jsx` 分支 `a58dc9a`（上游 `3d5e064`
  + T58 r7 中断 + 原生 JSX + 拒绝顶层 await），由引擎分叉分支 `qjs-fork-e10`
  `3b6e244`（与 `e10-napi-jsx` 同一提交）构建；引擎三处 `JS_Eval` 打开
  `JS_EVAL_FLAG_JSX`，两处模块编译再加 `JS_EVAL_FLAG_REJECT_TLA`，普通 JS 解析结果不变。
  转正前修复：JSX 预扫描跨括号内 JSX 时不再把 `</Name>` 当正则、不再留下 pending
  SyntaxError；引擎删除“成功 eval 后清 pending”兜底；加载器恢复给被 import 的子模块
  设置 `import.meta.url`。
- 四 ABI `libqjs.so`（strip 后，括号内为相对 ws.8 的增量）：
  arm64-v8a 800,896（+20,632）、armeabi-v7a 549,340（+11,848）、
  x86 803,556（+15,032）、x86_64 812,904（+19,984）；四个 ABI 仍
  `PT_LOAD p_align=0x4000`，共导出 64 个 `NAPI*`/`napi_*`、无 `JS_*`。
- qjs 压缩包 SHA256 `496872f46e7f155bc422a8a0fe05c5e4e4367fba00691f2c9f6b0b038164e62b`；
  `hummer-core` AAR SHA256 `24593429888d29bb2ab9ae6c8d0d0066ff1c74d9a4cf7bef869b7f439cb31234`。
- 测试：`hummer-virtual-js-engine` 宿主机原生模块 70 项、中断/内存上限 56 项全过；
  QuickJS 自带测试宏开/宏关均通过；设备对比与回归见主仓
  `docs/05-开发记录/设备证据/E10/第二阶段/`。

## 0.4.7-ws.8（2026-12-09，本地 tag `0.4.7-ws.8`，未推送）

- 上游基线：`didi/Hummer` `ba0d5be2`（0.4.7）。
- fork 提交：Hummer `cb772cc1`（Java/JNI）、`hummer-virtual-js-engine` `32e7bee`（C 侧，T53 r7）。
- 改动：`JSEngine` 新增 `evaluateModule`、`setModuleSource`、`clearModuleSources`、
  `setModuleResolver` 与 `ModuleResolver` 接口；JNI 在 Java 字符串与 C 缓冲区之间复制，
  销毁上下文时释放 resolver 全局引用。QuickJS 侧新增 `NAPISetModuleLoader`、
  `NAPISetModuleSource`、`NAPIClearModuleSources`、`NAPIRunModule`，宿主提供模块名规范化
  与源码，C 侧不读文件系统；静态/动态 import、`import.meta.url` 与模块顶层异常按 Promise
  拒绝还原为 NAPI 异常；`processPendingTask` 在中断或作业异常时停止 drain，Promise 作业里
  消费的中断也按失败返回。脚本模式 `evaluateJavaScript` / `evaluateBytecode` 行为不变。
- QuickJS：OrangeLab 2.1.8 桥 + QuickJS 2026-06-04（`3d5e064`）加
  `hummer-virtual-js-engine` 的 `patches/quickjs/`；四 ABI 共导出 64 个 `NAPI*`/`napi_*`
  （新增四个模块加载符号），仍无 `JS_*`；四个 ABI 的 `libqjs.so` 全是
  `PT_LOAD p_align=0x4000`；压缩包 SHA256 `b6ac9941…`。
- 测试：`hummer-virtual-js-engine` 宿主机原生模块用例 57 项、T58 中断/内存上限回归 56 项
  全过；本轮未做 Android 设备验收，宿主接入见主仓 T66。
- 构建参数：JDK 11 / Gradle 6.7.1 / AGP 4.2.2 / NDK 28.2 / CMake 3.22.1；五个 AAR 在
  `dist/0.4.7-ws.8/maven/`，`hummer-core` AAR SHA256 `c5934506…`。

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
