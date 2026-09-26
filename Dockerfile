# Jemula dev/run environment - JDK for building the simulator, Python/Jupyter
# for the course notebooks that drive it. See _project/GUIDE.md rule 4: this
# must stay free and easy - no paid services, works fully offline once built.
#
# Default behaviour: the web console on http://localhost:8080/ - the same page,
# in the same project folder, as `start` on a local install. Start it with
# start-docker from the project folder. Nothing needs to be installed on the
# host but Docker - no JDK, no Gradle, no X server.
#
# Timeline note: every run writes timeline.html next to its results, with the
# algorithms' plots (ShowPlot="true") on the same page, and the console on
# port 8080 shows it. There is no Java window, here or natively.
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

# The simulator is built here, inside the image. At run time the console
# works in /workspace - the project folder, mounted by start-docker (or
# `docker run -v "$PWD:/workspace"`), so scenarios/, algorithms/ and results/
# are the same folders as on a local install. Without a mount it works in
# this copy instead.
WORKDIR /opt/jemula

# Copy the Gradle wrapper and build files first so dependency resolution is
# cached in its own image layer (only invalidated when build files change,
# not on every source edit).
COPY gradlew gradlew.bat settings.gradle.kts build.gradle.kts ./
COPY simulator/kernel/build.gradle.kts simulator/kernel/build.gradle.kts
COPY simulator/engine/build.gradle.kts simulator/engine/build.gradle.kts
COPY gradle/ gradle/
# chmod because the executable bit does not survive a COPY from a Windows
# host - without it every ./gradlew below fails with "permission denied", and
# only for people building on Windows.
RUN chmod +x gradlew && ./gradlew --version

# Now the actual source, then build once so the image ships ready-to-run.
#
# The test trees are copied deliberately, not as an afterthought: without them
# `./gradlew test` finds no test sources, runs nothing, and reports BUILD
# SUCCESSFUL. `_project/` comes along for the same reason - it holds the
# golden-master harness the README tells you to run. `webui/` holds the
# console and the timeline page, packaged into the engine jar.
COPY simulator/kernel/src simulator/kernel/src
COPY simulator/kernel/test simulator/kernel/test
COPY simulator/engine/src simulator/engine/src
COPY simulator/engine/test simulator/engine/test
COPY simulator/engine/webui simulator/engine/webui
COPY simulator/engine/resources simulator/engine/resources
COPY algorithms/ algorithms/
COPY scenarios/ scenarios/
COPY _project/ _project/
RUN ./gradlew :engine:installDist

COPY docker/run-and-serve.sh /usr/local/bin/run-and-serve
RUN chmod +x /usr/local/bin/run-and-serve

WORKDIR /workspace

# 8080 serves the console, 8888 Jupyter for the notebooks.
EXPOSE 8080 8888

# Default: the web console, the same page as `./gradlew console` on a local
# install. Started from the project folder by start-docker, which runs:
#   docker run -p 127.0.0.1:8080:8080 -v "$PWD:/workspace" jemula-dev
# 127.0.0.1 keeps it to this machine; -p 8080:8080 would publish it to the
# network, with no password.
#
# Give it a scenario instead to run exactly that one and serve its timeline,
# which is the scriptable form and the one to use in CI:
#   docker run -p 127.0.0.1:8080:8080 jemula-dev scenarios/examples/interference.xml
#
# Anything else in the image is still reachable by replacing the entrypoint:
#   docker run -p 8888:8888 --entrypoint jupyter jemula-dev lab --ip=0.0.0.0 --allow-root
#   docker run -w /opt/jemula --entrypoint ./gradlew jemula-dev test
ENTRYPOINT ["run-and-serve"]
CMD []
