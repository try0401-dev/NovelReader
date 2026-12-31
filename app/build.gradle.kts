plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// GitHub Actions から渡された固定署名情報がすべて揃っている場合のみ使用する。
// 未設定時は従来どおりAndroid標準のdebug署名でビルドする。
val stableStoreFile = System.getenv("NOVELREADER_SIGNING_STORE_FILE")
val stableStorePassword = System.getenv("NOVELREADER_SIGNING_STORE_PASSWORD")
val stableKeyAlias = System.getenv("NOVELREADER_SIGNING_KEY_ALIAS")
val stableKeyPassword = System.getenv("NOVELREADER_SIGNING_KEY_PASSWORD")
val hasStableSigning = listOf(
    stableStoreFile,
    stableStorePassword,
    stableKeyAlias,
    stableKeyPassword
).all { !it.isNullOrBlank() }

android {
    namespace = "jp.try0401.novelreader"
    compileSdk = 35

    defaultConfig {
        applicationId = "jp.try0401.novelreader"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    // Kuromoji の複数 JAR に同梱されている重複メタデータを除外する。
    packaging {
        resources {
            excludes += setOf(
                "META-INF/CONTRIBUTORS.md",
                "META-INF/LICENSE.md"
            )
        }
    }

    signingConfigs {
        if (hasStableSigning) {
            create("stable") {
                storeFile = file(stableStoreFile!!)
                storePassword = stableStorePassword
                keyAlias = stableKeyAlias
                keyPassword = stableKeyPassword
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (hasStableSigning) {
                signingConfig = signingConfigs.getByName("stable")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("com.atilika.kuromoji:kuromoji-ipadic:0.9.0")
    implementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")
}
