plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.jun.bandnav"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.jun.bandnav"
        minSdk = 26
        targetSdk = 35
        versionCode = 136
        versionName = "2.19.1"
    }

    // Khóa ký cố định (lấy từ secret của GitHub khi build) để mọi bản đều cài đè được bằng adb install -r.
    val fixedKeystore = System.getenv("SIGNING_KEYSTORE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (fixedKeystore != null) {
            create("fixed") {
                storeFile = fixedKeystore
                storePassword = System.getenv("SIGNING_PASSWORD")
                keyAlias = "chidanband"
                keyPassword = System.getenv("SIGNING_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Bỏ mã và tài nguyên không dùng (thư viện icon, Compose): file cài nhẹ hơn nhiều
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Có khóa cố định thì dùng; không có (build trên máy) thì dùng khóa debug.
            signingConfig = if (fixedKeystore != null) signingConfigs.getByName("fixed") else signingConfigs.getByName("debug")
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
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.core:core-ktx:1.15.0")
}
