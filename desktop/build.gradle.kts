plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

dependencies {
    implementation(project(":core"))
}

application {
    mainClass = "rattleoff.MainKt"
}

// Running from the project serves web/ straight from disk: edit, then refresh the browser.
tasks.named<JavaExec>("run") {
    workingDir = rootDir
    systemProperty("rattleoff.web", rootProject.file("web").path)
}
