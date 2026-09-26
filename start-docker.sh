#!/bin/sh
# Starts the Jemula802 console in Docker and opens http://localhost:8080/: the
# same page as start.sh, working in this same folder (scenarios, algorithms,
# results). Needs Docker, running. "./start-docker.sh rebuild" rebuilds the
# image after the simulator itself changed; stop it with: docker rm -f jemula
set -eu
cd "$(dirname "$0")"
docker info >/dev/null 2>&1 || { echo "Docker is not running. Start it and try again." >&2; exit 1; }
[ "${1:-}" = rebuild ] && docker image rm -f jemula-dev >/dev/null 2>&1 || true
if ! docker image inspect jemula-dev >/dev/null 2>&1; then
  echo "Building the image, a few minutes the first time ..."
  docker build -t jemula-dev .
fi
docker rm -f jemula >/dev/null 2>&1 || true
docker run -d --rm --name jemula -p 127.0.0.1:8080:8080 -v "$(pwd):/workspace" jemula-dev >/dev/null
printf "Waiting for the console "
for _ in $(seq 1 60); do
  if curl -fsS -o /dev/null http://localhost:8080/ 2>/dev/null; then
    echo; echo "Jemula802 console: http://localhost:8080/   Stop it with: docker rm -f jemula"
    if command -v open >/dev/null 2>&1; then open http://localhost:8080/; elif command -v xdg-open >/dev/null 2>&1; then xdg-open http://localhost:8080/; fi
    exit 0
  fi
  printf "."; sleep 1
done
echo; echo "The console did not start. Its output:" >&2; docker logs jemula >&2; exit 1
