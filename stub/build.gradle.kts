// Compile-only stubs for hidden framework APIs (IActivityManager,
// IInstrumentationWatcher, UiAutomationConnection), adapted from
// Essentials' stub module (MIT). compileOnly: the real classes come
// from the framework at runtime, nothing here ships in the APK.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "stub"
    compileSdk = 37

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        aidl = true
    }
}
