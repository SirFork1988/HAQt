plugins { alias(libs.plugins.androidApplication) }
android {
    namespace = "org.haqt.android"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig {
        applicationId = providers.gradleProperty("haqtApplicationId").orElse("org.example.haqtlocalprototype").get()
        minSdk = 28
        targetSdk = 35
        versionCode = providers.gradleProperty("haqtVersionCode").orElse("3").get().toInt()
        versionName = providers.gradleProperty("haqtVersionName").orElse("0.1.2-alpha-local").get()
        manifestPlaceholders["haqtAppName"] = providers.gradleProperty("haqtAppName").orElse("HAQt").get()
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
dependencies {
    implementation(project(":sendspin-kmp"))
    implementation(libs.ktor.client.okhttp)
}
