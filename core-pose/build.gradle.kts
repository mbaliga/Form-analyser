plugins {
    kotlin("jvm")
}

// Body landmarks and the plain geometry on them, shared by every sport, plus the short movement
// reviews. The landmark types keep their original package so archery's code and history still line up.
repositories { mavenCentral() }

dependencies {
    testImplementation(kotlin("test"))
}

kotlin { jvmToolchain(21) }
tasks.test { useJUnitPlatform() }
