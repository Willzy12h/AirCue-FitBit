plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.compose)
}

android {
    namespace = "dev.airq"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "dev.airq.companion"
        minSdk = 35
        targetSdk = 37
        versionCode = 3
        versionName = "0.3.0"
    }
    buildFeatures { compose = true }
    sourceSets.getByName("main").kotlin.directories.add(file("../../core/src/main/kotlin").path)
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation(platform(libs.bom))
    implementation(libs.material)
    implementation(libs.ui)
    implementation(libs.foundation)
    implementation(libs.activity)
    implementation(libs.lifecycle)
    implementation(libs.core)
}

dependencyLocking { lockAllConfigurations() }
