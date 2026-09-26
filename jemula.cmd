@echo off
rem Starts the Jemula802 console on this machine and opens http://localhost:8080/
rem in your browser: the same console as jemula-docker. Runs can also be started
rem from the command line, for scripts and batches - see the README.
rem Needs a JDK, 17 or newer. Stop it with Ctrl+C.
cd /d "%~dp0"
rem By its full path: some machines do not run commands from the current folder.
call "%~dp0gradlew.bat" console %*
