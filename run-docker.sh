#!/usr/bin/env bash
# Start Jemula in Docker and open JupyterLab in your browser.
#
#   ./run-docker.sh            build if needed, run, open the browser
#   ./run-docker.sh --rebuild  force a rebuild first
#   ./run-docker.sh --stop     stop the running container
#
# Why a script rather than a bare `docker run`: a container cannot open a
# browser on the host, and Jupyter is not reachable the instant the container
# starts. This waits for the server to answer, then opens the URL.
set -euo pipefail

IMAGE="jemula:latest"
NAME="jemula"
# Published to 127.0.0.1 only, deliberately: the image ships a fixed Jupyter
# token, which is a guard against something on this machine wandering in, not
# against an attacker. On 0.0.0.0 that token is all that stands between a
# stranger on the network and a root shell in the container.
PORT="127.0.0.1:8888:8888"
URL="http://localhost:8888/lab?token=jemula"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

if ! docker info >/dev/null 2>&1; then
    echo "Docker does not seem to be running. Start it and try again." >&2
    exit 1
fi

if [ "${1:-}" = "--stop" ]; then
    docker rm -f "$NAME" >/dev/null 2>&1 || true
    echo "Stopped."
    exit 0
fi

if [ "${1:-}" = "--rebuild" ] || [ -z "$(docker images -q "$IMAGE")" ]; then
    echo "Building $IMAGE (first run takes a few minutes) ..."
    docker build -t "$IMAGE" "$HERE"
fi

docker rm -f "$NAME" >/dev/null 2>&1 || true
echo "Starting container ..."
docker run -d --rm --name "$NAME" -p "$PORT" "$IMAGE" >/dev/null

printf "Waiting for JupyterLab "
ready=""
for _ in $(seq 1 60); do
    sleep 1
    # A container that died is not going to become ready; say so rather than
    # spinning for a minute and reporting a timeout.
    if [ -z "$(docker ps -q -f "name=$NAME")" ]; then
        echo
        echo "The container exited. Its output:" >&2
        docker logs "$NAME" 2>&1 | tail -20 >&2
        exit 1
    fi
    if curl -fsS --max-time 2 "http://localhost:8888/api" >/dev/null 2>&1; then
        ready=1
        break
    fi
    printf "."
done
echo

if [ -z "$ready" ]; then
    echo "JupyterLab did not answer within 60s. Container log:" >&2
    docker logs "$NAME" 2>&1 | tail -20 >&2
    exit 1
fi

echo "Ready: $URL"
if command -v open >/dev/null 2>&1; then open "$URL"            # macOS
elif command -v xdg-open >/dev/null 2>&1; then xdg-open "$URL"  # Linux
else echo "Open that URL in your browser."
fi

cat <<EOF

The simulator is built and ready inside the container. From a terminal there:
  ./gradlew :engine:run --args="scenarios/examples/Jemula802GettingStarted.xml"
  ./gradlew test

Stop it with:  ./run-docker.sh --stop
EOF
