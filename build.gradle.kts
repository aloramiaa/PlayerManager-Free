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
    maven("https://jitpack.io") {
        name = "jitpack"
    }
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:$paperApiVersion")
    // Optional CoreProtect integration (Player Logs). Compile-only: the real plugin is provided by the server.
    compileOnly("net.coreprotect:coreprotect:24.1")
    // Optional Vault economy integration. Compile-only; Vault + an economy provider come from the server.
    compileOnly("com.github.MilkBowl:VaultAPI:1.7")
    // Optional LuckPerms integration (read-only groups card). Compile-only; from Maven Central.
    // Note: the SkinsRestorer API jar targets Java 25 and cannot be compiled against here —
    // that integration is resolved reflectively in SkinsRestorerHook instead.
    compileOnly("net.luckperms:api:5.4")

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

    // SQLite JDBC bundles a native library for ~20 platform/ABI combinations.
    // That alone was 20.8 MB of the v2.1.0 jar and pushed it past Hangar's
    // 21 MB upload limit (the v2.1.0 publish failure). Ship only the natives
    // this project actually runs on: Linux servers (glibc + musl/Alpine),
    // Windows servers, and macOS dev machines. If a sqlite-jdbc update adds
    // new platform dirs, verifyJarSize below fails the build until this list
    // is revisited.
    exclude(
        "org/sqlite/native/FreeBSD/**",
        "org/sqlite/native/Linux/arm/**",
        "org/sqlite/native/Linux/armv6/**",
        "org/sqlite/native/Linux/armv7/**",
        "org/sqlite/native/Linux/ppc64/**",
        "org/sqlite/native/Linux/riscv64/**",
        "org/sqlite/native/Linux/x86/**",
        "org/sqlite/native/Linux-Musl/x86/**",
        "org/sqlite/native/Windows/aarch64/**",
        "org/sqlite/native/Windows/armv7/**",
        "org/sqlite/native/Windows/x86/**"
    )
    mergeServiceFiles()
}

// Fails the build before CI uploads if the shadow jar grows too large again.
// Hangar rejects files over 21 MB; the guard keeps headroom for every platform.
val maxJarSizeMb = providers.gradleProperty("maxJarSizeMb").map(String::toInt).getOrElse(12)
val verifyJarSize = tasks.register("verifyJarSize") {
    dependsOn(tasks.shadowJar)
    val jarFile = tasks.shadowJar.flatMap { it.archiveFile }
    doLast {
        val file = jarFile.get().asFile
        val sizeMb = file.length().toDouble() / (1024.0 * 1024.0)
        if (sizeMb > maxJarSizeMb) {
            throw GradleException(
                "Shadow jar is %.1f MB, over the %d MB limit (maxJarSizeMb in gradle.properties). ".format(sizeMb, maxJarSizeMb) +
                    "Hangar rejects uploads over 21 MB — slim the jar first (see the SQLite natives " +
                    "exclusions in build.gradle.kts)."
            )
        }
        logger.lifecycle("Shadow jar size: %.1f MB (limit %d MB)".format(sizeMb, maxJarSizeMb))
    }
}

tasks.jar {
    enabled = false
}

tasks.build {
    dependsOn(tasks.shadowJar, verifyJarSize)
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
