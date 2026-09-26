#!/bin/sh
# Entry point for the Jemula802 container.
#
# With no arguments it starts the web console: pick a scenario, adjust the
# settings worth adjusting, run it, and read the timeline - all in a browser,
# with no JDK, Gradle or X server on the host. It is the same console as
# `./gradlew console` on a local install, working in the same folders.
#
# Given a scenario path it runs that one scenario and serves its timeline,
# which is the older, scriptable behaviour and is what you want in CI.
set -eu

PORT="${PORT:-8080}"
APP=/opt/jemula
# The project folder: the one mounted at /workspace, so scenarios/,
# algorithms/ and results/ are the user's own; without a mount, the copy
# built into the image.
if [ -d /workspace/scenarios ]; then
  cd /workspace
else
  cd "$APP"
fi

# The launcher from `installDist` puts every jar on the classpath; reuse that
# rather than maintaining a second list here.
CP="$APP/simulator/engine/build/install/engine/lib/*"

if [ "$#" -eq 0 ]; then
  echo "Starting the Jemula802 console on port ${PORT}, in $(pwd)."
  echo "Open http://localhost:${PORT}/ (or whichever host port you published)."
  exec java -Djava.awt.headless=true -cp "$CP" console.JE802WebConsole "$PORT"
fi

SCENARIO="$1"
if [ ! -f "$SCENARIO" ]; then
  echo "No such scenario: $SCENARIO" >&2
  echo "Available:" >&2
  ls scenarios/examples/*.xml >&2
  exit 1
fi

echo "Running $SCENARIO ..."
# Headless is explicit rather than implied: a scenario with showGui="true"
# then says there is no desktop to open its timeline on, and this script
# serves the page instead.
java -Djava.awt.headless=true -cp "$CP" emulator.JE802Starter "$SCENARIO"

# The results folder is named by the scenario's <JE802StatEval Path2Results>
# (results/<name>), so it is discovered rather than assumed - the most
# recently written one is the run that just finished.
RESULTS="$(ls -dt results/*/ 2>/dev/null | head -n 1 || true)"
if [ -z "$RESULTS" ] || [ ! -f "${RESULTS}timeline.html" ]; then
  echo "The run produced no timeline to serve (looked in ${RESULTS:-<none>})." >&2
  exit 1
fi

echo
echo "-------------------------------------------------------------"
echo " Timeline ready on container port ${PORT}: /timeline.html"
echo " Open it at the host port you published, e.g. http://localhost:${PORT}/timeline.html"
echo " Serving:  ${RESULTS}"
echo " Stop with Ctrl+C."
echo "-------------------------------------------------------------"
echo

cd "$RESULTS"
# Bind all interfaces: from inside the container "localhost" is the container,
# so binding to loopback only would make the published port unreachable.
exec python3 -m http.server "$PORT" --bind 0.0.0.0
