import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import io.papermc.hangarpublishplugin.model.Platforms

plugins {
    java
    id("com.gradleup.shadow") version "9.6.1"
    id("io.papermc.hangar-publish-plugin") version "0.1.4"
    id("com.modrinth.minotaur") version "2.10.0"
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
    maven("https://maven.playpro.com/") {
        name = "playpro"
    }
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:$paperApiVersion")
    // Optional CoreProtect integration (Player Logs). Compile-only: the real plugin is provided by the server.
    compileOnly("net.coreprotect:coreprotect:24.1")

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

// Modrinth auto-publish (same trigger as Hangar: GitHub Releases, see .github/workflows/publish.yml).
// MODRINTH_TOKEN comes from a repository secret in CI; locally, set it as an env var. Never commit it.
modrinth {
    token.set(providers.environmentVariable("MODRINTH_TOKEN"))
    projectId.set("playermanager-free")
    versionNumber.set(project.version.toString())
    versionType.set("release")
    changelog.set(
        providers.environmentVariable("RELEASE_CHANGELOG")
            .orElse("See the corresponding GitHub release for changelog.")
    )
    uploadFile.set(tasks.shadowJar)
    gameVersions.set(providers.gradleProperty("modrinthGameVersions").map {
        it.split(",").map(String::trim)
    })
    loaders.set(providers.gradleProperty("modrinthLoaders").map {
        it.split(",").map(String::trim)
    })
}

hangarPublish {
    publications.register("plugin") {
        version.set(project.version.toString())
        // Publishes only via GitHub Releases (see .github/workflows/publish.yml) -> Release channel.
        channel.set("Release")
        id.set("PlayerManager-Free")
        apiKey.set(providers.environmentVariable("HANGAR_API_TOKEN"))
        changelog.set(
            providers.environmentVariable("RELEASE_CHANGELOG")
                .orElse("See the corresponding GitHub release for changelog.")
        )
        platforms {
            register(Platforms.PAPER) {
                // The plain `jar` task is disabled in this project; the shadow jar is the distributable.
                jar.set(tasks.shadowJar.flatMap { it.archiveFile })
                val versions = providers.gradleProperty("paperVersion")
                    .map { it.split(",").map(String::trim) }
                platformVersions.set(versions)
                // No plugin dependencies to declare. Add hangar("...") / url("...") here if that changes.
            }
        }
    }
}
