plugins {
    id("net.fabricmc.fabric-loom") version "1.17.20"
    java
}

version = "${property("mod_version")}+mc${property("minecraft_version")}"
group = property("maven_group").toString()

base {
    archivesName.set(property("archives_base_name").toString())
}

repositories {
    maven("https://maven.fabricmc.net/")
    mavenCentral()
}

dependencies {
    // 26.1+ ships unobfuscated, so no mappings are needed.
    minecraft("com.mojang:minecraft:${property("minecraft_version")}")
    implementation("net.fabricmc:fabric-loader:${property("fabric_loader_version")}")
    implementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_version")}")

    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
    withSourcesJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 25
    options.encoding = "UTF-8"
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("fabric.mod.json") {
        expand("version" to project.version)
    }
}

// Mod Menu's API is compiled against small stand-ins (src/main/java/com/terraformersmc);
// the real classes come from Mod Menu at runtime, so the stand-ins stay out of the jar.
tasks.jar {
    exclude("com/terraformersmc/**")
}

tasks.test {
    useJUnitPlatform()
}
