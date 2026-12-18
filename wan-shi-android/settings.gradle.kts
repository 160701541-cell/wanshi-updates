pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
// 本地仓库优先：本机 Java TLS 证书链校验失败拉不到 Filament 三件套（现 1.65.0，1.82.0 需 compileSdk 37 故降版）及其
// 传递依赖（curl 可达 Maven Central），故用 tools/fetch_local_maven.py 以 curl
// 预下载 AAR/POM/module 到 local-maven/（二进制不进 Git，靠脚本复现）。
// CI 上 local-maven 为空时自动回落 google()/mavenCentral()，不影响正常拉取。
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("local-maven") }
        google()
        // Maven Central 官方 Google 镜像优先: repo.maven.apache.org 对 CI
        // 出口 IP 429 限流 (2026-12-18 run 50217690991 android-all 下载失败),
        // 镜像无此限流; 镜像缺失时回落 mavenCentral()。
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
    }
}
rootProject.name = "Wanshi"
include(":app")
