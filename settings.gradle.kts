pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/")
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "skycapital-mod"

// One jar per Minecraft version: shared code in src/, the few lines that differ in versions/<version>/.
for (line in listOf("26.2", "26.3", "26.4")) {
    include("mc$line")
    project(":mc$line").apply {
        projectDir = file("versions/$line")
        buildFileName = "../../mod.gradle.kts"
    }
}
