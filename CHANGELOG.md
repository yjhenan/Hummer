# Changelog

## 0.4.7-ws.2（2026-11-30）

- 上游基线：`didi/Hummer` `ba0d5be2`（0.4.7）。
- fork 提交：本提交（Image.tint 下沉；哈希见 `git log`）。
- QuickJS：同 ws.1，2026-06-04（`3d5e064`）+ OrangeLab 2.1.8 桥。
- Yoga：同 ws.1，`com.facebook.yoga:yoga:3.2.1` + `yoga-android-shim`。
- 改动：`RoundedImageView` 增加 `setTintColor`/`clearTint`，同时设置
  `ImageView.colorFilter` 与圆角/圆形路径的 `mBitmapPaint.colorFilter`；
  `Image` 支持 `tint` 属性与 `style = { tint }`；宿主删除 `PageImageTint` 反射。
- 发布物：`hummer-core`、`hummer-sdk`、`hummer-component`、`hummer`、
  `yoga-android-shim`，版本均为 `0.4.7-ws.2`。

## 0.4.7-ws.1（2026-11-30）

- 上游基线：`didi/Hummer` `ba0d5be2`（0.4.7）。
- fork 提交：`efeb01d5`、`b6c23c39`、`ad654d51`、`01eafff8`、`44ce7f59`
  （按本 CHANGELOG 生成时的分支历史记录；每个提交的说明见 `git log`）。
- QuickJS：`Hummer-Virtual-JS-Engine` 2.1.8 的 N-API 桥 + QuickJS 2026-06-04
  （commit `3d5e064e9dd67c70f7962836505a7fa067bf0a4e`）；四 ABI `libqjs.so` 由
  `tools/build-qjs-cli.sh` 构建，arm64/x86_64 16 KB。
- Yoga：`com.facebook.yoga:yoga:3.2.1` 官方 AAR；Android View 壳由
  `android/yoga-android-shim` 提供（源码来自 `facebook/yoga` `v1.19.0`，MIT）。
- 构建：NDK `28.2.13676358`；`libqjs.so`/`libyoga.so` 的 4 个 `PT_LOAD`
  `p_align=0x4000`；AGP 4.2.2、Gradle 6.7.1、JDK 11。
- 发布物：`hummer-core`、`hummer-sdk`、`hummer-component`、`hummer`、
  `yoga-android-shim`，版本均为 `0.4.7-ws.1`。
