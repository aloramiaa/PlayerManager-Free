import org.gradle.api.tasks.testing.logging.TestExceptionFormat

plugins {
    java
    id("com.gradleup.shadow") version "9.6.1"
}

group = providers.gradleProperty("group").get()
version = providers.gradleProperty("version").get()

val paperApiVersion = providers.gradleProperty("paperApiVersion").get()

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(17)
    }
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/") {
        name = "papermc"
    }
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:$paperApiVersion")

    implementation("org.xerial:sqlite-jdbc:3.55.0.0")
    implementation("com.google.code.gson:gson:2.15.0")
    runtimeOnly("org.slf4j:slf4j-nop:2.0.17")

    testImplementation("io.papermc.paper:paper-api:$paperApiVersion")
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.processResources {
    // Track the version so a version bump alone re-runs resource expansion.
    inputs.property("pluginVersion", project.version)

    filesMatching(listOf("paper-plugin.yml", "plugin.yml", "compatibility.yml")) {
        expand(
            "version" to project.version,
            "supportedServerMin" to providers.gradleProperty("supportedServerMin").get(),
            "supportedServerMax" to providers.gradleProperty("supportedServerMax").get(),
            "minJava" to providers.gradleProperty("minJava").get()
        )
    }
}

tasks.shadowJar {
    archiveBaseName = "PlayerManager-Free"
    archiveClassifier = ""
    archiveVersion = project.version.toString()

    relocate("com.google.gson", "dev.aloramia.playermanager.libs.gson")

    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
    mergeServiceFiles()
}

tasks.jar {
    enabled = false
}

tasks.build {
    dependsOn(tasks.shadowJar)
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("failed", "skipped")
        exceptionFormat = TestExceptionFormat.FULL
        showStandardStreams = false
    }
}
