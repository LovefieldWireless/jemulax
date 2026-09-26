@echo off
rem Starts the Jemula802 console on this machine and opens http://localhost:8080/
rem in your browser: the same page, working in this same folder, as start-docker.
rem Needs a JDK, 17 or newer. Stop it with Ctrl+C.
cd /d "%~dp0"
call gradlew.bat console %*
