// 墨存 dl2：单工程构建。
// 版本号刻意不写在 DSL 里 —— CI 的「编译一次 +1 版」是直接改 AndroidManifest.xml 的，
// DSL 一旦声明 versionCode/versionName 就会覆盖清单值，版本自增会静默失效。
plugins {
    id("com.android.application") version "8.5.2"
}

android {
    namespace = "com.aplm123.dl2"
    compileSdk = 34

    defaultConfig {
        minSdk = 26
        targetSdk = 34
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile("AndroidManifest.xml")
            java.srcDirs("src")
            res.srcDirs("res")
            // ★ 必须有这一行：xposed_init 在 dl2/assets/ 下，而 AGP 默认只看
            //   src/main/assets。不声明的话 APK 里不存在 assets/xposed_init，
            //   LSPosed 读不到入口类 → 模块装了也不出现在可加载列表里。
            assets.srcDirs("assets")
        }
    }

    signingConfigs {
        create("release") {
            val ks = System.getenv("STORE_FILE")
            if (ks != null && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("STORE_PASS")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASS")
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    // Xposed API 只在编译期需要，不打包（运行期由框架提供）
    compileOnly(files("libs/xposed-api-82.jar"))
    // 真 Material 3 组件
    implementation("com.google.android.material:material:1.12.0")
}
