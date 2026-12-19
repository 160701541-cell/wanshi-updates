plugins {
    id("com.android.application") version "8.11.1" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}
// CI具名通道: 根脚本先注册matcher, 子项目build.gradle.kts脚本编译错误也能annotation具名
println("::add-matcher::.github/matchers/kotlin.json")
println("::add-matcher::wan-shi-android/.github/matchers/kotlin.json")
