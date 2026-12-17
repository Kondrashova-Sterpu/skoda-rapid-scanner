import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":scanner-common"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material)
    implementation(compose.foundation)
    implementation(compose.ui)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("net.java.dev.jna:jna:5.15.0")
    testImplementation(kotlin("test"))
}

compose.desktop {
    application {
        mainClass = "ru.home.skoda.scanner.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "SkodaRapidScanner"
            packageVersion = "1.0.0"
            description = "Skoda Rapid 2018 diagnostic mini-app (Scanmatik J2534)"
            vendor = "домашние поделки"
        }
    }
}

tasks.test {
    useJUnitPlatform()
}
