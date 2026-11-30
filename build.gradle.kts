plugins {
    java
}

group = "fun.applecube"
version = "1.0.0"

java {
    // BetterModel 3.6 ships Java 25 class files, so the plugin cannot target anything lower.
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://jitpack.io") { content { includeGroup("com.github.MilkBowl") } }
    maven("https://repo.rosewooddev.io/repository/public/") { content { includeGroup("org.black_ixx") } }
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    compileOnly("io.github.toxicity188:bettermodel-bukkit-api:3.6.0")
    compileOnly("com.github.MilkBowl:VaultAPI:1.7.1") { isTransitive = false }
    compileOnly("org.black_ixx:playerpoints:3.3.5") { isTransitive = false }

    testImplementation("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks {
    compileJava {
        options.encoding = "UTF-8"
        options.compilerArgs.add("-Xlint:all,-processing,-serial")
    }
    compileTestJava { options.encoding = "UTF-8" }
    processResources {
        filteringCharset = "UTF-8"
        inputs.property("version", project.version)
        filesMatching("plugin.yml") { expand("version" to project.version) }
    }
    test { useJUnitPlatform() }
    jar { archiveFileName = "AppleRoulette.jar" }
}
