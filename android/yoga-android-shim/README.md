# Yoga Android View shim

`com.facebook.yoga:yoga:3.2.1` 只发布 `com.facebook.yoga.*` 的 Java 类和
`jni/<abi>/libyoga.so`，**不再包含** `com.facebook.yoga.android.YogaLayout` 这个
Android `ViewGroup`。Hummer 0.4.7 的 `HummerLayout`/`HummerNode`/`List` 仍直接使用它，
所以这里补一个只含 View 壳的模块。

## 来源

- 源码：`facebook/yoga` tag `v1.19.0`（commit `8a65d8b`）。
- 文件：`YogaLayout.java`、`VirtualYogaLayout.java`、`YogaViewLayoutFactory.java`、
  `res/values/attrs.xml`。
- 许可：MIT，版权归 Facebook, Inc. and its affiliates；全文见同目录 `LICENSE`。
- 没有改 Yoga 布局算法，也没有改这些类的行为；只把上游 1.19.0 的 Android View 壳
  原样带过来，让 Hummer 能在 3.2.1 的 `YogaNode` 上继续用。

## 为什么需要

官方 3.2.1 AAR 的 `classes.jar` 只有：

```text
com.facebook.yoga.YogaNode / YogaNodeFactory / YogaConfig / YogaValue / 枚举...
```

没有 `com.facebook.yoga.android.*`。Hummer 的 `HummerLayout extends YogaLayout`，
`HummerNode` 还调用 `YogaLayout.ViewMeasureFunction`；纯换坐标会在
`HummerLayout.java:16/25`、`HummerNode.java:15` 等位置报找不到符号。

## 构建

模块依赖 `com.facebook.yoga:yoga:3.2.1`，`settings.gradle` 引入 `:yoga-android-shim`，
`hummer-sdk` 依赖本模块。`YogaLayout` 的 `R.styleable` 由本模块的
`AndroidManifest.xml`（`package="com.facebook.yoga.android"`）和 `attrs.xml` 生成。

注意：Yoga 3.2.1 AAR 的 `minSdkVersion` 是 21；Hummer 老配置是 18。主仓 app 是
minSdk 26，不受影响；Hummer demo 或其他 minSdk 18 宿主需要把 minSdk 提到 21 或覆盖。
