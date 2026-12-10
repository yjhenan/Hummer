#!/bin/sh
# Build Hummer fork AARs (0.4.7-ws.N) from a clean checkout.
#
# Windows: run in Git Bash. Linux/macOS: set JDK_HOME/GRADLE_BIN/NDK/SDK as needed.
#
# Required:
#   QJS_TARBALL  path to napi_qjs_2026.tar.gz (four ABI libqjs.so + include/napi)
# Optional:
#   VERSION (default 0.4.7-ws.8), JDK_HOME, GRADLE_BIN, GRADLE_USER_HOME,
#   SDK, NDK, CMAKE_HOME, QJS_TARBALL_SHA256, QJS_REPO, CLEAN=1
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
VERSION=${VERSION:-0.4.7-ws.8}
SDK=${SDK:-"D:/Program Files/Android/sdk"}
NDK=${NDK:-"$SDK/ndk/28.2.13676358"}
CMAKE_HOME=${CMAKE_HOME:-"$SDK/cmake/3.22.1"}
JDK_HOME=${JDK_HOME:-"D:/DevTools/vmr/versions/jdk_versions/jdk-microsoft-11.0.33.1+1"}
GRADLE_BIN=${GRADLE_BIN:-"D:/Program Files/Android/.gradle/distributions/gradle-6.7.1/bin/gradle.bat"}
GRADLE_USER_HOME=${GRADLE_USER_HOME:-"D:/Program Files/Android/gradle-home"}
# QuickJS 子模块来自分叉仓 yjhenan/quickjs 的 ws 分支（上游 3d5e064 + T58 r7 中断改动）；
# qjs tarball 由 hummer-virtual-js-engine 的 qjs-fork-ws 分支构建。
# QJS_REPO 校验默认按 ws 分支提交；构建 e10-jsx 实验（qjs-fork-e10）时用 QJS_COMMIT 覆盖。
QJS_UPSTREAM_COMMIT="3d5e064e9dd67c70f7962836505a7fa067bf0a4e"
QJS_COMMIT=${QJS_COMMIT:-"7b99ac076d7fc4da090506b9adf939d3691e156c"}
QJS_VERSION="2026-06-04"
QJS_TARBALL_SHA256=${QJS_TARBALL_SHA256:-"b6ac99413e9ebd1edee53355c4a174cc1863ac26398dd438a331fb31f0fcf645"}
DIST="$ROOT/dist/$VERSION"
MAVEN="$DIST/maven"

fail() {
  echo "MISSING: $*" >&2
  exit 1
}
require_file() {
  [ -f "$1" ] || fail "$2 ($1)"
}
require_dir() {
  [ -d "$1" ] || fail "$2 ($1)"
}

# --- toolchain checks -------------------------------------------------------
JAVA_BIN="$JDK_HOME/bin/java"
[ -f "$JAVA_BIN" ] || JAVA_BIN="$JDK_HOME/bin/java.exe"
require_file "$JAVA_BIN" "JDK 11 java"
JAVA_VERSION=$("$JAVA_BIN" -version 2>&1 | head -1)
case "$JAVA_VERSION" in
  *11.*) ;;
  *) fail "JDK 11 required, got: $JAVA_VERSION ($JDK_HOME)" ;;
esac

require_file "$GRADLE_BIN" "Gradle 6.7.1"
GRADLE_VERSION=$("$GRADLE_BIN" --version 2>&1 | grep -m1 '^Gradle ' || true)
case "$GRADLE_VERSION" in
  *6.7.1*) ;;
  *) fail "Gradle 6.7.1 required, got: ${GRADLE_VERSION:-unknown} ($GRADLE_BIN)" ;;
esac

require_file "$ROOT/android/build.gradle" "android/build.gradle"
grep -q "com.android.tools.build:gradle:4.2.2" "$ROOT/android/build.gradle" ||
  fail "AGP 4.2.2 not found in android/build.gradle"

require_file "$NDK/source.properties" "NDK $NDK"
grep -q "Pkg.Revision = 28.2.13676358" "$NDK/source.properties" ||
  fail "NDK 28.2.13676358 required ($NDK)"

CMAKE_BIN="$CMAKE_HOME/bin/cmake"
[ -f "$CMAKE_BIN" ] || CMAKE_BIN="$CMAKE_HOME/bin/cmake.exe"
require_file "$CMAKE_BIN" "CMake 3.22.1"
CMAKE_VERSION=$("$CMAKE_BIN" --version 2>&1 | head -1)
case "$CMAKE_VERSION" in
  *3.22.1*) ;;
  *) fail "CMake 3.22.1 required, got: ${CMAKE_VERSION:-unknown} ($CMAKE_HOME)" ;;
esac

