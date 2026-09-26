@echo off
rem Starts the Jemula802 console in Docker and opens http://localhost:8080/: the
rem same console as jemula.cmd. Needs Docker Desktop, running.
rem "jemula-docker rebuild" rebuilds the image after the simulator changed; stop
rem it with: docker rm -f jemula
setlocal
cd /d "%~dp0"
docker info >nul 2>&1 || (echo Docker is not running. Start Docker Desktop and try again. & exit /b 1)
if /i "%~1"=="rebuild" docker image rm -f jemula-dev >nul 2>&1
docker image inspect jemula-dev >nul 2>&1 || (echo Building the image, a few minutes the first time ... & docker build -t jemula-dev . || exit /b 1)
docker rm -f jemula >nul 2>&1
docker run -d --rm --name jemula -p 127.0.0.1:8080:8080 jemula-dev >nul || exit /b 1
echo Waiting for the console ...
set /a tries=0
:wait
set /a tries+=1
if %tries% gtr 60 (echo The console did not start. Its output: & docker logs jemula & exit /b 1)
curl -s -o nul http://localhost:8080/ && goto ready
timeout /t 1 /nobreak >nul
goto wait
:ready
start "" http://localhost:8080/
echo Jemula802 console: http://localhost:8080/   Stop it with: docker rm -f jemula
