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
    // J2534 DLL access goes through scanner-bridge (32-bit process), not JNA in-process.
    implementation(compose.desktop.currentOs)
    implementation(compose.material)
    implementation(compose.foundation)
    implementation(compose.ui)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    testImplementation(kotlin("test"))
}

// Build the bridge JAR before running the desktop app so BridgeClient can find it.
afterEvaluate {
    tasks.findByName("run")?.dependsOn(":scanner-bridge:jar")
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