: "${QJS_TARBALL:?MISSING: set QJS_TARBALL to napi_qjs_2026.tar.gz}"
require_file "$QJS_TARBALL" "qjs tarball"
for abi in arm64-v8a armeabi-v7a x86 x86_64; do
  tar tzf "$QJS_TARBALL" | grep -q "./libs/$abi/libqjs.so" ||
    fail "qjs tarball has no libs/$abi/libqjs.so"
done
tar tzf "$QJS_TARBALL" | grep -q "./include/napi/js_native_api.h" ||
  fail "qjs tarball has no include/napi headers"

QJS_ACTUAL_SHA=$(sha256sum "$QJS_TARBALL" | awk '{print $1}')
[ "$QJS_ACTUAL_SHA" = "$QJS_TARBALL_SHA256" ] ||
  fail "qjs tarball sha256 $QJS_ACTUAL_SHA != expected $QJS_TARBALL_SHA256"

if [ -n "${QJS_REPO:-}" ]; then
  QJS_ACTUAL_COMMIT=$(git -C "$QJS_REPO/third_party/quickjs" rev-parse HEAD 2>/dev/null || true)
  [ "$QJS_ACTUAL_COMMIT" = "$QJS_COMMIT" ] ||
    fail "qjs submodule commit $QJS_ACTUAL_COMMIT != expected $QJS_COMMIT"
fi

# --- build ------------------------------------------------------------------
if [ ! -f "$ROOT/android/local.properties" ]; then
  printf 'sdk.dir=%s\n' "$(cygpath -m "$SDK" 2>/dev/null || printf '%s' "$SDK")" > "$ROOT/android/local.properties"
fi

QJS_URL="file:/$(cygpath -m "$QJS_TARBALL" 2>/dev/null || printf '%s' "$QJS_TARBALL")"
INIT_SCRIPT=$(cygpath -w "$ROOT/tools/jcenter-mirror.init.gradle" 2>/dev/null || printf '%s' "$ROOT/tools/jcenter-mirror.init.gradle")
TASKS=":hummer-core:assembleRelease :hummer-sdk:assembleRelease :hummer-component:assembleRelease :hummer:assembleRelease :yoga-android-shim:assembleRelease"
if [ "${CLEAN:-0}" = "1" ]; then
  TASKS="clean $TASKS"
fi

echo "== Hummer $VERSION"
echo "== JDK: $JDK_HOME"
echo "== Gradle: $GRADLE_BIN"
echo "== NDK: $NDK"
echo "== QJS: $QJS_TARBALL ($QJS_ACTUAL_SHA)"

(
  cd "$ROOT/android"
  GRADLE_USER_HOME="$GRADLE_USER_HOME" MSYS_NO_PATHCONV=1 \
    "$GRADLE_BIN" --no-daemon --console=plain \
    --init-script "$INIT_SCRIPT" \
    -Dorg.gradle.java.home="$(cygpath -w "$JDK_HOME" 2>/dev/null || printf '%s' "$JDK_HOME")" \
    -PVERSION="$VERSION" \
    -PQuickJS_LIBS_URL="$QJS_URL" \
    $TASKS
)

# --- collect AAR + POM + sha256 --------------------------------------------
rm -rf "$MAVEN"
mkdir -p "$DIST"

copy_aar() {
  module=$1
  artifact=$2
  src="$ROOT/android/$module/build/outputs/aar/${module}-release.aar"
  require_file "$src" "AAR $artifact"
  dst="$MAVEN/io/github/didi/hummer/$artifact/$VERSION"
  mkdir -p "$dst"
  cp "$src" "$dst/${artifact}-${VERSION}.aar"
}

pom_head() {
  artifact=$1
  description=$2
  license_name=$3
  license_url=$4
  cat <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0" xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
  <modelVersion>4.0.0</modelVersion>
  <groupId>io.github.didi.hummer</groupId>
  <artifactId>$artifact</artifactId>
  <version>$VERSION</version>
  <packaging>aar</packaging>
  <name>$artifact</name>
  <description>$description</description>
  <url>https://github.com/didi/Hummer</url>
  <licenses>
    <license>
      <name>$license_name</name>
      <url>$license_url</url>
    </license>
  </licenses>
  <dependencies>
EOF
}

pom_tail() {
  cat <<'EOF'
  </dependencies>
</project>
EOF
}

pom_dep() {
  group=$1
  artifact=$2
  version=$3
  scope=${4:-}
  printf '    <dependency>\n      <groupId>%s</groupId>\n      <artifactId>%s</artifactId>\n      <version>%s</version>\n' "$group" "$artifact" "$version"
  [ -z "$scope" ] || printf '      <scope>%s</scope>\n' "$scope"
  printf '    </dependency>\n'
}

