plugins {
    kotlin("jvm")
    application
}

kotlin {
    // Bytecode is bitness-agnostic; launch the JAR with a *32-bit* JRE on Windows.
    // Build with whatever JDK the machine has (21 here); runtime must be x86.
    jvmToolchain(21)
}

application {
    mainClass.set("ru.home.skoda.scanner.bridge.BridgeMainKt")
}

dependencies {
    implementation("net.java.dev.jna:jna:5.15.0")
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}

tasks.named<Jar>("jar") {
    archiveBaseName.set("scanner-bridge")
    archiveVersion.set("1.0.0")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest {
        attributes["Main-Class"] = "ru.home.skoda.scanner.bridge.BridgeMainKt"
    }
    from({
        configurations.runtimeClasspath.get().filter { it.name.endsWith(".jar") }.map { zipTree(it) }
    })
}
