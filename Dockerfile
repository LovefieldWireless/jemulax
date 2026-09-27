# Jemula dev/run environment - JDK for building the simulator, Python/Jupyter
# for the course notebooks that drive it. See _project/GUIDE.md rule 4: this
# must stay free and easy - no paid services, works fully offline once built.
#
# Default behaviour: `docker run -p 8080:8080 jemula-dev` runs a scenario and
# serves its timeline at http://localhost:8080/timeline.html. Nothing needs to
# be installed on the host - no JDK, no Gradle, no X server - and the viewer is
# a plain web page, so it works on a phone or tablet on the same network too.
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

WORKDIR /workspace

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
# SUCCESSFUL. An image whose job is verification that silently verifies
# nothing is worse than one that cannot verify at all. `_project/` comes along
# for the same reason - it holds the golden-master harness the README tells
# you to run. `webui/` holds the browser timeline viewer, which is packaged
# into the engine jar as a resource.
COPY simulator/kernel/src simulator/kernel/src
COPY simulator/kernel/test simulator/kernel/test
COPY simulator/engine/src simulator/engine/src
COPY simulator/engine/test simulator/engine/test
COPY simulator/engine/webui simulator/engine/webui
COPY simulator/engine/resources simulator/engine/resources
COPY my-simulations/ my-simulations/
COPY _project/ _project/
RUN ./gradlew :engine:installDist

COPY docker/run-and-serve.sh /usr/local/bin/run-and-serve
RUN chmod +x /usr/local/bin/run-and-serve

# Course notebooks (a separate repo) get mounted at runtime, not baked into
# the image - see .devcontainer/devcontainer.json's `mounts`, or just
# `docker run -v /path/to/notebooks:/workspace/notebooks ...`.

# 8080 serves the timeline viewer, 8888 Jupyter for the notebooks.
EXPOSE 8080 8888

# Default: the web console. One command, one URL, and everything else -
# choosing a scenario, changing its settings, running it, reading the
# timeline - happens in the browser. 127.0.0.1 keeps it to this machine;
# -p 8080:8080 would publish it to the network, with no password:
#   docker run -p 127.0.0.1:8080:8080 jemula-dev
#
# Give it a scenario instead to run exactly that one and serve its timeline,
# which is the scriptable form and the one to use in CI:
#   docker run -p 8080:8080 jemula-dev my-simulations/scenarios/examples/interference.xml
#
# Your own scenarios: mount a folder over my-simulations/scenarios/, keeping the .dtd at its
# top level so each file's ../Jemula802XmlScenarioFileConstraints.dtd still
# resolves. The console lists whatever it finds there.
#   docker run -p 8080:8080 -v "$PWD/scenarios:/workspace/scenarios" jemula-dev
#
# Results live inside the container unless you mount them out:
#   -v "$PWD/out:/workspace/results"
#
# Anything else in the image is still reachable by replacing the entrypoint:
#   docker run -p 8888:8888 --entrypoint jupyter jemula-dev lab --ip=0.0.0.0 --allow-root
#   docker run --entrypoint ./gradlew jemula-dev test
ENTRYPOINT ["run-and-serve"]
CMD []
