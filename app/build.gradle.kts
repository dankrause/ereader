import java.util.Properties

plugins {
    id("com.android.application")
}

android {
    namespace = "dev.personal.nooklauncher"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.personal.nooklauncher"
        // NOOK GlowLight Plus (BNRV510): Android 4.4.2, firmware frozen. Do not raise either of these.
        minSdk = 19
        targetSdk = 19
        versionCode = 63
        versionName = "2.1"
        // The NOOK's processor; Conscrypt brings native code for three others.
        ndk { abiFilters += "armeabi-v7a" }
        val own = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
        // The online service of the clubs. The address is public: new accounts need a code from a member.
        resValue("string", "service", own.getProperty("service.url", "https://api-omdjsmseyq-uc.a.run.app").trimEnd('/'))
        // The pass of the Book club's mailbox. Not in git: see "The mailbox" in the README.
        // A build without it, as those from GitHub, uses what the version before it knew.
        resValue("string", "mailbox_pass", own.getProperty("mailbox.pass", ""))
        // Where new versions come from: update.json and the APKs of the latest release.
        resValue("string", "updates", "https://github.com/dankrause/ereader/releases/latest/download")
    }

    buildFeatures { resValues = true }

    buildTypes {
        release {
            // R8 strips the unused parts of the Kotlin standard library.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Personal, sideloaded app: same key as debug, so either build installs over the other.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    // The reader takes single words out of its dictionary.
    androidResources { noCompress += "dict" }

    // Android's own classes do nothing in the tests, which run on the computer.
    testOptions {
        unitTests.isReturnDefaultValues = true
        // GuidelinesTest reads the sources of all three modules.
        unitTests.all { it.inputs.files(fileTree("src/main"), fileTree("../bar/src/main"), fileTree("../common/src/main")) }
    }

    lint {
        // Target 19 is deliberate: this never goes to the Play Store.
        disable += "ExpiredTargetSdkVersion"
    }
}

dependencies {
    implementation(project(":common"))
    // Android 4.4's own TLS has none of the ciphers today's sites accept. These are the last versions that run on it.
    //noinspection GradleDependency
    implementation("com.squareup.okhttp3:okhttp:3.12.13")
    //noinspection GradleDependency
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    testImplementation("junit:junit:4.13.2")
    // Android has this built in, but not on the computer.
    testImplementation("org.json:json:20240303")
}
