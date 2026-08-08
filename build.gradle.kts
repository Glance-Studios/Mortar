plugins {
    alias(libs.plugins.kotlin.jvm) apply false
}

subprojects {
    group = "com.glance.mortar"
    version = "0.1.0"

    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
    }
}
