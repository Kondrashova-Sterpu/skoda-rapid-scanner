pluginManagement {
    repositories {
        google()
        maven {
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    // Auto-download JDK 17 for scanner-bridge while desktop stays on 21.
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.8.0"
}

rootProject.name = "skoda-rapid-scanner"

dependencyResolutionManagement {
    repositories {
        google()
        maven {
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
    }
}

include("scanner-common")
include("scanner-bridge")
include("scanner-desktop")
