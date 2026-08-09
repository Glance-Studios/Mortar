# Mortar

Config reading for Paper plugins: strict where it matters, forgiving where it should be, and it
tells you what you got wrong.

Mortar reads YAML into typed config and collects every problem as a message you can show someone,
rather than throwing on the first one. A bad entry is skipped and named; everything else still
loads, so one mistyped key costs one pickup rather than the whole file.

```kotlin
val kind = section.read("kind 'coin'", problems) {
    Kind(
        item = string("item"),
        respawn = duration("respawn", or = 3.minutes),
        weight = int("weight", or = 1),
        variants = objects("variants", noun = "variant") { Variant(string("item"), double("weight")) },
    )
}
```

Two severities, and the difference is the point. `warn` records a problem and carries on with a
fallback. `fail` abandons that entry and moves to the next one. A missing required key fails; an
unrecognised enum warns and uses the default.

Unknown keys are detected for free. Every accessor records the key it read, so anything left over
was never asked for:

```
kind 'coin': unknown key 'wieght' - did you mean 'weight'?
kind 'gem': 'weight' should be a whole number but was a list
kind 'ruby': missing 'item'
```

## What else is in here

**`YamlEdit`** changes a single value in a file without reformatting it. A text transform over lines
rather than a parse, so comments, alignment and the file's own indent width all survive. Scalars at
a known path only - it returns null rather than guessing, because a refusal costs a copy-paste and a
bad guess costs the file.

**`ConfigMigration`** brings an installed config up to date with the one shipped in the jar. Writes
the shipped file, re-applies the admin's values, keeps a `.bak`. Options added since they installed
arrive with their comments intact.

**`Problems`** renders a warning for chat, pulling the subject out in white and making any suggested
command clickable.

**`ConfigNode`** is why the tests need no running server. The reader takes a node rather than a
`ConfigurationSection`, so a bare `Map` from `getMapList` reads through exactly the same code.

## Using it

```kotlin
repositories {
    maven("https://maven.pkg.github.com/Glance-Studios/Mortar") {
        credentials {
            username = providers.gradleProperty("gpr.user").orNull
            password = providers.gradleProperty("gpr.key").orNull
        }
    }
}

dependencies {
    implementation("com.glance.mortar:mortar:0.1.0")
}
```

GitHub Packages needs a token even for public reads, so consumers want `gpr.user` and `gpr.key` in
their `~/.gradle/gradle.properties`, or `GPR_USER` and `GPR_TOKEN` in the environment.

Mortar is meant to be shaded into the plugin that uses it. It declares no `kotlin-stdlib` and no
`paper-api` of its own: the server already has one and every consumer is already resolving the
other, and a second copy of either on a plugin's classpath is a class-loading problem waiting to
happen.

## Publishing

```
./gradlew publishMavenPublicationToGitHubPackagesRepository -Pgpr.user=<user> -Pgpr.key=<token>
```

The repository is only registered when credentials are present, since Gradle fails a credentialed
repository outright when they are missing - even for a task that never reaches it.

## Building

Java 21. `./gradlew build` runs the tests, which need no server.
