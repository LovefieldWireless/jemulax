// The 802.11 engine: PHY/MAC layers, algorithms, stations, visualization.
// Depends on :kernel (the DES scheduler + statistics base classes every
// simulation object extends). Source stays at src/ (see :kernel's build file
// for why we're not moving to src/main/java yet).

plugins {
    application
}

application {
    mainClass.set("emulator.JE802Starter")
}

// The browser console natively: `./gradlew :engine:console` serves the same
// page the Docker image serves, at http://localhost:8080/ (another port with
// -Pport=...), and opens it in the browser. Runs, timelines and results are
// all there; stop it with Ctrl+C.
tasks.register<JavaExec>("console") {
    group = "application"
    description = "Start the browser console on http://localhost:8080/ and open it."
    mainClass.set("console.JE802WebConsole")
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = projectDir
    args((project.findProperty("port") ?: "8080").toString())
}

sourceSets {
    main {
        java.setSrcDirs(listOf("src"))
        // The browser timeline viewer ships inside the jar rather than being
        // read from the source tree at runtime: JE802TimelineRecorder copies
        // it out next to each run's results, and that has to work from an
        // installDist layout and from inside a container, where "the project
        // directory" does not exist.
        resources.setSrcDirs(listOf("webui"))
    }
    test {
        java.setSrcDirs(listOf("test"))
    }
}

dependencies {
    // Engine tests also construct kernel types directly (JEEventScheduler,
    // JETime); they get them from here, since `testImplementation` extends
    // `implementation`. JUnit/Mockito come from the root build's
    // `subprojects` block so both modules stay on one set of versions.
    implementation(project(":kernel"))
}

tasks.jar {
    destinationDirectory.set(layout.projectDirectory.dir("dist"))
    archiveFileName.set("jemula802.jar")
    manifest {
        attributes("Main-Class" to "emulator.JE802Starter")
    }
}

// `./gradlew :engine:installDist` assembles a complete, ready-to-run
// distribution (jemula802.jar + every dependency jar it needs + a launcher
// script) under build/install/engine/ - named after the Gradle project, not
// the jar. That exact path is what the golden-master
// harness and (later) the Docker image both run against, instead of a
// hand-maintained classpath string.

// Renders the packet timeline to PNGs under build/preview/ without opening a
// window. The GUI is the one part of this project nothing else can inspect -
// every scenario the golden-master harness runs sets showGui="false", so the
// harness never executes a line of the gui package - and every visual defect
// found so far was found by a person looking at a screenshot. This makes that
// screenshot reproducible from the command line, on a headless machine.
//
// Lives in the test source set so it stays out of the shipped engine jar.
tasks.register<JavaExec>("renderPreview") {
    group = "documentation"
    description = "Render timeline preview PNGs to build/preview (no display required)."
    mainClass.set("gui.JE802TimelinePreview")
    classpath = sourceSets["test"].runtimeClasspath
    args(layout.buildDirectory.dir("preview").get().asFile.absolutePath)
    systemProperty("java.awt.headless", "true")
}
