pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositories { google(); mavenCentral(); flatDir { dirs(rootDir.resolve("third_party")) } }
}
rootProject.name = "AndroidFlow"
include(":core", ":app")
