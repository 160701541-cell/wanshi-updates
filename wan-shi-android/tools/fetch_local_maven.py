#!/usr/bin/env python3
"""curl 预下载 Filament 1.65.0 三件套及传递依赖到 wan-shi-android/local-maven/。

背景：本机 Java TLS 证书链校验失败，Gradle 拉不到 Maven Central/Google Maven
上的 filament 依赖，但 curl 可达。settings.gradle.kts 已把 local-maven 放在
仓库列表首位；CI 上目录为空时自动回落远程仓库。
用法：python3 tools/fetch_local_maven.py
"""
import os
import subprocess
import sys

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "local-maven")
BASES = ["https://repo1.maven.org/maven2", "https://dl.google.com/dl/android/maven2"]
# Filament 1.65.0 三件套 + 其 POM/module 声明的传递依赖（Android/JVM 变体所需）
COORDS = [
    "com.google.android.filament:filament-android:1.65.0",
    "com.google.android.filament:gltfio-android:1.65.0",
    "com.google.android.filament:filament-utils-android:1.65.0",
    "androidx.annotation:annotation:1.9.0",
    "androidx.annotation:annotation-jvm:1.9.0",
    "org.jetbrains.kotlin:kotlin-stdlib-jdk7:2.0.21",
    "org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.0.21",
    "org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0",
    "org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.9.0",
    "org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0",
    "org.jetbrains.kotlinx:kotlinx-coroutines-bom:1.9.0",
    "org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0",
    "org.jetbrains.kotlinx:kotlinx-coroutines-test-jvm:1.9.0",
    "org.jetbrains.kotlinx:kotlinx-coroutines-debug:1.9.0",
]


def fetch(group, artifact, version):
    got = []
    for ext in ("pom", "module", "aar", "jar"):
        name = f"{artifact}-{version}.{ext}"
        rel = f"{group.replace('.', '/')}/{artifact}/{version}/{name}"
        dest = os.path.join(ROOT, rel)
        if os.path.exists(dest) and os.path.getsize(dest) > 0:
            got.append(ext)
            continue
        os.makedirs(os.path.dirname(dest), exist_ok=True)
        for base in BASES:
            r = subprocess.run(
                ["curl", "-fsSL", "--max-time", "180", "-o", dest + ".part",
                 f"{base}/{rel}"], capture_output=True)
            if r.returncode == 0 and os.path.getsize(dest + ".part") > 0:
                os.rename(dest + ".part", dest)
                print(f"OK {rel} {os.path.getsize(dest)}")
                got.append(ext)
                break
        else:
            if os.path.exists(dest + ".part"):
                os.remove(dest + ".part")
    if "pom" not in got or not ({"aar", "jar"} & set(got)) and "bom" not in artifact:
        sys.exit(f"下载不完整: {group}:{artifact}:{version} 已得 {got}")


if __name__ == "__main__":
    for coord in COORDS:
        fetch(*coord.split(":"))
    print("local-maven 就绪:", os.path.normpath(ROOT))
