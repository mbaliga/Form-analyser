plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

// One training session, whatever the sport: its segments, what was done in them, and the versioned
// document stored in `sport_session.detailsJson`. Pure JVM and clock-injected, so timers and undo are
// tested without a device.
repositories { mavenCentral() }

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    testImplementation(kotlin("test"))
}

kotlin { jvmToolchain(21) }
tasks.test { useJUnitPlatform() }
