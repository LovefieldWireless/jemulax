// Root build file. Shared configuration for both subprojects lives here;
// each subproject's own build.gradle.kts only declares what's specific to it
// (dependencies, jar entry point).
plugins {
    java
}

allprojects {
    repositories {
        mavenCentral()
    }
}

subprojects {
    apply(plugin = "java")

    java {
        // No toolchain pin. There used to be one, at exactly 18, and it made
        // the project unbuildable for anyone who did not happen to have that
        // JDK: Gradle matches a toolchain exactly, 18 is a non-LTS that went
        // end-of-life in 2023, and Assignment 01 tells students to install
        // "the newest JDK" - which is never 18. The container has 18, this
        // machine has 17, a student has 21 or 25, and only one of those could
        // build. `options.release` below pins the bytecode level instead, so
        // any JDK from 17 up produces identical output.
        //
        // The old pin was NOT load-bearing for reproducibility. It used to be,
        // accidentally: simulation output depended on HashMap iteration order
        // for Integer keys, so a JDK change could have moved every published
        // number silently. Those maps are TreeMaps now and the order is
        // specified, so a `verify` difference is a real regression rather than
        // expected noise.
    }

    // Test stack is declared once here rather than per-module: both :kernel
    // and :engine want the identical JUnit 5 + Mockito versions, and having
    // two copies is exactly how they drift apart.
    dependencies {
        "testImplementation"("org.junit.jupiter:junit-jupiter-api:5.10.2")
        "testImplementation"("org.junit.jupiter:junit-jupiter-params:5.10.2")
        "testImplementation"("org.junit.jupiter:junit-jupiter-engine:5.10.2")
        "testImplementation"("org.mockito:mockito-core:5.11.0")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    }

    // javac still defaults to the platform's native encoding (JEP 400
    // changed file.encoding at runtime, not the compiler's -encoding), and
    // JE802Gui's status bar contains a real en-dash and middle dot. Without
    // this the build mojibakes or fails outright on a non-UTF-8 machine.
    tasks.withType<JavaCompile> {
        options.encoding = "UTF-8"
        // Both source trees currently compile with ZERO warnings under
        // -Xlint:all, so any warning you see is one your change introduced.
        // Getting there took four fixes: a redundant cast, and three
        // fall-through reports in JETimer - one a deliberate active->idle
        // case sharing a body (now annotated), two from unreachable
        // `default: break;` branches after a call that always throws (now
        // deleted, since every enum value was already handled).
        //
        // Deliberately NOT -Werror: a future JDK can add a warning category
        // and turn a working build into a broken one overnight, which is a
        // bad trade for a teaching codebase a student may build years from
        // now. Visible-but-not-fatal keeps the signal without the hazard.
        options.compilerArgs.add("-Xlint:all")
        // Bytecode level, independent of which JDK is doing the compiling: the
        // same class files whether built on 17 here, 18 in the container, or
        // whatever a student installed.
        options.release.set(17)
    }

    tasks.withType<Test> {
        useJUnitPlatform()
        // Some engine classes under test are Swing-adjacent (the timeline
        // panel's static color helpers). Headless keeps them safe to run on
        // a machine with no display, and keeps a stray test from ever
        // popping a window.
        systemProperty("java.awt.headless", "true")
        testLogging {
            events("passed", "skipped", "failed")
        }
    }
}
