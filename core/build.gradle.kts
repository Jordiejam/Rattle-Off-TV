import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

// Android can't run newer bytecode than this.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget = JvmTarget.JVM_17 }
}

dependencies {
    api(libs.ktor.server.cio)
    implementation(libs.ktor.server.websockets)
    implementation(libs.serialization.json)
    implementation(libs.zxing.core)

    testImplementation(kotlin("test"))
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.websockets)
}

// Each folder is a pack. Quizzes are known by file name alone, so that moving one to another pack keeps its scores.
val quizFiles = rootProject.fileTree("quizzes") { include("*/*.json") }

// The web pages, pictures, quizzes and lists are packed into the jar, so the APK carries them too.
// Folders inside a jar can't be listed, hence the index.
tasks.processResources {
    from(rootProject.file("web")) { into("web") }
    from(rootProject.file("pictures")) { into("pictures") }
    from(rootProject.file("lists")) { into("lists") }
    from(quizFiles.files) {
        into("quizzes")
        duplicatesStrategy = DuplicatesStrategy.FAIL
    }
    val names = quizFiles.files.map { it.name }.sorted()
    inputs.property("quizNames", names)
    val index = destinationDir.resolve("quizzes/index.txt")
    doLast { index.apply { parentFile.mkdirs() }.writeText(names.joinToString("\n")) }
}

tasks.test {
    useJUnitPlatform()
}
