plugins {
    java
    id("org.springframework.boot") version "4.1.2"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.thanh"
version = "0.0.1-SNAPSHOT"
description = "cinetogether"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

extra["springModulithVersion"] = "2.1.1"

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-websocket")
    implementation("org.flywaydb:flyway-database-postgresql")
    // Server SDK of LiveKit (the media server of camera and microphone): makes the room access tokens and removes people from a call.
    implementation("io.livekit:livekit-server:0.10.0")
    implementation("org.springframework.modulith:spring-modulith-observability-api")
    implementation("org.springframework.modulith:spring-modulith-starter-core")
    developmentOnly("org.springframework.boot:spring-boot-devtools")
    runtimeOnly("org.postgresql:postgresql")
    runtimeOnly("org.springframework.modulith:spring-modulith-actuator")
    runtimeOnly("org.springframework.modulith:spring-modulith-observability-core")
    runtimeOnly("org.springframework.modulith:spring-modulith-runtime")
    testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
    testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")
    testImplementation("org.springframework.boot:spring-boot-starter-flyway-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-starter-validation-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-websocket-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.springframework.modulith:spring-modulith-starter-test")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

dependencyManagement {
    imports {
        mavenBom("org.springframework.modulith:spring-modulith-bom:${property("springModulithVersion")}")
    }
}

tasks.withType<Test> {
    // Tests must not depend on a developer's backend/.env. The JWT decoder only reads this URL lazily, so a
    // placeholder is enough (no test contacts Supabase).
    environment("SUPABASE_URL", "https://test-project.invalid")
    // The public rooms are limited per client address; the tests share one address, so their limit is set far out of reach.
    // PublicRoomsRateLimitTests sets its own small limit.
    systemProperty("app.rate-limit.public-rooms.max-requests", "100000")
    // The background jobs of the rooms stay off in tests, so they do not change rooms under a test's feet; each test that needs one
    // turns it on itself, or calls it directly.
    // The limits per user on creating, joining and the media token are set out of reach too; RoomsRateLimitTests sets its own small ones.
    systemProperty("app.rate-limit.rooms.create.max-requests", "100000")
    systemProperty("app.rate-limit.rooms.entry.max-requests", "100000")
    systemProperty("app.watch-party.sweeper.enabled", "false")
    systemProperty("app.watch-party.chat-cleanup.enabled", "false")
    systemProperty("app.watch-party.detach-retry.enabled", "false")
    // A fixed media server setting, so a developer's backend/.env (which holds the real keys) never reaches a test. The address is never contacted.
    systemProperty("app.media.livekit.url", "wss://media.test.invalid")
    systemProperty("app.media.livekit.api-key", "test-key")
    systemProperty("app.media.livekit.api-secret", "test-secret-that-is-long-enough-for-hs256")
}

// The load tests (tag "load", package ...load) start a separate server process and many clients; they take minutes and print numbers
// instead of a verdict, so the normal test task leaves them out and `./gradlew loadTest` runs them (docs/development/watch-party-plan.md 6.2).
tasks.test {
    useJUnitPlatform {
        excludeTags("load")
    }
}

tasks.register<Test>("loadTest") {
    description = "Runs the load tests against a separate server process."
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnitPlatform {
        includeTags("load")
    }
    // The load tests are never "up to date": every run measures again.
    outputs.upToDateWhen { false }
    testLogging {
        showStandardStreams = true
        events("failed")
    }
    // Settings of the server under test and of the scenarios, passed on as -Dload.x=y (see the load package).
    systemProperties(System.getProperties().filterKeys { it.toString().startsWith("load.") }.mapKeys { it.key.toString() })
}
