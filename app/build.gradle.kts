import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.google.services)
}

android {
    namespace = "com.example"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.aistudio.indigoai.xkmqvr"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            val keystoreProps = Properties()
            listOf("keystore.properties", "signing.properties")
                .map { rootProject.file(it) }
                .firstOrNull { it.exists() }
                ?.inputStream()
                ?.use { keystoreProps.load(it) }

            fun resolveSigningProp(vararg keys: String): String? {
                for (key in keys) {
                    val fromGradle = project.findProperty(key)?.toString()?.trim()
                    if (!fromGradle.isNullOrEmpty()) return fromGradle
                    val fromEnv = System.getenv(key)?.trim()
                    if (!fromEnv.isNullOrEmpty()) return fromEnv
                    val fromFile = keystoreProps.getProperty(key)?.trim()
                    if (!fromFile.isNullOrEmpty()) return fromFile
                }
                return null
            }

            val storePath = resolveSigningProp(
                "RELEASE_STORE_FILE",
                "releaseStoreFile",
                "KEYSTORE_PATH",
                "KEYSTORE_FILE",
                "RELEASE_KEYSTORE_PATH",
                "RELEASE_KEYSTORE_FILE",
                "ANDROID_KEYSTORE_PATH",
                "ANDROID_KEYSTORE_FILE",
                "UPLOAD_KEYSTORE_PATH",
                "UPLOAD_KEYSTORE_FILE",
                "SIGNING_STORE_FILE",
                "SIGNING_KEYSTORE_PATH",
                "STORE_FILE",
                "storeFile"
            )
            val resolvedFile = if (storePath != null) {
                rootProject.file(storePath).takeIf { it.exists() } ?: file(storePath)
            } else {
                listOf(
                    rootProject.file("release.keystore"),
                    rootProject.file("upload.keystore"),
                    rootProject.file("upload-keystore.jks"),
                    rootProject.file("keystore.jks"),
                    rootProject.file("release.jks"),
                    file("release.keystore")
                ).firstOrNull { it.exists() }
            }

            if (resolvedFile != null) {
                storeFile = resolvedFile
            }
            storePassword = resolveSigningProp(
                "RELEASE_STORE_PASSWORD",
                "releaseStorePassword",
                "KEYSTORE_PASSWORD",
                "RELEASE_KEYSTORE_PASSWORD",
                "ANDROID_KEYSTORE_PASSWORD",
                "UPLOAD_KEYSTORE_PASSWORD",
                "SIGNING_STORE_PASSWORD",
                "STORE_PASSWORD",
                "storePassword"
            )
            keyAlias = resolveSigningProp(
                "RELEASE_KEY_ALIAS",
                "releaseKeyAlias",
                "KEY_ALIAS",
                "RELEASE_ALIAS",
                "ANDROID_KEY_ALIAS",
                "UPLOAD_KEY_ALIAS",
                "SIGNING_KEY_ALIAS",
                "keyAlias"
            )
            keyPassword = resolveSigningProp(
                "RELEASE_KEY_PASSWORD",
                "releaseKeyPassword",
                "KEY_PASSWORD",
                "ANDROID_KEY_PASSWORD",
                "UPLOAD_KEY_PASSWORD",
                "SIGNING_KEY_PASSWORD",
                "keyPassword"
            )
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debugConfig")
        }
        release {
            val releaseSigning = signingConfigs.getByName("release")
            if (releaseSigning.storeFile != null) {
                signingConfig = releaseSigning
            }
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.auth)
    implementation(libs.firebase.ai)
    implementation(libs.firebase.appcheck.recaptcha)
    implementation(libs.firebase.appcheck.debug)

    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)

    implementation(libs.coil.compose)

    debugImplementation(libs.androidx.ui.tooling)
}
