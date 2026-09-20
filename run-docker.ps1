# Start Jemula in Docker and open JupyterLab in your browser.
#
#   .\run-docker.ps1            build if needed, run, open the browser
#   .\run-docker.ps1 -Rebuild   force a rebuild first
#   .\run-docker.ps1 -Stop      stop the running container
#
# Why a script rather than a bare `docker run`: a container cannot open a
# browser on the host, and Jupyter is not reachable the instant the container
# starts. This waits for the server to answer, then opens the URL.

param(
    [switch]$Rebuild,
    [switch]$Stop
)

$ErrorActionPreference = "Stop"
$image = "jemula:latest"
$name  = "jemula"
# Published to 127.0.0.1 only, deliberately: the image ships a fixed Jupyter
# token, which is a guard against something on this machine wandering in, not
# against an attacker. On 0.0.0.0 that token is all that stands between a
# stranger on the network and a root shell in the container.
$port  = "127.0.0.1:8888:8888"
$url   = "http://localhost:8888/lab?token=jemula"

function Test-Docker {
    try { docker info --format '{{.ServerVersion}}' | Out-Null } catch {
        Write-Host "Docker does not seem to be running. Start Docker Desktop and try again." -ForegroundColor Yellow
        exit 1
    }
}

Test-Docker

if ($Stop) {
    docker rm -f $name 2>$null | Out-Null
    Write-Host "Stopped." -ForegroundColor Green
    exit 0
}

$exists = docker images -q $image
if ($Rebuild -or -not $exists) {
    Write-Host "Building $image (first run takes a few minutes) ..." -ForegroundColor Cyan
    docker build -t $image $PSScriptRoot
    if ($LASTEXITCODE -ne 0) { Write-Host "Build failed." -ForegroundColor Red; exit 1 }
}

docker rm -f $name 2>$null | Out-Null
Write-Host "Starting container ..." -ForegroundColor Cyan
docker run -d --rm --name $name -p $port $image | Out-Null
if ($LASTEXITCODE -ne 0) { Write-Host "Could not start the container." -ForegroundColor Red; exit 1 }

Write-Host -NoNewline "Waiting for JupyterLab "
$ready = $false
foreach ($i in 1..60) {
    Start-Sleep -Seconds 1
    # A container that died is not going to become ready; say so rather than
    # spinning for a minute and reporting a timeout.
    if (-not (docker ps -q -f "name=$name")) {
        Write-Host ""
        Write-Host "The container exited. Its output:" -ForegroundColor Red
        docker logs $name 2>&1 | Select-Object -Last 20
        exit 1
    }
    try {
        $r = Invoke-WebRequest -Uri "http://localhost:8888/api" -UseBasicParsing -TimeoutSec 2
        if ($r.StatusCode -eq 200) { $ready = $true; break }
    } catch { Write-Host -NoNewline "." }
}
Write-Host ""

if (-not $ready) {
    Write-Host "JupyterLab did not answer within 60s. Container log:" -ForegroundColor Yellow
    docker logs $name 2>&1 | Select-Object -Last 20
    exit 1
}

Write-Host "Ready: $url" -ForegroundColor Green
Start-Process $url
Write-Host ""
Write-Host "The simulator is built and ready inside the container. From a terminal there:"
Write-Host "  ./gradlew :engine:run --args=`"scenarios/examples/Jemula802GettingStarted.xml`""
Write-Host "  ./gradlew test"
Write-Host ""
Write-Host "Stop it with:  .\run-docker.ps1 -Stop"
