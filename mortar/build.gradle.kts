plugins {
    alias(libs.plugins.kotlin.jvm)
    `maven-publish`
}

dependencies {
    // Mortar is shaded into its consumers, so paper-api must not be dragged along with it -
    // the server already has it, and a second copy on a plugin's classpath is a class-loading
    // problem waiting to happen.
    compileOnly(libs.paper.api)
    compileOnly(libs.jetbrains.annotations)

    // No kotlin-stdlib dependency declared on purpose. Every consumer is already a Kotlin plugin
    // resolving the stdlib through Paper's library loader, and declaring it here would publish a
    // transitive dependency that fights whichever version they pinned.
    compileOnly(kotlin("stdlib"))

    testImplementation(libs.paper.api)
    testImplementation(kotlin("stdlib"))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

kotlin {
    jvmToolchain(21)
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
    withSourcesJar()
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])

            // Spelled out rather than left to default to the project name, since this is what a
            // consumer sees in their dependency tree and in any tooling that reads the POM.
            pom {
                name.set("Mortar")
                description.set(
                    "Config reading for Paper plugins that reports problems instead of throwing"
                )
                url.set("https://github.com/Glance-Studios/Mortar")
                developers {
                    developer {
                        id.set("glance")
                        name.set("Glance Studios")
                    }
                }
                scm {
                    url.set("https://github.com/Glance-Studios/Mortar")
                    connection.set("scm:git:https://github.com/Glance-Studios/Mortar.git")
                    developerConnection.set("scm:git:ssh://git@github.com/Glance-Studios/Mortar.git")
                }
            }
        }
    }
    repositories {
        // Only added when credentials exist - Gradle fails a credentialed repository outright if
        // they are missing, even for a task that never reaches it. Same guard as Motif's.
        val gprUser = project.findProperty("gpr.user") as String? ?: System.getenv("GPR_USER")
        val gprKey = project.findProperty("gpr.key") as String? ?: System.getenv("GPR_TOKEN")
        if (gprUser != null && gprKey != null) {
            maven {
                name = "GitHubPackages"
                url = uri("https://maven.pkg.github.com/Glance-Studios/Mortar")
                credentials {
                    username = gprUser
                    password = gprKey
                }
            }
        }
    }
}

tasks.test {
    useJUnitPlatform()
}
