pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositories {
        google()
        // Espelho oficial do Google para o Maven Central, só para os arquivos grandes de teste (o Central limita os downloads no CI)
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { content { includeGroup("org.robolectric") } }
        mavenCentral()
    }
}
rootProject.name = "NekoMusic"
include(":app")
