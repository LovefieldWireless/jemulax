# Jemula dev/run environment - JDK for building the simulator, Python/Jupyter
# for the course notebooks that drive it. This
# must stay free and easy - no paid services, works fully offline once built.
#
# GUI note: JE802Control's showGui="true" opens a Swing window, and an
# algorithm's ShowPlot="true" opens plot windows; both need a display this
# (headless) container doesn't have. Such scenarios still run here: the
# windows are skipped with a warning, and the result files are identical. If
# you need the live GUI, run natively instead of in this container.
#
# Google Earth note: this image produces .kml files but does not (and should
# not try to) bundle Google Earth Pro - it's a proprietary native desktop app
# that doesn't containerize. View the .kml at https://earth.google.com (drag
# the file into the browser tab) - no install needed, works from any OS.

FROM eclipse-temurin:18-jdk-jammy

RUN apt-get update && apt-get install -y --no-install-recommends \
        python3 python3-pip \
    && rm -rf /var/lib/apt/lists/*

RUN pip3 install --no-cache-dir \
        jupyterlab notebook numpy pandas matplotlib

WORKDIR /workspace

# Copy the Gradle wrapper and build files first so dependency resolution is
# cached in its own image layer (only invalidated when build files change,
# not on every source edit).
COPY gradlew gradlew.bat settings.gradle.kts build.gradle.kts ./
COPY jemula/build.gradle.kts jemula/build.gradle.kts
COPY jemula802/build.gradle.kts jemula802/build.gradle.kts
COPY gradle/ gradle/

# Not redundant with the archive setting this bit. A build context can come
# from anywhere - a zip unpacked on Windows, a checkout with core.fileMode
# off, a copy over a filesystem with no permission bits - and `./gradlew`
# fails with "Permission denied" in every one of those. Making the image
# independent of how the source arrived costs one line.
RUN chmod +x gradlew && ./gradlew --version

# Now the actual source, then build once so the image ships ready-to-run.
COPY jemula/src jemula/src
COPY jemula802/src jemula802/src
COPY jemula802/scenarios jemula802/scenarios
COPY jemula802/resources jemula802/resources

# The tests. Earlier versions of this file left them out, and that failed in
# the worst available way: with no test sources Gradle reports `test NO-SOURCE`
# and prints BUILD SUCCESSFUL, so `./gradlew test` inside the container looked
# like 500-odd passing tests and was actually zero.
COPY jemula/test jemula/test
COPY jemula802/test jemula802/test
COPY README.md ./

RUN ./gradlew :engine:installDist

# Run the tests during the build, which does two jobs at once.
#
# It caches the *whole* test classpath, making the image genuinely offline.
# Compiling the tests was tried first and is not enough: junit-platform-launcher
# and the jupiter engine are `testRuntimeOnly`, so compileTestJava never
# resolves them and `./gradlew test --offline` still failed with
# "No cached version of org.junit.platform:junit-platform-launcher".
#
# And it means a broken build cannot produce an image. The tests take about
# 13 seconds here, which is a small price for the image never shipping with a
# red suite.
RUN ./gradlew test

# Course notebooks (a separate repo) get mounted at runtime, not baked into
# the image - see .devcontainer/devcontainer.json's `mounts`, or just
# `docker run -v /path/to/notebooks:/workspace/notebooks ...`.

EXPOSE 8888

# A fixed token rather than the random one Jupyter generates per start, so the
# URL is predictable and the launcher scripts can open it directly:
#
#     http://localhost:8888/lab?token=jemula
#
# This is a deliberate trade and worth understanding before you change the run
# command. A fixed, published token is no secret - it is a guard against
# something on the machine wandering in, not against an attacker. That is
# adequate *because* the documented run command publishes the port to
# 127.0.0.1 only. Bind it to 0.0.0.0 on a shared network and you have handed
# anyone who can reach the port a root shell in the container, via a notebook.
CMD ["jupyter", "lab", "--ip=0.0.0.0", "--port=8888", "--no-browser",      "--allow-root", "--ServerApp.token=jemula", "--ServerApp.root_dir=/workspace"]
