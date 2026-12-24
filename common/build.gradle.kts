plugins {
    id("com.android.library")
}

// Screen toolkit and e-ink code shared by the launcher and the status bar.
android {
    namespace = "dev.personal.nooklauncher.common"
    compileSdk = 36

    defaultConfig {
        minSdk = 19
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}
