import org.gradle.api.tasks.testing.logging.TestExceptionFormat

plugins {
    java
    id("com.gradleup.shadow") version "9.6.1"
}

group = providers.gradleProperty("group").get()
version = providers.gradleProperty("version").get()

val paperApiVersion = providers.gradleProperty("paperApiVersion").get()
val iconSourceDir = layout.projectDirectory.dir("icon-exports-x32")
val generatedIconIndexDir = layout.buildDirectory.dir("generated/icon-index")

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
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

val generateIconIndex by tasks.registering {
    description = "Builds the icon lookup index from the exported item PNGs."
    inputs.dir(iconSourceDir)
    outputs.dir(generatedIconIndexDir)

    doLast {
        val iconFiles = iconSourceDir.asFile.listFiles { file -> file.isFile && file.extension == "png" }
            ?.sortedBy { it.name }
            ?: emptyList()
        val escapedNames = iconFiles.joinToString(",\n") { file ->
            "    \"" + file.name.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        }
        val json = "{\n  \"count\": ${iconFiles.size},\n  \"files\": [\n$escapedNames\n  ]\n}\n"
        val output = generatedIconIndexDir.get().file("web/icons/index.json").asFile
        output.parentFile.mkdirs()
        output.writeText(json)
    }
}

sourceSets {
    main {
        resources.srcDir(generatedIconIndexDir)
    }
}

tasks.processResources {
    dependsOn(generateIconIndex)
    // Track the version so a version bump alone re-runs resource expansion.
    inputs.property("pluginVersion", project.version)

    from(iconSourceDir) {
        into("web/icons")
    }

    filesMatching("paper-plugin.yml") {
        expand("version" to project.version)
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
