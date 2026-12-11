import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    // 代码的包名。它和应用编号（applicationId）分开：以后改应用编号不用挪代码。
    namespace = "io.github.miyu_agent.litemiyu"
    // Compose BOM 2026.11.01 里的库要求 compileSdk 不低于 37.1；用 37.2（SDK 平台 android-37.2）。
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    // 用装好的 build-tools，不让 AGP 去下它默认的 36.0.0。
    buildToolsVersion = "37.0.0"
    // 不编 C 代码；打包、剥符号会用到 NDK，用装好的 r30，不用 AGP 默认的 28.2。
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = providers.gradleProperty("litemiyu.applicationId").get()
        minSdk = 24
        targetSdk = 37
        // 版本号照 LiteMiyu 用「年.月.序号」；versionCode 是 年×10⁶ + 月×10⁴ + 序号×100（末两位留给同一版的重编），只增不减。
        versionCode = 2026120200
        versionName = "2026.12.2"

        ndk {
            // 核心（liblitemiyu.so）编出来的三个 ABI。量单个 ABI 的安装包时用 -Plitemiyu.abis=arm64-v8a（逗号分隔）只打这几个。
            val abis = providers.gradleProperty("litemiyu.abis").orNull
                ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
                ?: listOf("arm64-v8a", "armeabi-v7a", "x86_64")
            abiFilters += abis
        }
    }

    // 正式签名：-Plitemiyu.signing=<属性文件的路径>（也可以写进自己的 ~/.gradle/gradle.properties），文件在仓库外，
    // 里面写 storeFile、storePassword、keyAlias、keyPassword 四项。没给时 release 包照旧用调试密钥签，只给开发时装上去量；
    // 给了文件却读不全时直接报错，不悄悄退回调试密钥。发版的做法见 docs/05-发版.md。
    val releaseSigning = providers.gradleProperty("litemiyu.signing").orNull?.let { path ->
        val f = file(path)
        require(f.isFile) { "litemiyu.signing 指的文件不存在：$path" }
        val p = Properties().apply { f.inputStream().use { load(it) } }
        fun need(k: String): String = p.getProperty(k)?.takeIf { it.isNotEmpty() } ?: error("签名属性文件里缺 $k")
        signingConfigs.create("release") {
            // 相对路径照属性文件所在的目录算
            storeFile = f.resolveSibling(need("storeFile"))
            storePassword = need("storePassword")
            keyAlias = need("keyAlias")
            keyPassword = need("keyPassword")
            enableV1Signing = false
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            // -Plitemiyu.profileGen=true：只给 tools/baseline-profile.sh 生成预编译清单用。清单要照没混淆的名字记，
            // 所以这时不过 R8（不混淆、不优化、不删资源）；正式的 release 包照常过 R8，R8 会把清单里的名字改写成混淆后的。
            val profileGen = providers.gradleProperty("litemiyu.profileGen").orNull == "true"
            isMinifyEnabled = !profileGen
            isShrinkResources = !profileGen
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // 给了 litemiyu.signing 用正式密钥；没给用调试密钥（开发时量用，不能发出去：和正式版签名不同，装不到正式版上面）。
            signingConfig = releaseSigning ?: signingConfigs.getByName("debug")
        }
    }

    packaging {
        jniLibs {
            // 核心要在安装时解压到 nativeLibraryDir 才能执行，不能留在 APK 里不解压。
            useLegacyPackaging = true
        }
    }

    androidResources {
        // 应用只有英文（默认）、简体中文、繁体中文三种语言；Material、AndroidX 自带几十种语言的翻译，不会被用到，不打进包里。
        // 写法照 aapt2 的 -c：地区写 zh-rCN，带文字的写 b+zh+Hant。应用加一种语言时这里也要加（docs/04-多语言.md「加一种语言」）。
        localeFilters += listOf("en", "zh-rCN", "b+zh+Hant")
    }

    buildFeatures {
        compose = true
        // 关于页和握手时报应用的版本（BuildConfig.VERSION_NAME）。
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
    // 预编译清单（src/main/baseline-prof.txt）的安装器：直接装 APK 时，应用第一次启动后由它把清单交给系统，系统的后台编译照它编。
    // Compose 本来就间接带着它（1.4.0）；这里写明，因为清单是我们自己要用的。
    implementation(libs.androidx.profileinstaller)

    // 只进单元测试，不进安装包。org.json：本机单元测试里 android.jar 的 org.json 是空壳，换成真的实现（和 Android 自带的
    // 行为有几处出入，ACP 层读 JSON 时都绕开了，见 acp/Json.kt）。
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    // 只进单元测试：节流（每 50 毫秒交一次）用虚拟时间测。
    testImplementation(libs.kotlinx.coroutines.test)
}
