plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Ядро туннеля: libbox.aar собирается из исходников sing-box в GitHub Actions
// (job "libbox") и кладётся в app/libs. Локально его нужно взять из артефактов CI.
val libboxAar = file("libs/libbox.aar")
if (!libboxAar.exists()) {
    throw GradleException(
        "Не найден app/libs/libbox.aar — соберите его workflow'ом .github/workflows/android.yml " +
            "(job libbox) или возьмите артефакт libbox из последнего запуска CI."
    )
}

android {
    namespace = "com.nort8985.obhod"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.nort8985.obhod"
        minSdk = 24
        targetSdk = 34
        versionCode = 3
        versionName = "1.2"
    }

    buildTypes {
        debug { isMinifyEnabled = false }
        release { isMinifyEnabled = false }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }

    packaging {
        // libbox.aar приходит уже с готовыми .so под arm64-v8a и armeabi-v7a
        jniLibs { useLegacyPackaging = true }
    }
}

dependencies {
    implementation(files(libboxAar))
}
