plugins { alias(libs.plugins.androidApplication) }
android {
    namespace = "org.haqt.android"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig {
        applicationId = providers.gradleProperty("haqtApplicationId").orElse("org.example.haqtlocalprototype").get()
        minSdk = 28
        targetSdk = 35
        versionCode = providers.gradleProperty("haqtVersionCode").orElse("12").get().toInt()
        versionName = providers.gradleProperty("haqtVersionName").orElse("0.1.11-alpha-local").get()
        manifestPlaceholders["haqtAppName"] = providers.gradleProperty("haqtAppName").orElse("HAQt").get()
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
dependencies {
    implementation(project(":sendspin-kmp"))
    implementation(libs.ktor.client.okhttp)
    // The local SDK bridge runs state collection on Dispatchers.Main. The Android
    // dispatcher is a separate artifact, not supplied by coroutines-core.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:"+libs.versions.kotlinx.coroutines.get())
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