write_core_pom() {
  dst="$MAVEN/io/github/didi/hummer/hummer-core/$VERSION/hummer-core-$VERSION.pom"
  pom_head hummer-core "Hummer core (fork $VERSION)" "The Apache License, Version 2.0" "http://www.apache.org/licenses/LICENSE-2.0.txt" > "$dst"
  { pom_dep androidx.annotation annotation 1.1.0
    pom_dep com.google.code.gson gson 2.8.5
    pom_tail; } >> "$dst"
}

write_shim_pom() {
  dst="$MAVEN/io/github/didi/hummer/yoga-android-shim/$VERSION/yoga-android-shim-$VERSION.pom"
  pom_head yoga-android-shim "YogaLayout Android View shell for Yoga 3.2.1 (facebook/yoga v1.19.0, MIT)" "MIT License" "https://github.com/facebook/yoga/blob/v1.19.0/LICENSE" > "$dst"
  { pom_dep com.facebook.yoga yoga 3.2.1
    pom_tail; } >> "$dst"
}

write_sdk_pom() {
  dst="$MAVEN/io/github/didi/hummer/hummer-sdk/$VERSION/hummer-sdk-$VERSION.pom"
  pom_head hummer-sdk "Hummer SDK (fork $VERSION)" "The Apache License, Version 2.0" "http://www.apache.org/licenses/LICENSE-2.0.txt" > "$dst"
  { pom_dep com.facebook.soloader soloader 0.10.1
    pom_dep com.getkeepsafe.relinker relinker 1.4.5
    pom_dep androidx.appcompat appcompat 1.1.0
    pom_dep androidx.annotation annotation 1.1.0
    pom_dep io.github.didi.hummer hummer-annotation 0.2.3
    pom_dep io.github.didi.hummer hummer-core "$VERSION"
    pom_dep io.github.didi.hummer yoga-android-shim "$VERSION"
    pom_dep com.github.bumptech.glide glide 4.9.0
    pom_dep com.squareup.okhttp3 okhttp 3.10.0
    pom_tail; } >> "$dst"
}

write_component_pom() {
  dst="$MAVEN/io/github/didi/hummer/hummer-component/$VERSION/hummer-component-$VERSION.pom"
  pom_head hummer-component "Hummer components (fork $VERSION)" "The Apache License, Version 2.0" "http://www.apache.org/licenses/LICENSE-2.0.txt" > "$dst"
  { pom_dep com.scwang.smart refresh-layout-kernel 2.0.1
    pom_dep com.zhpan.library bannerview 2.7.4
    pom_dep com.airbnb.android lottie 3.4.0
    pom_dep androidx.appcompat appcompat 1.1.0
    pom_dep androidx.recyclerview recyclerview 1.1.0
    pom_dep io.github.didi.hummer hummer-sdk "$VERSION"
    pom_tail; } >> "$dst"
}

write_hummer_pom() {
  dst="$MAVEN/io/github/didi/hummer/hummer/$VERSION/hummer-$VERSION.pom"
  pom_head hummer "Hummer Android (fork $VERSION)" "The Apache License, Version 2.0" "http://www.apache.org/licenses/LICENSE-2.0.txt" > "$dst"
  { pom_dep io.github.didi.hummer hummer-component "$VERSION"
    pom_tail; } >> "$dst"
}

copy_aar hummer-core hummer-core
copy_aar hummer-sdk hummer-sdk
copy_aar hummer-component hummer-component
copy_aar hummer hummer
copy_aar yoga-android-shim yoga-android-shim
write_core_pom
write_sdk_pom
write_shim_pom
write_component_pom
write_hummer_pom

(cd "$MAVEN" && find . -type f -print | sort | xargs sha256sum) > "$DIST/sha256sums.txt"

FORK_COMMIT=$(git -C "$ROOT" rev-parse HEAD 2>/dev/null || echo unknown)
{
  echo "version=$VERSION"
  echo "upstream_commit=ba0d5be2"
  echo "fork_commit=$FORK_COMMIT"
  echo "quickjs_version=$QJS_VERSION"
  echo "quickjs_upstream_commit=$QJS_UPSTREAM_COMMIT"
  echo "quickjs_commit=$QJS_COMMIT"
  echo "qjs_tarball=$QJS_TARBALL"
  echo "qjs_tarball_sha256=$QJS_ACTUAL_SHA"
  echo "yoga=com.facebook.yoga:yoga:3.2.1"
  echo "agp=4.2.2"
  echo "gradle=6.7.1"
  echo "jdk=$JDK_HOME"
  echo "ndk=28.2.13676358"
  echo "cmake=3.22.1"
} > "$DIST/BUILD-INFO.txt"

echo "== wrote $DIST"
echo "== maven: $MAVEN"
echo "== sha256: $DIST/sha256sums.txt"
