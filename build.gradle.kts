// 顶层构建文件。声明 Compose 编译器插件的版本，AGP 自带的 Kotlin（built-in Kotlin）会随它对齐到同一个 Kotlin 版本。
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
