plugins {
    idea
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.runtime)
    alias(libs.plugins.koin.compiler)
}

group = "life.xchange"
version = "2.7.2"

repositories {
    mavenCentral()
}

dependencies {
    implementation(kotlin("stdlib"))

    implementation(libs.apache.commons.cli)
    implementation(libs.apache.commons.csv)
    implementation(libs.apache.commons.text)
    implementation(libs.codroid.textmate)
    implementation(libs.codroid.oniguruma)
    implementation(libs.diffutils)
    implementation(libs.flatlaf)
    implementation(libs.h2.database)
    implementation(libs.hikari)
    implementation(libs.jetbrains.annotations)
    implementation(libs.kaml)
    implementation(libs.kotlinx.datetime)
    implementation(libs.ksoup.core)
    implementation(libs.ksoup.kotlinx.io)
    implementation(libs.lanterna)
    implementation(libs.okhttp)
    implementation(libs.slf4j.nop)

    implementation(libs.exposed.core)
    implementation(libs.exposed.dao)
    implementation(libs.exposed.jdbc)
    implementation(libs.exposed.json)

    implementation(platform(libs.koin.bom))
    implementation(libs.koin.core)
    implementation(libs.koin.annotations)

    implementation(libs.serialization.core)
    implementation(libs.serialization.json)

    testImplementation(kotlin("test"))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.koin.test)
    testImplementation(libs.koin.test.junit5)
    testImplementation(libs.mockk)
}

tasks.test {
    useJUnitPlatform()
}

kotlin {
    jvmToolchain(17)
}

val mainKt = "life.xchange.MainKt"
val generatedVersionDir = layout.buildDirectory.dir("generated-version")
val propertiesFilename = "loader.properties"

sourceSets {
    main {
        kotlin {
            output.dir(generatedVersionDir)
        }
    }
}

idea {
    module {
        isDownloadSources = true
        isDownloadJavadoc = true
    }
}

koinCompiler {
    // set to true to get a look at what koin thinks it's doing
    userLogs = false
}

application {
    mainClass = mainKt
}

tasks.named<Jar>("jar") {
    archiveClassifier = "slim"
}

tasks.register<Jar>("fatJar") {
    group = "build"
    description = "Assembles a jar archive containing the classes and their dependencies"
    dependsOn("jar")

    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest {
        attributes("Main-Class" to mainKt)
    }
    from(configurations.runtimeClasspath.get().map(::zipTree))
    with(tasks["jar"] as CopySpec)
}

tasks.named("assemble") {
    dependsOn("fatJar", "jpackage")
}

tasks.withType<ProcessResources> {
    filesMatching("**/*.properties") {
        expand("version" to project.version)
    }
}

val currentOs: org.gradle.internal.os.OperatingSystem = org.gradle.internal.os.OperatingSystem.current()

val macAppName = "life.xchange.modloader"
val safeName = "x-change-life-mod-loader"
val shortName = "XCL Mod Loader"
val longName = "X-Change Life Mod Loader"
val vendor = "X-Change Life"
val iconPath = "src/main/resources/icon.${when {
    currentOs.isWindows -> "ico"
    currentOs.isMacOsX -> "icns"
    else -> "png"
}}"

runtime {
    modules = listOf("jdk.crypto.cryptoki")
    additive = true

    jpackage {
        val osSpecificLauncherOptions = when {
            currentOs.isMacOsX -> listOf(
                "--mac-package-identifier", macAppName,
                "--mac-package-name", shortName,
            )
            else -> emptyList()
        }

        imageName = longName
        imageOptions = listOf(
            "--vendor", vendor,
            "--icon", iconPath,
        ) + osSpecificLauncherOptions

        val osSpecificInstallerOptions = when {
            currentOs.isWindows -> listOf(
                "--win-per-user-install",
                "--win-dir-chooser",
                "--win-menu",
                "--win-shortcut",
                "--win-shortcut-prompt",
                "--win-upgrade-uuid", "ba2e1902-743d-45cd-8b72-e82f7a2b8830",
            )
            currentOs.isLinux -> listOf(
                "--linux-package-name", safeName,
                "--linux-shortcut",
            )
            else -> emptyList()
        }

        installerName = safeName
        installerOptions = listOf(
            "--vendor", vendor,
            "--icon", iconPath,
            "--app-version", "$version",
            "--verbose",
        ) + osSpecificInstallerOptions
    }
}

tasks.register<Zip>("zipApp") {
    group = "build"
    description = "Assembles a zip archive of the jpackage image for this operating system"
    dependsOn("jpackageImage")

    val distName: String
    val zipName: String
    val builtDir: String
    when {
        currentOs.isMacOsX -> {
            distName = "mac"
            zipName = "$shortName.app"
            builtDir = "jpackage/$longName.app"
        }
        currentOs.isWindows -> {
            distName = "windows"
            zipName = longName
            builtDir = "jpackage/$longName"
        }
        currentOs.isLinux -> {
            distName = "linux"
            zipName = safeName
            builtDir = "jpackage/$longName"
        }
        else -> return@register
    }

    destinationDirectory = layout.buildDirectory.dir("artifacts")
    archiveFileName = "x-change-life-mod-loader-$distName-${project.version}.zip"

    into(zipName) {
        from(layout.buildDirectory.dir(builtDir))
    }
}

tasks.named("jpackage") {
    mustRunAfter("zipApp")
}
