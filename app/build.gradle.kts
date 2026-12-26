import java.io.File

plugins {
    alias(libs.plugins.android.application)
}

// Release versioning: the git tag is the single source of truth.
// The release workflow passes -PversionName=X.Y.Z (tag without the v)
// and -PversionCode=<commit count>. Local builds default to 0.1.0 / 1.
// Essentials App Updates compares the tag against versionName, so the
// tag must stay a clean vX.Y.Z matching versionName exactly.
val appVersionName: String =
    (project.findProperty("versionName") as String?)?.takeIf { it.isNotBlank() } ?: "0.1.0"
val appVersionCode: Int =
    (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 1

// Signing: fixed key required so Essentials App Updates can install
// updates over the previous release. CI restores the keystore from
// GitHub secrets and exports these environment variables; a local
// build without them falls back to the debug key and must not be
// published as a release.
val keystoreFile: String? = System.getenv("PIXEL_BACKUP_CALLING_KEYSTORE")?.takeIf { it.isNotBlank() }
val keystorePassword: String? =
    System.getenv("PIXEL_BACKUP_CALLING_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
val releaseKeyAlias: String? = System.getenv("PIXEL_BACKUP_CALLING_KEY_ALIAS")?.takeIf { it.isNotBlank() }
val releaseKeyPassword: String? =
    System.getenv("PIXEL_BACKUP_CALLING_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
val hasReleaseKey =
    keystoreFile != null && keystorePassword != null && releaseKeyAlias != null && releaseKeyPassword != null

android {
    namespace = "local.pixelbackupcalling"
    compileSdk = 37

    defaultConfig {
        // Package name confirmed 2026-12-24. Changing it breaks
        // update continuity, so it stays as is.
        applicationId = "local.pixelbackupcalling"
        minSdk = 31
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = File(keystoreFile!!)
                storePassword = keystorePassword
                // Distinct names: inside this block, keyAlias/keyPassword
                // would resolve to the SigningConfig receiver (null).
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig =
                if (hasReleaseKey) {
                    signingConfigs.getByName("release")
                } else {
                    signingConfigs.getByName("debug")
                }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    compileOnly(project(":stub"))
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.hiddenapibypass)
    testImplementation(libs.junit)
}
