pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
val sendspinRoot = file(providers.gradleProperty("sendspinSource").orElse("../upstream-mobile-app").get())
require(sendspinRoot.resolve("sendspin-kmp/build.gradle.kts").isFile) {
    "Set -PsendspinSource to the checked-out official Sendspin SDK source directory."
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
    versionCatalogs { create("libs") { from(files(sendspinRoot.resolve("gradle/libs.versions.toml"))) } }
}
rootProject.name = "HAQt-SendspinBridge"
include(":app", ":sendspin-kmp")
project(":sendspin-kmp").projectDir = sendspinRoot.resolve("sendspin-kmp")
