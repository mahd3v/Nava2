import java.util.Base64
plugins {
    id("com.android.application") version "8.7.3"
    kotlin("android") version "2.1.0"
}

// Fixed signing keystore committed as base64 text so every CI build has
// the identical signature and installs over the previous version.
val keystoreFile = file("../keystore/nava2.jks")
if (!keystoreFile.exists()) {
    val encoded = file("../keystore/nava2.jks.b64").readText()
    keystoreFile.parentFile.mkdirs()
    keystoreFile.writeBytes(Base64.getMimeDecoder().decode(encoded))
}

android {
    namespace = "com.nava.music2.beta"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.nava.music2.beta"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.0.0-beta.2"
    }

    signingConfigs {
        create("release") {
            storeFile = file("../keystore/nava2.jks")
            storeType = "JKS"
            storePassword = "nava2-sign"
            keyAlias = "nava2"
            keyPassword = "nava2-sign"
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
