#!/usr/bin/env bash
# S9Act 构建脚本：JDK 21 + 本机 SDK + Gradle 8.9（绝对路径，绕开 PATH/网络）
set -o pipefail
export JAVA_HOME="D:/DSH/android-tools/jdk-21.0.13"
export ANDROID_HOME="D:/DSH/android-sdk"
export ANDROID_SDK_ROOT="D:/DSH/android-sdk"
GRADLE="C:/Users/无界15X/.gradle/wrapper/dists/gradle-8.9-bin/78qddjpeqn5v6yec3xb8kv9ca/gradle-8.9/bin/gradle.bat"
cd "$(dirname "$0")" || exit 1
"$GRADLE" --offline assembleRelease 2>&1
code=$?
echo "GRADLE_EXIT=$code"
exit $code
