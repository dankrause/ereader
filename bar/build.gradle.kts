plugins {
    id("com.android.application")
}

android {
    namespace = "dev.personal.nookbar"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.personal.nookbar"
        // NOOK GlowLight Plus (BNRV510): Android 4.4.2, firmware frozen. Do not raise either of these.
        minSdk = 19
        targetSdk = 19
        versionCode = 7
        versionName = "0.7"
    }

    buildTypes {
        release {
            // R8 strips the unused parts of the Kotlin standard library.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Personal, sideloaded app: same key as debug, so either build installs over the other.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    lint {
        // Target 19 is deliberate: this never goes to the Play Store.
        disable += "ExpiredTargetSdkVersion"
    }
}

dependencies {
    implementation(project(":common"))
}
