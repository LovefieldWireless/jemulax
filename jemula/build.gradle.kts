// The DES kernel: event scheduler, event list, timers, statistics/plotting.
// Source stays at src/ and test/ (not the Maven-conventional src/main/java) -
// moving ~30 files for a cosmetic layout change isn't worth the diff noise
// this early; revisit if/when it actually causes friction.

plugins {
    `java-library` // needed for `api(...)` below - :engine consumes these transitively
}

sourceSets {
    main {
        java.setSrcDirs(listOf("src"))
    }
    test {
        java.setSrcDirs(listOf("test"))
    }
}

dependencies {
    // `api`, not `implementation`: the :engine subproject (jemula802) uses
    // classes from all four of these directly (JFreeChart-based plotting,
    // commons-io's FileDeleteStrategy in JE802Starter, xstream), so they
    // need to flow through the project(":kernel") dependency transitively.
    api("org.jfree:jfreechart:1.5.3")
    api("org.jfree:jcommon:1.0.23")
    api("commons-io:commons-io:2.14.0")
    api("com.thoughtworks.xstream:xstream:1.3.1")
    // JUnit 5 + Mockito come from the root build's `subprojects` block, so
    // both modules stay on the same versions.
}

tasks.jar {
    destinationDirectory.set(layout.projectDirectory.dir("dist"))
    archiveFileName.set("jemula.jar")
}
