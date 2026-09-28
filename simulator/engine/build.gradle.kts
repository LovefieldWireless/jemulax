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

// Runs work in the project folder, where my-simulations/ and results/ are - the
// same place the console and the Docker image run from:
// ./gradlew run --args="my-simulations/scenarios/examples/HelloWorld_TwoStations.xml"
tasks.named<JavaExec>("run") {
    workingDir = rootDir
}

// The browser console natively: `./gradlew console` serves the same page the
// Docker image serves, at http://localhost:8080/ (another port with
// -Pport=...), and opens it in the browser. Runs, timelines and results are
// all there; stop it with Ctrl+C.
tasks.register<JavaExec>("console") {
    group = "application"
    description = "Start the browser console on http://localhost:8080/ and open it."
    mainClass.set("console.JE802WebConsole")
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = rootDir
    args((project.findProperty("port") ?: "8080").toString())
}

sourceSets {
    main {
        // The algorithms are the part students write, so they live at the top
        // of the project (my-simulations/algorithms/), but they compile with the engine.
        java.setSrcDirs(listOf("src", "../../my-simulations/algorithms"))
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
