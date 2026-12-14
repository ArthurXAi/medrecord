#!/usr/bin/env bash
# 安卓构建环境变量。用法：source build-env/env.sh
# 环境已在 2026-12-14 实测：能构建出可安装的 debug APK（最小工程 6.2K，1m7s）
BE_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export JAVA_HOME="$BE_DIR/jdk-17.0.21.1+2"
export ANDROID_SDK_ROOT="$BE_DIR/android-sdk"
export ANDROID_HOME="$ANDROID_SDK_ROOT"
# GRADLE_USER_HOME 不能放 /vol1：ext4+trimacl 上 gradle 的 native-platform
# 库会加载失败（libnative-platform.so / Could not initialize native services）。
# 实测放 /tmp 正常。构建完可清理。
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-/tmp/gradle-home}"
mkdir -p "$GRADLE_USER_HOME"
export PATH="$JAVA_HOME/bin:$ANDROID_SDK_ROOT/cmdline-tools/latest/bin:$ANDROID_SDK_ROOT/platform-tools:$BE_DIR/gradle-8.7/bin:$PATH"

# ANDROID_USER_HOME 决定 debug.keystore / 分析缓存落在哪。
# 默认是 $HOME/.android（本环境 HOME=/vol1/@appshare/... 在 trimacl 挂载上，
# 连 $HOME/.config/.android 都不可写），AGP 写 debug.keystore.lock 会抛
# java.nio.file.AccessDeniedException: .../debug.keystore.lock。
# 改到 /tmp 后正常。实测 2026-12-14。
export ANDROID_USER_HOME="${ANDROID_USER_HOME:-/tmp/android-home}"
mkdir -p "$ANDROID_USER_HOME"
