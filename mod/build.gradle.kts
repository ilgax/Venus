plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    kotlin("plugin.compose")
    id("org.jlleitschuh.gradle.ktlint")
    id("net.fabricmc.fabric-loom") version "1.18.3"
    id("maven-publish")
    id("org.jetbrains.kotlinx.kover")
}

repositories {
    mavenCentral()
    maven("https://maven.fabricmc.net/")
    // androidx artifacts (the Compose runtime) are only published here.
    google()
}

val minecraftVersion = "26.3"
val fabricLoaderVersion = "0.19.5"
val fabricApiVersion = "0.162.0+26.3"
val fabricLanguageKotlinVersion = "1.14.1+kotlin.2.4.20"
val twelveMonkeysVersion = "3.15.2"
val composeRuntimeVersion = "1.13.0"

dependencies {
    minecraft("com.mojang:minecraft:$minecraftVersion")
    implementation("net.fabricmc:fabric-loader:$fabricLoaderVersion")
    implementation("net.fabricmc.fabric-api:fabric-api:$fabricApiVersion")
    implementation("net.fabricmc:fabric-language-kotlin:$fabricLanguageKotlinVersion")
    compileOnly("org.apache.logging.log4j:log4j-api:2.25.2")
    compileOnly("org.apache.logging.log4j:log4j-core:2.25.2")
    implementation(project(":common"))
    implementation(project(":backend"))
    // Java bindings only: HarfBuzz itself ships inside the FreeType library Minecraft already loads.
    implementation("org.lwjgl:lwjgl-harfbuzz:3.4.3")
    include("org.lwjgl:lwjgl-harfbuzz:3.4.3")
    // WebP decoding for Modrinth icons and gallery images; include isn't transitive, so each jar is listed.
    implementation("com.twelvemonkeys.imageio:imageio-webp:$twelveMonkeysVersion")
    listOf(
        "com.twelvemonkeys.imageio:imageio-webp",
        "com.twelvemonkeys.imageio:imageio-core",
        "com.twelvemonkeys.imageio:imageio-metadata",
        "com.twelvemonkeys.common:common-lang",
        "com.twelvemonkeys.common:common-io",
        "com.twelvemonkeys.common:common-image",
    ).forEach { include("$it:$twelveMonkeysVersion") }
    // Compose runtime only (no Compose UI): drives the node tree behind ComposePage. Kotlin's stdlib and
    // coroutines come from Fabric Language Kotlin at runtime, so they are excluded here. Its small
    // support jars are bundled explicitly because include isn't transitive.
    implementation("androidx.compose.runtime:runtime-desktop:$composeRuntimeVersion") {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
        exclude(group = "org.jetbrains.kotlinx")
    }
    listOf(
        "androidx.compose.runtime:runtime-desktop:$composeRuntimeVersion",
        "androidx.compose.runtime:runtime-annotation-jvm:$composeRuntimeVersion",
        "androidx.collection:collection-jvm:1.6.0",
        "androidx.annotation:annotation-jvm:1.9.1",
        "org.jspecify:jspecify:1.0.0",
    ).forEach { include(it) }
    testImplementation(kotlin("test"))
    testImplementation("io.mockk:mockk:1.13.10")
}

kotlin {
    jvmToolchain(25)
}

sourceSets {
    main {
        java {
            srcDir("src/main/java")
        }
    }
}

tasks.processResources {
    val props = mapOf("version" to project.version)
    inputs.properties(props)
    filesMatching("fabric.mod.json") {
        expand(props)
    }
}

tasks.jar {
    archiveBaseName = "venus-mod"
    from(
        zipTree(
            project(":common")
                .tasks.jar
                .get()
                .archiveFile,
        ),
    )
    from(
        zipTree(
            project(":backend")
                .tasks.jar
                .get()
                .archiveFile,
        ),
    )
    // The control gallery is for development runs only (F7 in runClient); release jars leave it out.
    exclude("dev/ilgax/venus/client/ui/gallery/**")
}

tasks.withType<JavaCompile> {
    options.compilerArgs.add("-Xlint:-unchecked")
}

val deployDir: String? = findProperty("venus.deploy.modDir") as? String
if (deployDir != null) {
    tasks.register<Copy>("deploy") {
        from(layout.buildDirectory.file("libs/venus-mod-${project.version}.jar"))
        into(deployDir)
        dependsOn(tasks.jar)
    }
    tasks.jar { finalizedBy("deploy") }
}

val fabricServerDeployDir: String? = findProperty("venus.deploy.fabricServerModDir") as? String
if (fabricServerDeployDir != null) {
    tasks.register<Copy>("deployFabricServer") {
        from(layout.buildDirectory.file("libs/venus-mod-${project.version}.jar"))
        into(fabricServerDeployDir)
        dependsOn(tasks.jar)
        doFirst {
            delete(fileTree(fabricServerDeployDir) { include("venus-mod-*.jar") })
        }
    }
    tasks.jar { finalizedBy("deployFabricServer") }
}

loom {
    runConfigs.all {
        ideConfigGenerated(true)
        runDir = "run"
    }
}

tasks.withType<Test>().configureEach {
    systemProperty("net.bytebuddy.experimental", "true")
    systemProperty("venus.gallery.dir", file("src/test/resources/gallery").absolutePath)
    systemProperty(
        "venus.gallery.out",
        layout.buildDirectory
            .dir("gallery")
            .get()
            .asFile.absolutePath,
    )
}

// Saves the gallery screenshots as the new references, accepting a changed look on purpose.
tasks.register<Test>("updateGallery") {
    description = "Saves the gallery screenshots as the new reference images."
    group = "verification"
    testClassesDirs =
        sourceSets.test
            .get()
            .output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter { includeTestsMatching("*GalleryScreenshotTest") }
    systemProperty("venus.gallery.update", "true")
    outputs.upToDateWhen { false }
}
