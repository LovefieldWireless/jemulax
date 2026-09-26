#!/bin/sh
# Starts the Jemula802 console on this machine and opens http://localhost:8080/
# in your browser: the same page, working in this same folder, as start-docker.sh.
# Needs a JDK, 17 or newer. Stop it with Ctrl+C.
cd "$(dirname "$0")" && exec ./gradlew console "$@"
