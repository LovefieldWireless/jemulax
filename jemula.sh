#!/bin/sh
# Starts the Jemula802 console on this machine and opens http://localhost:8080/
# in your browser: the same console as jemula-docker.sh. Runs can also be started
# from the command line, for scripts and batches - see the README.
# Needs a JDK, 17 or newer. Stop it with Ctrl+C.
cd "$(dirname "$0")" && exec ./gradlew console "$@"
