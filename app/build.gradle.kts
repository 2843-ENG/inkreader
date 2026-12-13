import java.util.Properties
import java.io.FileInputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.inkreader.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.inkreader.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.1"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        create("release") {
            // 密码从 local.properties（已 gitignore）或环境变量读取，不写入公开源码
            val keystoreProps = Properties()
            val localPropsFile = rootProject.file("local.properties")
            if (localPropsFile.exists()) {
                val input = FileInputStream(localPropsFile)
                try {
                    keystoreProps.load(input)
                } finally {
                    input.close()
                }
            }
            // 兼容两种存放位置：项目根目录的 keystore/ 或直接放在根目录
            val jks = listOf(
                file("../keystore/inkreader-release.jks"),
                file("../inkreader-release.jks")
            ).firstOrNull { it.exists() } ?: file("../inkreader-release.jks")
            storeFile = jks
            storePassword = keystoreProps.getProperty("inkreader.storePassword")
                ?: System.getenv("INKREADER_STORE_PASSWORD").orEmpty()
            keyAlias = keystoreProps.getProperty("inkreader.keyAlias", "inkreader")
            keyPassword = keystoreProps.getProperty("inkreader.keyPassword")
                ?: System.getenv("INKREADER_KEY_PASSWORD").orEmpty()
        }
    }

    buildTypes {
        release {
            // 不开 R8：JsBridge 依赖 @JavascriptInterface 反射调用，
            // 混淆风险高于收益，先保证行为与 debug 完全一致。
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "META-INF/DEPENDENCIES",
            "META-INF/LICENSE*",
            "META-INF/NOTICE*"
        )
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.5")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt:coil-compose:2.7.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}
