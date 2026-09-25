# Jemula

A discrete-event simulator for IEEE 802.11, used in the Wireless Networking
and Mobile Computing course at ETH Zurich. It models the medium, the PHY and
the MAC in enough detail to follow a real exchange frame by frame: backoff and
NAV, RTS/CTS, EDCA access categories, rate selection, and the collisions that
come out of them.

Two modules in one Gradle build. **`jemula`** is the simulation kernel: event
queue, clock, statistics, plotting, and it knows nothing about wireless.
**`jemula802`** is the 802.11 engine on top of it: medium, PHY, MAC, the
station and traffic models, and the scenarios.

## Getting it

```bash
git clone https://gitlab.ethz.ch/wireless/jemula.git
```

That is the whole thing: both modules, the scenarios, the tests, the
Dockerfile. From there, two ways to run it. They are alternatives, not steps.

| | you need | notes |
| --- | --- | --- |
| **with a JDK** | Java 17 or newer on your `PATH` | the only way to get the live timeline window |
| **with Docker** | Docker Desktop, nothing else | Java, Gradle and Python are inside the image |

The first build needs the network, to fetch Gradle and the four libraries.
After that it works offline.

### From the course notebooks

`01 Jemula/` has two setup notebooks, matching the two options above. Open one
of them and run all cells; each clones this repository for you.

- **`Jemula802_Setup.ipynb`** compiles with `javac`. Needs a JDK.
- **`Jemula802_Setup_Docker.ipynb`** builds the container image instead and
  opens JupyterLab in your browser. Needs Docker Desktop.

Both leave results where `Jemula802_Results.ipynb` expects them. The Docker
notebook mounts your project folder into the container, so scenarios are read
from your disk and results are written back to it.

### When it does not work

**`javac is not recognised`**, or `command not found`. You have a Java
*runtime* rather than a JDK, or the JDK is not on your `PATH`. Only a JDK has
the compiler, and the setup notebook compiles the simulator. Install one,
restart the terminal and the notebook, and check with `javac -version`.

**`Cannot connect to the Docker daemon`.** Docker Desktop is installed but not
running. Start it, wait for the whale to stop animating, run the cell again.
This is the most common Docker problem by a wide margin.

**`Permission denied` on `./gradlew`**, on macOS or Linux. The file lost its
executable bit: `chmod +x gradlew`.

**A cell that never finishes.** If the scenario sets `showGui="true"`, look for
the timeline window and close it: the run is waiting on you, not hung.
Otherwise the scenario may simply be a long one, since some run for several
minutes.

**A path-too-long error on Windows.** Windows refuses paths over 260
characters. Clone somewhere shorter, like `C:\jemula`, rather than deep inside
Downloads.

## Running a scenario

```bash
./gradlew :engine:run --args="scenarios/examples/Jemula802GettingStarted.xml"
./gradlew :engine:renderPreview   # PNGs of the packet timeline, no display needed
./gradlew test                    # the test suite
```

Results land under `jemula802/Results/`, in the folder named by the scenario's
`Path2Results` attribute, resolved relative to the `jemula802/` module
directory rather than your shell's working directory. Each run writes `.csv`
(the data), `.m` (the same data as a MATLAB/Octave matrix) and, for scenarios
with mobility, `.kml` and `.kmz` for Google Earth.

A run overwrites the previous results in that folder, so give two settings you
want to compare two different `Path2Results` values.

> **The GUI scenarios.** Some scenarios, including `HelloWorld_TwoStations.xml`,
> set `showGui="true"` and open a Swing timeline window. Because AWT runs a
> non-daemon thread, the command **will not exit on its own** after printing
> "All done": close the window. In the Docker image, which has no display,
> they run without the window and print a warning saying so. Use
> `renderPreview` if you only want to see what the timeline looks like; it
> writes PNGs and opens nothing.

## Running it in Docker

No JDK, Gradle or Python on your machine. The image carries Java 18, Gradle
8.7 and Python 3.10, and the simulator is already built inside it.

```bash
./run-docker.sh          # macOS / Linux
.\run-docker.ps1         # Windows
```

That builds the image if needed, starts it, and opens
<http://localhost:8888/lab?token=jemula>. Stop it with `--stop` / `-Stop`.

The token is not a secret: it guards against something on your own machine
wandering in, which works because the scripts publish the port to `127.0.0.1`
only. Bind it to `0.0.0.0` on a shared network and the token is all that
stands between a stranger and a root shell in the container.

The container is Linux inside, whatever your host is. It has no display, so
`showGui="true"` produces no window; the simulation still runs and writes the
same results. It writes `.kml`/`.kmz` but does not bundle Google Earth Pro,
which is a proprietary desktop app: open the file at <https://earth.google.com>
instead.

## Writing your own scenario

Scenarios live in `jemula802/scenarios/`; the course ones are under
`scenarios/ETH_Course/`. Copy one that is close to what you want rather than
starting from an empty file, or generate one with a different station count:

```bash
cd jemula802/resources
python generate_scenario.py --stations 8
```

Every scenario is validated against
`scenarios/Jemula802XmlScenarioFileConstraints.dtd` on each run, and a
violation aborts with the offending line and column rather than running on
with a configuration you did not intend.

## Layout

- `jemula/` is the DES kernel.
- `jemula802/` is the 802.11 engine: scenarios under `scenarios/`, helper
  scripts under `resources/`.

The two modules were separate repositories on Bitbucket
(`bitbucket.org/lfield/jemula` and `.../jemula802`). They are one repository
here, which is what makes a single `git clone` enough and what lets one Gradle
build compile both.
