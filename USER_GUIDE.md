# JemulaX User Guide

[Back to the project overview](README.md)

This guide covers running simulations, editing scenarios and algorithms,
reading results, and understanding the model's limits. It also preserves the
validation procedures and technical notes from the former project README.

## Contents

- [Start](#start)
- [Your first simulation](#your-first-simulation)
- [Google Earth Web export](#google-earth-web-export)
- [Satellite trajectories and CesiumJS](#satellite-trajectories-and-cesiumjs)
- [Verifying nothing broke](#verifying-nothing-broke)
- [Adding a scenario](#adding-a-scenario)
- [Comparing two scenarios](#comparing-two-scenarios-read-this-before-reporting-a-difference)
- [Control frames and basic rates](#control-frames-and-basic-rates)
- [Transmission opportunities (TXOP)](#transmission-opportunities-txop)
- [What the model does not include](#what-the-model-does-not-include)
- [What is experimental](#what-is-experimental)
- [Layout](#layout)

## Working folders

See [Real Starlink](docs/starlink-constellation.md) for full-fleet geometry,
generation commands and limitations. Animation opens by default on reload when
available and no positive throughput samples exist. Timeline's Options > Grid
toggles grid lines and top time labels and appears only in Timeline.

This directory holds the Jemula 802.11 discrete-event simulator, as one
Gradle project. Everything you edit is in one folder, `my-simulations/`; the
simulator's code is in its own block:

```
my-simulations/   what you edit:
  scenarios/      the scenario files (XML) you run and change, their DTD, and mobility traces
  algorithms/     the MAC algorithms you write (layer2_802Algorithms/*.java)
results/          what runs write: one folder per scenario (not in git)
simulator/        the code - kernel/ (the DES scheduler, statistics) and engine/
                  (the 802.11 PHY/MAC, stations, the browser console and timeline)
```

**Start here:** [`_project/GUIDE.md`](_project/GUIDE.md) (the rules this
project follows — read once, doesn't change) and
[`_project/PLAN.md`](_project/PLAN.md) (the living plan — what's done, what's
next, always reflects current status).

## Start

Everything starts from the console, a page in your browser at
<http://localhost:8080/>: pick a scenario, change its settings, press Run, and
watch its log, its timeline and the algorithms' plots as it runs. From the
project folder, either:

```bash
jemula           # with a JDK (17 or newer) installed     (./jemula.sh on macOS/Linux)
jemula-docker    # with Docker Desktop instead of a JDK   (./jemula-docker.sh)
```

Both open the same console. Natively it works in this folder: scenarios from
`my-simulations/scenarios/`, results into `results/`. In Docker it works in the image's own
copy, and the results panel's "Save to folder on this PC" and "Download all"
bring the files out. When you press Run, the console compiles `my-simulations/algorithms/`
first, so an algorithm you just edited is the one that runs; a compile error
shows in the run's log. Only this machine can reach the console; to share it
on your network, set `JEMULA_CONSOLE_HOST=0.0.0.0` (natively), or publish
Docker's port with `-p 8080:8080`. `jemula-docker rebuild` rebuilds the image
after the simulator changed.

Each run writes, into `results/<name>/` (the scenario's `Path2Results`),
`.csv` (data), `.m` (the same data as a MATLAB/Octave matrix), for scenarios
with `generateGoogleEarth="true"` a self-contained `.kml` and `.kmz` for Google Earth Web, and `timeline.html`, the timeline and
plots as the console shows them.

**From the command line** - for scripts, batches and the notebooks - runs
need no console, from the project folder:

```bash
./gradlew run --args="my-simulations/scenarios/examples/Jemula802GettingStarted.xml"
java -cp "simulator/engine/build/install/engine/lib/*" emulator.JE802Starter my-simulations/scenarios/examples/tcp.xml
./gradlew installDist   # builds what that java command uses
./gradlew test          # every test in both modules
```

When packet recording is disabled (`showGui="false"`), **View > Timeline**
stays visible but is grayed out; the first available plot opens instead.
Enable **Show packet timeline** in the console or set `showGui="true"` and
rerun to make Timeline available.

Every run writes `timeline.html` into its results folder: one page with the
run's Throughput and Delay, the plots its algorithms draw (`ShowPlot="true"`),
and - with `showGui="true"` - the packet timeline (frames, backoff, NAV). A run
with `showGui="true"` or `ShowPlot="true"` opens that page in your browser when
it is done; there is no Java window, and the command ends on its own. For
batches, set `JEMULA_OPEN_BROWSER=0` so nothing opens. In the console, the
"Show packet timeline" box starts from the scenario's `showGui`.

See the [`Dockerfile`](Dockerfile) for the container environment. Google Earth
exports target Google Earth Web; no desktop client is required.

## Your first simulation

1. Start the console using one of the launchers above. In Windows PowerShell,
   use `.\jemula.cmd` for a local JDK or `.\jemula-docker.cmd` for Docker.
   On macOS/Linux, use `./jemula.sh` or `./jemula-docker.sh`.
2. Open <http://localhost:8080/> if the browser does not open automatically.
   Select `Jemula802GettingStarted` from the example scenarios.
3. Review the settings, enable "Show packet timeline" if you want to inspect
   individual exchanges, and press **Run**. Follow progress in the run log.
4. Inspect throughput, delay, and the packet timeline on the run's page.
   Algorithm plots appear when the algorithm supplies them and `ShowPlot="true"`.
5. Find the native run's files in its configured results folder. The getting
   started example uses `results/Jemula802_GettingStarted/`. For Docker runs,
   use **Save to folder on this PC** or **Download all** to keep the output.

To make your own experiment, copy an XML scenario under
`my-simulations/scenarios/`, give it a distinct `Path2Results`, and edit its
parameters. Custom MAC algorithm code belongs under
`my-simulations/algorithms/`; the console compiles it before each run.
See [Adding a scenario](#adding-a-scenario) for validation and baseline steps,
and [Comparing two scenarios](#comparing-two-scenarios-read-this-before-reporting-a-difference)
before interpreting a small performance difference.

Stop the native console with **Ctrl+C** in its terminal. Stop the Docker
console with `docker stop jemula`.

## Radio time of flight

Set `timeOfFlight="true"` on the single `JEWirelessChannels` element to enable it
across all stations. Omit it or use `false` for the original instantaneous medium.
Compare `JemulaX_Sat01_Bern_RTS_CTS.xml` and `JemulaX_Sat01_Bern_RTS_CTS_ToF.xml`.
Both use 50 dBm at the two endpoints for this timing experiment.

For each receiver the simulator samples straight-line distance at transmission
start, divides by 299,792,458 m/s and rounds to the nearest microsecond.
Reception, carrier sensing and interference use the resulting arrival interval.
CTS and ACK deadlines allow a round trip. RTS, CTS and DATA reservations allow
three, two and one remaining flights respectively, assuming a reciprocal link.
A shorter reservation cannot replace a longer active NAV in this mode.

The timeline shows transmissions. At 550 km, the gap from RTS end to CTS start
is about 1.835 ms of flight plus 0.016 ms SIFS. Zoom out to see the whole
exchange. Add one final flight to ACK transmission end for arrival at Sat01.
The model ignores motion during each flight, Earth obstruction and Doppler.
Use fixed channels. Channel switching during a flight is unsupported.

## Google Earth Web export

With `generateGoogleEarth="true"`, every scenario exports native KML geometry:
polygon devices, solar panels for satellites, translucent antenna beams, footprint
outlines, sampled ground heatmaps, throughput links, and traffic bars. The `.kml`
is self-contained; the `.kmz` contains the same scene as `doc.kml`. Import either
file into Google Earth Web. There are no COLLADA/GLB imports or texture downloads.
Google Earth Web is the supported snapshot viewer; CesiumJS provides optional trajectory playback.

Export uses a **static snapshot**: `snapshotTime_ms` on `JE802Animation` selects
a simulation time in milliseconds inside the evaluation period; its default is
`EvaluationStarttime_ms`. Devices use that time's positions, and result layers
use the statistics interval containing it. KML time animation is not exported.
The packet timeline and CSV files still contain the run's time-dependent results.
Ground heatmaps retain the medium's existing start-position sampling and are
resampled to at most 24 × 24 polygons per layer for browser performance.

Try the [Bern downlink example](my-simulations/scenarios/examples/JemulaX_Bern_Downlink_3D.xml):

```bash
./gradlew run --args="my-simulations/scenarios/examples/JemulaX_Bern_Downlink_3D.xml"
```

On Windows use `gradlew.bat` (or `cmd /c gradlew.bat` from PowerShell). Open
`results/JemulaX_Bern_Downlink_3D/JemulaX_Bern_Downlink_3D.kml` in Earth Web.
The scene places a static satellite 550 km above Bern with a 10-degree full beam
opening and an approximately 96 km footprint. Traffic is disabled: this example
recreates the reference geometry, and does not validate satellite propagation,
orbital motion, or a LEO radio link budget in the 802.11 engine.

Optional station attributes control the device drawing:

| Attribute on `JE802Station` | Meaning |
|---|---|
| `earthModel` | `auto` (default), `accessPoint`, `cellTower`, `groundStation`, `mobile`, or `satellite` |
| `earthName` | Label shown in Earth Web |
| `earthScale_m` | Device display size in metres: mast height, dish diameter (capped at 20 m), mobile height, or satellite body width |
| `earthHeading_deg` | Display rotation about local vertical, in degrees |
| `earthTilt_deg` | Display rotation about the local east axis, in degrees |

`auto` draws stationary devices as ground stations and mobile devices as phones.
Ground-device geometry sits relative to terrain; satellites use absolute altitude.
Display size and rotation affect only the device drawing, not its position, radio
parameters, or beam direction. The Bern example exaggerates device sizes so they
are visible at satellite altitude.

Beam direction and half-angle come from `JEAntenna`; a full 10-degree beam uses
`angle_degrees="5"`. Elevated directional beams intersect the simulator's spherical
Earth when possible. Other cones are clipped to a display range; omnidirectional
antennas use a display ring. These shapes illustrate antenna geometry and are not
received-power contours. Use the radio-power layer for the sampled medium model.

Optional `JE802Animation` attributes are `title`, `snapshotTime_ms`, and
`showHeatmaps="false"` to omit heatmaps. The latter is used in the Bern geometry
example. `PixelSize_m` still sets the sampling resolution before export.

Exports generated before this format change contain legacy model references and
need to be regenerated. Numeric CSV and MATLAB results are unaffected; KML/KMZ
regression baselines necessarily change with the new display format.
## Satellite trajectories and CesiumJS

The [Bern satellite pass](my-simulations/scenarios/examples/JemulaX_Bern_Satellite_Pass.xml)
now starts 10° before its northbound Zimmerwald crossing and completes one circular
two-body orbit at 550 km altitude and 86° inclination. Earth rotation is included.
The period is about 95.4 minutes, with 1,000 evenly spaced
positions including the final endpoint. Traffic is disabled. The companion `.orbit.json` records
the exact period, constants, and orbital parameters.

Run it from the console, or:

```bash
./gradlew run --args="my-simulations/scenarios/examples/JemulaX_Bern_Satellite_Pass.xml"
```

Open `JemulaX_Bern_Satellite_Pass-cesium.html` by clicking its name in the console's
results list. The page can be opened directly from disk using its bundled Earth surface.
Serve it over **HTTP** for live imagery and Cesium globe workers. For command-line runs, serve the results folder locally:

```bash
python -m http.server 8765 --bind 127.0.0.1 --directory results/JemulaX_Bern_Satellite_Pass
```

Then open <http://localhost:8765/JemulaX_Bern_Satellite_Pass-cesium.html>.
On Windows, `py -3 -m http.server ...` is an alternative Python launcher.
The player loads pinned CesiumJS 1.147 and public Esri imagery over the internet;
no Cesium ion token or account is required. It offers play/pause, speed control,
time scrubbing, satellite follow, side view, overview, restart, and KML download.
Choose **Side view** for a low-angle view across the satellite and beam. Drag
to orbit and scroll to zoom; your camera angle and distance stay in place as
the satellite moves. **Follow satellite** restores the original camera preset.
**Quality** defaults to High, rendering at native device resolution or at least
2× CSS resolution, with finer globe detail and a larger tile cache. Ultra uses
at least 3× resolution and requests still finer map detail; Native reduces GPU
and tile-loading demand. Map detail refines as imagery downloads; pause at a
desired view and wait for **Map detail ready** before capturing a still. The beam
and footprint move with the satellite. Cesium positions interpolate linearly
between exported samples by default. The orbit example uses `trajectoryPlayback="smooth"` for continuous movement. Use `trajectoryPlayback="step"` for stepped playback,
holding each exported position until the next trace sample. Change it to
`smooth` for interpolated playback; simulation trace interpolation is unchanged.

The Bern satellite pass loads its movement from
`my-simulations/scenarios/traces/JemulaX_Bern_Satellite_Pass.txt`:

```xml
<JE802Mobility isMobile="true" xLocation="0" yLocation="0" zLocation="550000"
    offsetTime_ms="0" interpolationInterval_ms="1000"
    traceFile="my-simulations/scenarios/traces/JemulaX_Bern_Satellite_Pass.txt"
    traceFormat="geographic" />
```

Geographic traces contain four whitespace-separated columns:
`time_s latitude_deg longitude_deg altitude_m`. Blank lines and `#` comments
are allowed. At least two points are required, with strictly increasing finite
times and valid coordinates. Times are seconds; `offsetTime_ms` remains in
milliseconds. Interpolation follows the shortest great-circle arc with altitude
interpolated separately, and positions clamp at the endpoints. Missing or invalid
geographic files stop the run. Without `traceFormat`, or with `traceFormat="legacy"`,
existing three-column ground traces keep their previous behavior.

Trace files are simulation inputs; generated trajectory KML files in `results/`
are visualization outputs. Inline geographic waypoints remain supported as an
alternative for small self-contained examples:

```xml
<JE802Mobility isMobile="true" xLocation="0" yLocation="0" zLocation="550000"
    offsetTime_ms="0" interpolationInterval_ms="1000">
  <Waypoint time_ms="0" latitude="28.9481" longitude="7.4474" altitude_m="550000"/>
  <Waypoint time_ms="300000" latitude="46.9481" longitude="7.4474" altitude_m="550000"/>
  <Waypoint time_ms="600000" latitude="64.9481" longitude="7.4474" altitude_m="550000"/>
</JE802Mobility>
```

`time_ms` uses simulation milliseconds, latitude/longitude use degrees, and
`altitude_m` uses metres. Times must increase strictly. `offsetTime_ms` shifts
the whole trajectory. Position clamps to the first/last waypoint outside its
time range. Waypoints override the initial x/y/z location, and cannot be combined
with `traceFile`. The simulator interpolates horizontally along the shortest
great-circle arc and interpolates altitude separately, keeping a constant-height
pass at that height. PHY location updates use `interpolationInterval_ms`.
Existing three-column ground traces retain their previous behavior.

On `JE802Animation`, enable `generateGoogleEarth="true"` and
`exportTrajectory="true"`. Optional `trajectoryInterval_ms` controls sampling
(default 1000 ms), and `trajectoryEpoch` supplies an ISO 8601 UTC origin (default
`2000-01-01T00:00:00Z`). Epoch changes the exported clock labels, not the simulated
motion. Every source waypoint within the evaluation window is retained even if
it falls between regular samples. Export includes the evaluation endpoints and
allows at most 10,001 positions per station.

Each run produces:

| File suffix | Purpose |
|---|---|
| `.kml` / `.kmz` | Native polygon snapshot for Google Earth Web at `snapshotTime_ms` |
| `-trajectory.kml` | Google Earth Web: native trajectory paths, a 3D device snapshot, and position markers with UTC timestamps in descriptions |
| `-cesium-track.kml` | Cesium animation: `gx:Track` positions with UTC timestamps and device drawing metadata |
| `-cesium.html` | CesiumJS playback reading an embedded copy of the Cesium-specific track KML |

The Cesium track KML's drawing metadata lets the supplied Cesium player recreate
moving satellite bodies and solar arrays without loading model files. Google Earth Web does not support `gx:Track`; import the native `-trajectory.kml`
there. It shows the full path and snapshot, with a hidden folder of time-stamped
position markers that can be enabled for inspection. Animation is provided by CesiumJS. The Cesium beam is a
geometric intersection with its WGS84 ellipsoid; the simulator snapshot uses its
existing spherical Earth model. Neither is a measured signal-coverage contour.
## Verifying nothing broke

Two layers, and they catch different things — run both.

**1. Unit tests** (fast, per-branch):

```bash
./gradlew test
```

**2. The golden-master harness** (slow, whole-simulation):

```bash
python _project/golden_master/run_harness.py verify           # all 20 scenarios, ~10 min
python _project/golden_master/run_harness.py verify --quick   # skips the slowest one
python _project/golden_master/run_harness.py --self-test      # checks the harness itself, seconds
```

The self-test exists because the harness is code and was once wrong in the
worst way an instrument can be: it compared every file as text with
`errors="replace"`, so two *different* binary files collapsed to the same
string and were reported identical. A false pass says nothing about itself.
Run it after touching the harness; it takes no lock and runs no scenario.

This reruns all 20 known scenarios and diffs their output against
`_project/golden_master/baseline/`. It must report zero failures (beyond the
one documented pre-existing bug — see `_project/notes/inventory.md`) before
any change is considered safe.

Why both: the golden master proves *numeric* output is unchanged across a
whole simulation, but it cannot tell you which branch broke, and it runs
every scenario headlessly (`showGui=false`), so it executes no GUI code at
all. The unit tests cover exactly those blind spots, and a steady stream of
real bugs has come out of them — a channel palette that rendered different
channels in near-identical colors; a zoom control that silently stopped
responding below 3 px/ms; wide frames that vanished from the timeline the
moment you scrolled past their left edge; a send window whose membership test
was so permissive it excluded nothing; and a CTS reserving the medium for
12us less than the exchange it is protecting actually needs. All of them were
invisible to the harness by construction.

That last one is worth dwelling on, because it was first written down as the
opposite — an over-reservation, and therefore harmless. Every NAV here is
measured from the end of the PLCP header of the frame carrying it, since that
is when the receiver's NAV timer starts, so a NAV has to cover the remainder
of its own frame. Measured against that convention the CTS was *short*, which
lets a hidden terminal transmit into the ACK. Same magnitude, opposite sign,
opposite consequence.

Those defects, and a dozen more, are recorded in
`_project/notes/correctness-defects-and-fixes.md`. They were fixed as one
batch on 2026-09-13 and the golden master was regenerated then, so results
produced before and after that date differ — the file says exactly what moved
and why.

It was regenerated a second time on 2026-09-15, for one scenario only:
`HelloWorld_FourStations_routing`. The cross-channel interference model was
scaling channel separation by `CoverageRange_m` — a distance in *metres* —
instead of the `orthogonalChannelDistance` every scenario is required to
declare and nothing read, which made channels 1 and 6 interfere at 90%. It
shows up only there because that is the one scenario with routing enabled,
and route discovery broadcasts across every declared channel.

That change is narrower than a re-baseline usually implies: the scenario's
throughput and delay output is byte-identical before and after — eleven of its
sixteen result files did not move at all. Only the `offer_*` series changed,
by 0.3%, which counts how many packets the saturation generator *attempted* to
inject and is queue-churn timing rather than physics.

Tests here are used to pin known-wrong behavior as well as correct
behavior; where the two differ the test says so in a comment and predicts its
own death, which is how four of them came to go red at exactly the right
moment.

**3. The timeline page** (visual):

Run a scenario in the console (`jemula`), or open any run's
`timeline.html`. The page is the part of this project a student actually
looks at, and the part neither layer above can see: the harness compares
numbers, and unit tests do not look at a screen. Every visual defect found so
far was found by a person looking at it. An algorithm's plots
(`ShowPlot="true"`) are on the same page, behind its Plots button.

⚠️ **Don't run a Gradle build while a verify is in flight.** The harness
executes each scenario against `simulator/engine/build/install/engine/lib`, so a
concurrent rebuild swaps the jar mid-run and the earlier scenarios end up
compared against different bytecode than the later ones.

**Two harness runs at once is refused, not merely discouraged.** They would
share a per-scenario results directory and a temp scenario filename, so each
deletes the other's input - and the symptom is thoroughly misleading: Java
reports "cannot find the file specified" for a scenario sitting on disk, which
reads like a path bug in the harness rather than a second process. There is a
PID lock at `_project/golden_master/.harness.lock`; a second run exits with a
message naming the holder, and a lock left behind by a killed run is taken
over rather than blocking forever.

If a run does need killing, kill the Python process *and* its Java child -
`subprocess.run` does not put the scenario JVM in a job object, so a killed
harness can leave one running. This is how a background run once survived a
session and spent hours fighting the next one for the same files.

## Adding a scenario

Scenarios live in `my-simulations/scenarios/` and are picked up by the harness
automatically (it globs `my-simulations/scenarios/**/*.xml`), so adding one has two steps.

**1. Write it.** Copy an existing scenario, or clone one with a different
station count:

```bash
python simulator/engine/resources/generate_scenario.py --stations 8
```

Scenario XML is validated against `my-simulations/scenarios/Jemula802XmlScenarioFileConstraints.dtd`
on every run, and a violation now aborts with the offending line and column.
Set `showGui="false"` unless you want the packet timeline recorded and opened in your browser when the run is done.

**2. Give it a baseline.** Until it has one, `verify` reports
`NO BASELINE FOUND` for it:

```bash
python _project/golden_master/run_harness.py baseline   # snapshots every scenario
```

Before trusting a new baseline, run the scenario twice and confirm the CSV
and KML output is byte-identical — some configurations are not deterministic,
and baselining a non-deterministic scenario makes every later verify fail at
random. (The `.m` files always differ in their header timestamp; the harness
strips that automatically.)

## Comparing two scenarios (read this before reporting a difference)

Every random number in a run - backoff slots, traffic arrivals, channel
errors - comes from **one** `java.util.Random`, seeded by the `seed` attribute
of `<JE802StatEval>`. Change a parameter that alters how many numbers get
drawn and every later draw shifts to a different consumer, so the two runs you
are comparing no longer share a random realisation. What you measure is the
parameter's effect *plus* a different dice roll, with no way to separate them
from a single run.

Whether that matters depends entirely on the comparison. Measured over six
seeds on 2026-09-15:

| comparison | spread across seeds | effect | verdict |
|---|---|---|---|
| `WNMC_MAC_Saturation`, 1000B vs 120B packets | 0.02% | −80% | sound from one run |
| `WNMC_WiFi_Multistation`, CWmin 5 vs 8 | 3.63% | +0.45% ± 1.51% | **not resolvable** |

The CWmin comparison is negative for two of six seeds — a student running the
scenario as shipped concludes that raising CWmin increases throughput, and a
student who changes the seed concludes the opposite. Roughly 44 seeds would be
needed just to show the effect is non-zero.

So sweep seeds instead of trusting one:

```bash
python simulator/engine/resources/sweep_seeds.py my-simulations/scenarios/ETH_Course/WNMC_WiFi_Multistation.xml my-simulations/scenarios/ETH_Course/WNMC_WiFi_Multistation_CWMin.xml --seeds 5
```

It prints each seed's result and then says whether the difference is
resolvable — including refusing to let you read a mean difference as an effect
when the sign changes across seeds. Give it one scenario instead of two to
just measure that scenario's own run-to-run spread.

## Control frames and basic rates

Real 802.11 sends CTS and ACK at a *basic* rate — the highest rate in the
basic-rate set that does not exceed the data rate — so every station that
could decode the data can decode the response. Jemula models this, but it is
**off by default**: control frames go out at the data rate unless a scenario
sets `useBasicModesForCtrl="true"` on its `<JE80211PHY>` element.

Turning it on is a modelling choice, not a bug fix, which is why the default
was left alone. Measured on 2026-09-15:

| scenario | PHY mode | effect on throughput |
|---|---|---|
| `HelloWorld_FourStations` | 6 Mb/s | **none at all** |
| `tcp` | 6 Mb/s | **none at all** |
| `WNMC_WiFi_Multistation` | 54 Mb/s | **−2.45%** |

The zeros are the feature working, not the feature failing: 6 Mb/s is itself
the lowest basic rate, so the basic rate for a 6 Mb/s frame *is* 6 Mb/s and
nothing can change. At 54 Mb/s the ACK drops to 24 Mb/s, which costs about
4 µs on a ~136 µs exchange — around 3% by hand, −2.45% measured.

Switch it on per scenario if you want standards-accurate control-frame timing;
every scenario already declares which of its rates are basic. Note that
enabling it invalidates that scenario's existing baseline, so re-run
`run_harness.py baseline` afterwards.

## Transmission opportunities (TXOP)

A contention win can carry multiple queued unicast exchanges from one access
category. After a successful ACK the next exchange starts after SIFS, without
another AIFS or random backoff, provided its complete duration fits in the
remaining TXOP. The budget starts with the first RTS (or DATA without RTS).
It includes RTS/CTS when required, DATA/ACK, every SIFS, and all propagation
legs when time of flight is enabled.

Set `dot11EDCATXOPLimit` on the access category's `MIB802.11e`, in **microseconds**:

```xml
<JE802BackoffEntity AC="2" queuesize="100">
  <MIB802.11e dot11EDCAAIFSN="2" dot11EDCACWmin="15"
    dot11EDCACWmax="1023" dot11EDCAPF="2.0"
    dot11EDCAMSDULifetime="1000" dot11EDCATXOPLimit="3008" />
</JE802BackoffEntity>
```

There is no enable flag. An omitted value uses the following defaults; shipped
scenarios declare these values explicitly. Jemula uses lower AC numbers for
higher priority (these numbers are not IEEE user-priority/TID encodings):

| Jemula access category | Default limit | Typical traffic |
|---|---|---|
| 1 | 1504 us (1.504 ms) | Voice |
| 2 | 3008 us (3.008 ms) | Video |
| 3 | 0 | Best effort |
| 4 | 0 | Background |

An explicit `dot11EDCATXOPLimit="0"` retains a single exchange per contention
win. Positive integers override the default in simulator microseconds, rather
than the encoded 32 us units of an over-the-air WMM parameter. Negative values
are rejected. These defaults change previous scenarios that explicitly used
zero: use zero on every AC to reproduce simulations without bursting.

This implementation sends individual DATA/ACK exchanges, without aggregation
or Block ACK. Bursts continue only to the same destination, use queued packets
that have not expired, and retain RTS/CTS per exchange when the threshold
requires it. An empty queue, destination change, failure, or insufficient
remaining budget ends the burst; subsequent attempts contend normally. The
initial unfragmented exchange may exceed a nonzero limit, but no additional
exchange may exceed it. This also prevents long time-of-flight links from
being blocked by a default shorter than their round trip.

NAV protects the current exchange and one queued following exchange when it
fits; DATA and ACK refresh that reservation as the burst progresses. It does
not reserve an unused full TXOP. If an admitted exchange fails or its queued
packet expires, the announced reservation may last until that exchange's
reserved end; CF-End cancellation and PIFS recovery are not modeled.
The timeline shows SIFS-spaced exchanges and extended NAV. A translucent violet
rectangle marks each successful TXOP within its transmitting station row. Its
width ends at the last successful ACK, and its duration label sits at the top
of that row. Initial RTS/CTS or DATA/ACK failures leave the colliding frames
visible without a TXOP rectangle or label. A later failure does not extend
the rectangle through the failed attempt or response timeout.

The **TXOPs** button hides or shows both the shading and duration labels; it
is enabled by default. Hiding a transmitting station also hides its TXOPs.
TXOP labels use the frame labels' bold 10px font and are white in dark mode.
Explicit-zero categories have no TXOP shading. Regenerate results to record
TXOP spans; older timeline data remains readable without the shading.

The **Frames** button cycles through channel coloring (default), PHY-mode
coloring, outline, and hidden. PHY colors are stable by rate across stations
and channels; frame text contrast follows the selected fill. DATA labels show
the sequence number, destination and access category (e.g. `DA:2 AC:1`), plus
the PHY mode. Labels remain at the visible left edge while their frames are
on screen, provided enough visible width remains for the text.

NAV is hidden by default; use the **NAV** button to show its indicators.
NAV indicators are thin triangles without text labels. The paint order is
TXOP backgrounds, grid, NAV, backoff bars, frames, then labels. The blue
backoff window has outlined slots, with the selected countdown filled above
it. Every positive countdown remains at least one pixel wide. Below one
pixel per slot, only the window's outer outline is drawn; zoom in to resolve
the individual slots. The backoff label remains the slot count/window, such
as `2/7`.

Try [JemulaX_TXOP_AC1_AC2_Saturation.xml](my-simulations/scenarios/examples/JemulaX_TXOP_AC1_AC2_Saturation.xml)
for a 200 ms saturated UDP experiment. Station 1 uses AC 1 with a 3008 us
TXOP; stations 4 and 5 use AC 2 with 1504 us. All send to station 2, while
station 3 remains silent and shows NAV on both categories. Application sizes
are uniformly distributed over integer bytes 100..1499, with a tuned 500-byte
MAC-body RTS threshold and 12 Mbps PHY. There is no packet-count limit.
`min_packet_size_byte` optionally sets the uniform lower bound for `data` and
`saturation`; omitting it preserves the original zero lower bound. Saturation
with nonzero TXOP prefetches one successor while the current packet is served,
so a burst need not end while waiting for a queue-empty refill. Each TXOP has
its occupied duration labeled along the top; the Labels control hides it.

After building with `./gradlew test :engine:installDist`, run
`python -m unittest discover -s tools/tests -p test_txop.py` for frame-level
checks of bursting, explicit zero, category defaults, empty queues, failures,
and propagation budgets.

## What the model does not include

Several MIB attributes are `#REQUIRED` by the scenario DTD and read by no
logic at all. Every visible sign says they work; only the absence of a reader
says otherwise, and absence is not something you notice. They fall into two
groups, and the difference matters.

**Asking for these now stops the run.** The scenarios declare what the model
actually does, and any other value is rejected at load with a message naming
the replacement — rather than being silently ignored:

| attribute | scenarios declare | meaning | what is missing |
|---|---|---|---|
| `dot11FragmentationThreshold` | `2346` | 802.11's "do not fragment" | no fragmentation — frames go out whole |

The fragmentation threshold used to be `512`, claiming fragmentation that
never happened. The guard rejects such configurations instead of silently
simulating whole frames. TXOP, formerly guarded in the same way, is now
implemented as described above.

**These are still inert**, though none of them distorts a result any more:

| attribute | value | status |
|---|---|---|
| `dot11MaxTransmitMSDULifetime` | `1000` | **superseded**, not missing — this is the DCF-level MSDU lifetime, and every station here is EDCA, so the per-AC `dot11EDCAMSDULifetime` governs instead (and is enforced) |
| `dot11MaxReceiveLifetime` | `1000` | no reassembly timeout, because there is no reassembly, because there is no fragmentation — downstream of the row above |
| `dot11MacAddress4_byte` | — | getter exists, nothing calls it |

**`dot11EDCAMSDULifetime` used to be on this list and is now implemented**
(2026-09-16). A probe timestamping each frame into the MAC transmit queue
found waits of up to **1260.3 ms** against the 1000 ms every scenario
declares, so frames really were outliving their configured lifetime. Enforcing
it moved two scenarios, and what it did is worth knowing before you read them:

| | `WNMC_Moving_Stations` | `HelloWorld_FourStations_routing` |
|---|---|---|
| frames expired | 16,601 | 31 |
| packets delivered | **−1** | unchanged |
| longest delay | **1134.9 → 990.1 ms** | unchanged |

Sixteen thousand frames discarded and one fewer delivered is not a
contradiction — it is the mechanism working. The queue is saturated, so
discarding a stale frame frees a slot a fresh one immediately takes. **An MSDU
lifetime changes which frames are dropped, not how many get through**: it
bounds latency, it does not buy throughput. `WNMC_Introduction` (839 ms
worst wait) and `WNMC_WiFi_Multistation` (122 ms) expire nothing at all.

Note what it bounds: residency in *one MAC transmit queue*. End-to-end delay
also includes TCP and routing queues, so it is not capped at 1000 ms by this —
that the worst case here lands at 990 ms is a consequence, not a guarantee.

What *is* live, for contrast: `dot11EDCAAIFSN`, `dot11EDCACWmin`,
`dot11EDCACWmax` and `dot11EDCAPF` all feed the contention logic, and
`dot11RTSThreshold`, `dot11ShortRetryLimit` and `dot11LongRetryLimit` all feed
the transmit path. Every one of these attributes parses identically, so the
only way to tell the groups apart is to follow each field to a use.

## What is experimental

**Multi-channel operation is a sketch, not a feature.** Every scenario sets
`channelSwitchingEnabled="false"`, and the pieces that would make `true` work
are missing rather than merely untested: no scenario attribute selects a
channel strategy, the one implementation of `JE802IChannelManager` calls
`error()` from `broadcastIPPacketChannel`, and the hook that releases packets
held while a radio is between channels has no caller. `JE802IChannelManager`'s
javadoc lists the gaps individually.

Two classes that looked like working alternatives were deleted on 2026-09-15
because nothing could select them — `JE802FixedChannelManager` (documented as
the baseline to compare the hybrid strategy against) and `JE802TxtTraceParser`
(a mobility-trace format nothing in the repository uses). Both are in git
history. They were removed rather than kept because an unreachable
implementation reads as an available option and costs the next person the time
it takes to discover otherwise.

**Its input format is unreachable too.** `JE802TrafficGen` parses static mesh
routes in three forms, and the DTD rejects all three — verified by running
each one:

| form | what the validator says |
|---|---|
| `<MeshRoute a="2"/>` child element | `Attribute "MeshRoute" must be declared…` (element undeclared) |
| `MeshRoute="(2,6);(3,6)"` attribute | same — not in the DTD |
| `DA="(2,6)"` addr-with-channel | `Attribute value "(2,6)" of type NMTOKEN must be a name token` |

The parsing code is complete and even warns you to migrate from the first form
to the second — to a format that cannot be used either. Nothing in the
repository uses any of them, so this is dead on arrival rather than broken in
use. Making it reachable needs three schema changes, one of which (relaxing
`DA` from `NMTOKEN` to `CDATA`) weakens validation on an attribute every
scenario sets, so it is recorded here rather than done.

If you enable channel switching, treat every number it produces as unverified.

## Layout

- `my-simulations/` (scenarios, algorithms) and `results/` — what you edit and what runs write (see the top).
- `simulator/kernel/` — the DES kernel (originally `jemula`, from Bitbucket).
- `simulator/engine/` — the 802.11 engine, the console and the timeline page
  (originally `jemula802`, from Bitbucket).
- `_project/` — everything about *this* modernization effort: the guide, the
  plan, working notes, and the golden-master harness. Not part of upstream
  Jemula.

### Ground-station dish

Use `earthModel="groundStation"` for a circular sky-facing dish on a single
tapered pedestal. `earthScale_m` sets its diameter (default 20 m, capped at
20 m); the total height is 60% of that diameter (12 m for the Bern examples).
This visual model points vertically upward and does not change the configured
radio antenna or track the satellite. Ordinary `accessPoint` models are unchanged.

The Bern example filenames are retained, but both now place the ground station at
the published Zimmerwald Onyx site position, **46.8867944° N, 7.4781694° E**
([location source](https://en.wikipedia.org/wiki/Onyx_(interception_system)#Active_sites)).
This is an approximate site location, not a surveyed position of an individual dish.
The static satellite is centred on this location; the moving satellite starts 10° before its crossing. The dish
remains 20 m across and terrain-relative; satellite altitude remains 550 km and
its display span remains 1 km.

### Generate an orbital trace

```sh
python3 tools/generate_orbit_trace.py --output my-simulations/scenarios/traces/JemulaX_Bern_Satellite_Pass.txt --metadata my-simulations/scenarios/traces/JemulaX_Bern_Satellite_Pass.orbit.json --phase-deg -10 --plane-offset-deg 0.664512451000 --sample-count 1000
```

The generator solves uniform circular motion in an inertial plane and rotates
positions into Earth-fixed coordinates. Its spherical Earth radius matches
JemulaX (6,367,444.25 m); gravitational parameter is 3.986004418e14 m³/s² and
Earth rotation is 7.2921150e-5 rad/s. This is a synthetic, physically consistent
two-body orbit, not a tracked spacecraft or a TLE/SGP4 prediction. It excludes
Earth oblateness/J2, drag, and maneuvers. Between trace samples JemulaX uses its
geographic interpolation; the exported samples are the computed orbital positions.

One revolution returns to the starting inertial direction, but **not the same
longitude above Earth**: Earth rotates underneath it, shifting the ground-track
endpoint about 24° west. Playback repeats the recorded revolution, so restarting
jumps back to the initial pre-crossing position rather than continuing a second orbit.

Options include `--altitude-m`, `--inclination-deg`, `--sample-seconds`,
`--latitude`, `--longitude`, `--plane-offset-deg`, and `--phase-deg`.
Plane offset rotates the orbital plane about Earth's axis; phase distributes
satellites around that plane. The generic defaults are zero; satellite 01 uses
phase −10° and plane offset 0.664512451° to compensate for Earth rotation
before the Zimmerwald crossing, about 159.0 seconds into the orbit. The metadata RAAN is relative to inertial axes
aligned with Earth-fixed axes at the export epoch, not the J2000 equinox.
Changing the UTC export epoch relabels this Earth-fixed trace.

These parameters support generating additional satellites in several orbital
planes later; this example still contains only satellite 01. An 86° inclination
reaches most latitudes, but coverage depends on beam width, visibility, and
satellite spacing: 64 satellites alone do not guarantee continuous global coverage.
After changing orbit altitude, regenerate the trace and set the XML duration
from the JSON `duration_ms`; update mobility/export intervals if sampling changes.

The Cesium viewer opens in Follow mode, 1,800 km from the satellite with a downward camera pitch of about 52°. Overview provides the whole-Earth view. Its NASA Blue Marble global
map is embedded in the generated HTML, so the globe remains visible when opened
directly from disk or when live Esri imagery cannot load. Live imagery adds zoomed-in
detail when available; A synchronous textured Earth surface also remains visible if globe mesh workers are blocked;
CesiumJS itself still needs internet access. Use **Follow
satellite** or **Side view** for a close view, and **Overview** to return to Earth.

**Overview** uses a camera fixed in the orbit generator's inertial frame, so
Earth rotates underneath it as simulation time advances. Drag and zoom adjust
the view within that frame. The Earth rotation rate is the same 7.2921150e-5 rad/s
used for the trace; no external orientation tables are needed. **Follow satellite**
and **Side view** remain attached to the satellite. At the default 20× playback
speed, Earth turns about 5° per minute of wall-clock playback; scrubbing time
also shows the rotation.

For orbital examples, `trajectoryFrame="inertial"` makes the Cesium orbit line
fixed in space: the viewer undoes Earth rotation separately at every recorded
sample time, then displays that curve in the same inertial frame as Overview.
The satellite advances along that curve while Earth rotates underneath it.
Stepped playback holds each satellite sample in space until the next sample.
The default `earthFixed` mode preserves ground-mobility traces. Exported KML
coordinates remain Earth-fixed; Google Earth Web still shows the historical
Earth-relative trajectory because it has no inertial animation mode.

Cesium exaggerates model sizes for visibility: the satellite uses a 20 km body
(96 km total span), fixed in world space so it shrinks naturally when zooming out. The ground
dish uses 5% of the satellite's full screen span in Overview and 10% in Side
view and Follow satellite. Both resize with zoom
and use synchronous geometry so direct file opening does not depend on geometry
workers. These are viewer-only display sizes; Google Earth KML/KMZ retains the
configured 20 m ground dish and 1 km satellite span, with positions and beam
geometry unaffected.

Cesium hides satellite labels when the camera-to-satellite line intersects Earth,
including when the viewer is using the bundled Earth surface.

### Time-varying antenna direction and gain

`JEAntenna` accepts a trace independently of the station's mobility trace:

```xml
<JEAntenna xDirection="0" yDirection="0" zDirection="-1" pattern="gaussian" gain_dBi="20"
    traceFile="my-simulations/scenarios/traces/JemulaX_Bern_Satellite_Antenna.txt" />
```

Each non-comment row contains `time_s mode x y z gain_dBi`:

```text
# time_s mode x y z gain_dBi
0   enu    0         0           -1  20
113 target 7.4781694 46.8867944    0  20
206 enu    0         0           -1  20
```

`enu` specifies an east/north/up direction vector, normalized by the reader;
`0 0 -1` is nadir. `target` specifies longitude (degrees), latitude (degrees),
and altitude (metres): direction is recalculated towards this geographic target
from the current station position. Times are seconds; optional
`traceOffsetTime_ms` shifts them in milliseconds. Commands take effect at their
timestamp and hold until the next row; queries outside the trace clamp to its
first/last command. Blank lines and `#` comments are supported. Times must be
strictly increasing, directions nonzero, target coordinates valid, and all
numbers finite. Gain may range from −300 to 300 dBi. Bad/missing files stop the run.

In Gaussian mode, gain also determines the half-power beam angle. In legacy
mode the manually configured `angle_degrees` remains independent of gain.
Changing a row's gain updates the simulator's directional link power and its
pattern, including links already registered in the medium. Static antenna scenarios
retain their previous behavior. This extends the existing simplified 802.11
antenna model; it does not validate it as a satellite link-budget model.

Regenerate the example's steering schedule after changing its orbit:

```sh
python3 tools/generate_antenna_trace.py --mobility my-simulations/scenarios/traces/JemulaX_Bern_Satellite_Pass.txt --output my-simulations/scenarios/traces/JemulaX_Bern_Satellite_Antenna.txt --max-steering-deg 60 --gain-dbi 20
```

The generator checks geometric line of sight and angle **from straight down**
every second. In this example Sat01 targets Ground Station Bern from **0 s
until 322 s**, then points down for the rest of the orbit. Gain stays at 20 dBi
in the generated example and can be edited independently in each row. The
antenna trace uses `target` commands so steering remains accurate as the
satellite moves, without storing thousands of redundant direction samples.

Cesium embeds the antenna commands in its generated KML/HTML and uses them for
the moving beam. Stepped playback advances pointing commands with the displayed
position; command-change timestamps are retained as additional position samples.
Beam opacity reflects gain relative to the configured baseline. In Gaussian
mode its 3 dB width also follows gain; legacy beam width remains fixed. Snapshot KML evaluates direction at `snapshotTime_ms`.
The example updates physical station position every second while keeping
1,000 visual orbit samples, with no traffic enabled.

### Gain-derived Gaussian beams

Use `pattern="gaussian"` and omit `angle_degrees`. With neither pattern nor
angle specified, Gaussian mode is selected automatically. Existing scenarios
with an explicit angle retain their legacy step pattern. Gaussian mode assumes
an ideal circular beam and 100% efficiency, using the narrow-beam approximation:

`halfAngle_rad = sqrt(4 * ln(2) / 10^(gain_dBi / 10))`

The power pattern falls smoothly with angular distance from boresight:
`gain(theta)_dBi = peakGain_dBi - 10*log10(2)*(theta/halfAngle)^2`.
Thus the drawn cone is the half-power (3 dB) boundary, not a hard cutoff:
at the edge a 20 dBi beam has about 17 dBi gain. Gain is floored at −300 dBi
for numerical stability. Very broad half-angles are capped at 180°; the ideal
narrow-beam approximation is intended for directional antennas, not low-gain
or omnidirectional pattern fitting. Sidelobes, aperture efficiency, and scan
loss are not modeled. The Gaussian gain/width relationship is also used in
the [Basilisk simple-antenna model](https://avslab.github.io/basilisk/develop/Documentation/simulation/communication/simpleAntenna/simpleAntenna.html).

Sat01 uses **20 dBi**, giving **19.08° full 3 dB width**. Gain changes in its
antenna trace automatically update both radio gain and the visible cone width.
Ground Station Bern uses **10 dBi**, giving a broader **60.34° full width**,
pointing straight upward (`xDirection="0" yDirection="0" zDirection="1"`).

Cesium draws the satellite beam in gold and the ground beam in blue. The ground
cone reaches a display ceiling 600 km above the station; this is an illustration,
not a communication-range calculation. It starts at the centre of the exaggerated
dish model and remains vertical as Earth rotates. Google Earth snapshots retain
their existing range-limited native cone export. Neither Gaussian mode nor beam
rendering establishes that the 802.11 model is a validated satellite link model.

### Adaptive orbit sampling

The orbit example uses `--sample-count 1000` for evenly spaced positions over
the full orbit, including both endpoints. The generator still supports adaptive
sampling through `--fine-window-deg` and `--fine-sample-seconds` for other scenarios.
The mobility scheduler retains source samples and antenna transitions remain
extra exported samples. Orbital altitude, period and phase are unchanged.

Cesium ground-model display sizing is 5% of the previous satellite-matched size
in Overview, and 10% in Side view / Follow satellite. These factors apply to all
linear dimensions of the antenna; the physical and Google Earth sizes are unchanged.

Cone opacity is 22% for the baseline satellite beam and 18% for the ground
beam. The satellite ground-footprint ring is 1 pixel wide. Side view looks
downward by 25°.

Playback uses wall-clock time and honors Cesium's forward, pause, reverse, and speed controls. Optional background KML geometry does not suspend the animation clock when its workers are unavailable. Motion still uses the configured fine/coarse trace samples.

### Native rendering and detailed Earth imagery

The Cesium panel now contains a view switch showing only the active **Follow** or **Overview** label,
with a small **Restart** button beside the JemulaX title.
Restart starts playback at 5× and restores the default Follow camera view.
Rendering is fixed at native device resolution, without a quality picker, and
playback starts at **5×**. The ground antenna uses **7 dBi**, giving its Gaussian
3 dB cone a full opening of about **85.2°**.

Earth imagery uses Cesium's standard Esri World Imagery tiles, refining as you
zoom. The embedded NASA map stays underneath as a fallback imagery layer.
Serving the player over HTTP allows Cesium's globe workers to load normally.
Live detail requires internet access; neither imagery source adds terrain height.
The red/white compass to the right of Restart tracks geographic north as the
camera turns. Click it to align north, including while following a satellite.

The satellite pass now uses 1,000 evenly spaced orbital positions, including the
start and end, about 5.73 seconds apart. The example still contains one satellite;
a future 16-satellite constellation can use the same sampling density.

The **Loop** toggle is off by default. Playback stops at the orbit endpoint;
enabling Loop loops the animation. Restart keeps your Loop preference.

### 64-satellite non-polar constellation

Run `my-simulations/scenarios/examples/JemulaX_Constellation_64.xml` for 64 satellites,
one in each distinct orbital plane at 550 km: Sat01–Sat48 use 53° inclination
and Sat49–Sat64 use 72°. Each group spans the full 360° in orbital-plane orientation. Each trace has
1,000 positions and smooth playback. This example opens in Follow for Sat01.
The **Orbits** and **Beams** switches show/hide each whole group,
including all satellite footprints and the ground-station cone. Orbits starts off and Beams starts on;
Loop starts off and playback starts at 5×. See `docs/satellite-constellation.md`
for generation, geometry and visibility limits.

The constellation legend includes a satellite picker. Selecting Sat01–Sat64
enters Follow for that satellite; Restart selects Sat01 and restores its default Follow view. The picker
is shown whenever more than one Follow target is available.

The Follow target picker also includes Ground Station Bern, which holds the camera
centred on the fixed ground station. The **Labels** toggle controls all visible
names together; labels and beams start on, while orbits start off.

The Bern and constellation antenna traces now track the ground station up to
60° off nadir, with line of sight required, for an earlier and longer tracking pass.

In Follow, the Beams switch shows only the selected satellite’s cone
and all ground-station cones. Overview shows the full group. A ground-station
Follow target also shows the cones and footprints of satellites whose current
antenna command targets that station.

Ground-station display scale is fixed within each view (9.6 km diameter in Follow,
4.8 km in Overview). Satellite motion no longer changes the model scale;
perspective changes its apparent size naturally. Physical/KML size remains 20 m.

Current viewer defaults: Follow Sat01, Orbits off, Labels on, Beams on, Loop off, playback 5×.

With Beams on, following a satellite also shows beams and footprints from other
satellites currently targeting any scenario ground station. Ground-station Follow
continues to show only satellites targeting that selected station.

The 64-satellite example now includes 13 ground stations: Bern plus Madrid, Oslo,
Hawaii (Honolulu), San Francisco, New York, Seattle, Austin, Mexico City, Buenos
Aires, Tokyo, Seoul and Sydney. Each satellite selects the eligible station closest
to nadir within 60°, with line of sight, or points down. The Follow picker includes
every ground station. New station positions are illustrative city centres.

## Packet viewer controls and animation files

The opening packet window spans 5 ms. Wheel scrolling moves through station rows,
Shift+wheel pans time, and Ctrl+wheel zooms. Timestamps use milliseconds,
seconds and milliseconds, then minutes as simulated time grows.

Active stations only is the default filter. It includes stations that transmit
frames or set NAV. Click a station name to hide it, or use Stations to restore it.
Names come from `earthName`, with a numbered fallback.

Frames cycles through filled, outline and hidden. Labels toggles frame,
backoff and NAV text. A backoff label such as `10/15` means 10 slots remaining
with CW 15. NAV labels show their duration in milliseconds.
Dark outlines use white borders and text.

Station names slide left after three seconds of inactivity. The top controls
slide upward. Click each triangle to hide or restore its panel. Double-click
to pin or unpin it. P also toggles the station panel pin. Movement respects
the browser's reduced-motion preference.

Theme initially follows the browser's system preference and falls back to light.
A manual choice is stored in browser local storage. If storage is unavailable,
the manual choice lasts for the current page only.

The JemulaX logo and scenario name appear at the right of the tabs. Clicking the
scenario name opens the run's results folder through the native console.
A saved timeline opened from disk links to its containing folder.

When trajectory export succeeds, Animation appears after Delay and opens the
Cesium player in an iframe. The player and Cesium track KML are saved under
`results/<run>/animation/`. Snapshot KML/KMZ, portable trajectory KML and packet
timeline remain in the run's main folder. Cesium itself needs internet access.

The four Sat01–Bern diagnostic scenarios preserve the 64 satellites and add
one 1000-byte UDP packet near the overhead pass at 159 seconds. The original-power
scenario uses 0 dBm and produces retries. The other timing scenarios use 50 dBm
at Sat01 and Bern. RTS/CTS examples include Zimmerwald 100 m from Bern.
With flight time enabled, the measured one-way delay is 1.835 ms and the complete
RTS/CTS/DATA/ACK exchange including ACK arrival is 8.948 ms. Without it the exchange
is 1.608 ms. The packet view records transmissions, so ACK arrival is one flight
after the displayed ACK ends.

## Simulation calendar start

Set `startDateTime="2026-12-15T12:00:00Z"` on `JE802Control`.
Use an ISO 8601 timestamp with UTC Z or an explicit offset.
Trace times remain seconds relative to simulation start. The calendar setting
anchors Cesium and geographic export dates without changing synthetic positions,
packet timing or orbital phase. There is no separate orbital reference epoch.

The global start takes precedence over the legacy `trajectoryEpoch` animation
attribute. Older scenarios still accept that attribute. If neither is supplied,
the deterministic fallback is 2000-01-01T00:00:00Z. Satellite examples now use
December 15, 2026 at 12:00 UTC. Invalid global dates abort scenario loading even
when animation is disabled. Regenerate results to update exported dates.

## Power-based packet reception

Choose `receptionModel="power"` on the single `JEWirelessChannels` element.
Leave it omitted or use `legacy` to retain previous numerical behavior.
The selection is independent of `timeOfFlight`.

Power mode tracks the energy of all arriving signals. A weak first arrival
can contribute interference without blocking a later decodable preamble.
A stronger eligible arrival can replace a reception candidate during a bounded
window. After synchronization the receiver stays with its selected frame.
Similar-power overlap can defeat synchronization or packet decoding.

Optional per-station `JE80211PHY` attributes are
`rxDetectionThreshold_dBm` (defaults to that station's CCA threshold),
`rxSyncThreshold_dB` (4 dB), `captureMargin_dB` (5 dB) and
`captureWindow_ms` (up to 0.016 ms, capped by preamble duration).
A zero capture window disables switching to a later signal.

The focused power-reception regression suite exercises hidden senders, early
capture, and simultaneous-arrival ordering. The ETH mobile and three-channel
spectrum examples provide interactive results.

Read [the model specification](docs/power-reception-model.md) before interpreting
results. Header acquisition checks minimum header SINR. Packet errors use the
minimum whole-frame SINR and the rate's BER table in dB, including MAC header
bytes. This conservative approximation and configurable thresholds are synthetic
modeling choices. Scheduler resolution remains 1 µs. A 0.1 µs arrival difference
cannot yet be represented.

## Simultaneous reception decisions and typed zoom

Power-mode signal changes are settled in scheduler phases after ordinary events
at the same timestamp drain. All simultaneous arrivals contribute interference
before acquisition selects the unique strongest eligible arrival. Equal strongest
arrivals select none. Completion of an older frame precedes new acquisition.
The capture margin applies to replacement of an existing candidate, independently
of how new simultaneous arrivals are ordered.

Click the zoom value and type a visible time window such as `100 us`,
`5 ms`, `2 s`, `1 min` or `0.5 h`. Enter or leaving the field
applies a valid value. Escape cancels. Unrecognized, zero, negative or
out-of-range values leave the zoom unchanged. A number without a unit means
milliseconds. The display supports minutes and hours for larger windows.

## Receiver spectrum view

Add `recordSpectrum="true"` to `JEWirelessChannels` with
`receptionModel="power"`, then rerun. Choose **View > Spectrum 3D** in the
results. Recording is optional and off by default; it does not change reception
or random error decisions. It also works with `showGui="false"`.

Choose a receiver and listening channel. Drag the surface to rotate it and scroll
to zoom. Height and the dark-blue/cyan/green/yellow/red scale show power spectral density
in dBm/Hz. The lower plot shows total received channel power in dBm, its noise
floor, and contributions from individual senders. Click the 3D surface to inspect which packets contribute at that instant,
including signals that fail decoding. There is no Play button or time slider. Run `node tools/tests/spectrum-navigation.cjs`
after generating the three-channel result to check rendering and inspection.
A departure removes its power; simultaneous arrivals and departures share one step.

The display uses an **illustrative OFDM-like envelope**: a flat center covering
90% of the nominal bandwidth and raised-cosine shoulders reaching zero at 140%
total width. For 22 MHz bands spaced 25 MHz apart, the shoulders overlap. The
envelope is normalized to preserve recorded packet power. This is a visual shape;
it does not model individual OFDM subcarriers or change channel interference in
the simulation. Powers are summed in mW before conversion to dB.
Time of flight, when enabled, is reflected in receiver-specific arrival times.

`JemulaX_Spectrum_ThreeChannels_RTS_CTS.xml` runs a local RTS/CTS network on
channels 1, 6 and 11 with several packet sizes. The ETH example adds pedestrian
mobility and a cell tower.

Spectrum recording has a separate limit of 100,000 received signals per run.
The view marks truncated recordings. Long traces are paged in windows of 1,500
exact power intervals rather than averaging away short overlaps. Individual sender
curves are limited to twelve per window; the total always includes every signal.
The result folder contains `spectrum.html`, `spectrum-view.js` and the bundled
Plotly.js 3.1.0 library with its MIT license; no network download is needed to view it.

Validation: run Gradle tests and installDist, then
`py -3 -m unittest discover -s tools/tests -p test_power_reception.py`.


The `JemulaX_Spectrum_ThreeChannels_RTS_CTS.xml` example runs for one second
on channels 1, 6 and 11. Each channel has three senders offering approximately
100 packets each, with fixed payload sizes of 256, 768 and 1,400 bytes. RTS/CTS,
flight time and power reception are enabled. Senders sit 100 m from their receiver and use 10/15/20 dBm.
RTS/CTS and carrier sensing therefore prevent most same-channel overlaps;
the short PacketOverlap example retains its synthetic geometry for collision demonstrations. The 3D noise-floor texture is decorative only; it does
not change simulated noise, packet powers, total-power traces or reception.

Choose **All channels** in the spectrum channel picker to compare them together.
Each channel has its own station selector, restricted to stations operating on
that channel. Single-channel mode also offers only compatible station viewpoints.
Selections are remembered while switching views. The combined surface aligns
arrival times to the same simulation clock and adds overlapping visual envelopes
in linear PSD units. The lower 2D graphs stay separate, one per channel with its own noise floor,
total power and sender traces. Their time axes and inspection cursors share the
same simulation clock. The combined 3D view is a comparison across stations,
not a measurement at one physical location.
No station is retuned and the simulation's radio model is unchanged.

Folding the top header also hides spectrum station/channel selectors and the
Previous/Next controls. The 3D plot expands to fill the viewport above its
power readouts; the 2D channel graphs remain below,
available by scrolling. Expanding the triangle restores the normal plot height
and the selectors.

Animation remains in the View menu when a run has no generated animation;
the item is grayed out and disabled until an animation is available.

Spectrum 3D also stays in the View menu and is grayed out when spectrum
recording was not enabled for the run.

Cesium also supports stationary-only scenarios: the playback interval comes from
the scenario calendar start and simulation duration when no mobile tracks supply
a clock.

## Geographic exports and ground layers

Enable `generateGoogleEarth="true"` on `JE802Animation` to generate KML and KMZ.
Use **Options > Download kmz** to save the self-contained geographic snapshot.
Set `exportTrajectory="true"` for **View > Animation**, with Cesium playback and
trajectory KML exports. There is no separate Scenario map view.

With `showHeatmaps="true"`, the KMZ includes **Black ground plane** (off),
**White ground plane** (on), and **Radio Power** (on). Power is about 59% opaque,
draped directly on terrain without outlines, over the white plane, which supplies a neutral background. Black can be enabled
as an alternative backdrop. Planes and sampled colors are native KML polygons;
the KMZ does not depend on external image files. Colors illustrate the existing
model's summed potential received power, not instantaneous traffic or measured
coverage. Channel and address heatmaps remain optional, disabled layers.

`JemulaX_ETH_Zurich_Mobile.xml` runs for 30 seconds with a fixed access point
near ETH Zentrum (47.3764 N, 8.5482 E) and three pedestrians. Their geographic
waypoints describe illustrative routes, not surveyed campus paths. Transmit
powers are 15 dBm for the tower and 10 dBm for pedestrians, with RTS/CTS, spectrum
recording and ground heatmaps. The three-channel spectrum scenario also enables
ground layers and uses local 100 m links.

The saved-scenario picker shows each run's local date and time, newest first.
New runs store their wall-clock start time separately from the simulation calendar;
older runs fall back to the timeline data file's modification time.
**Options > Download kmz** downloads the geographic export; **Open Folder** follows
it in Options. Timeline navigation **Help** is a labeled button on the Timeline
view only. The View menu calls packet inspection **Timeline**.

## Device models in scenario XML

Set `earthModel` on each `JE802Station`:

| Value | Visualization | Meaning of `earthScale_m` |
|---|---|---|
| `mobile` | Original Jemula person geometry from `user.dae` | Person height, normally 1.7 m |
| `cellTower` | Original Jemula802 `Antenna.dae` tower geometry | Tower height, normally 20 m |
| `groundStation` | Sky-facing circular dish | Dish diameter, capped at 20 m |
| `satellite` | Spacecraft body and solar arrays | Body width (display scale) |
| `accessPoint` | Small Wi-Fi mast and radio panel | Device scale |
| `auto` | Person when moving, access point when fixed | Default for selected type |

For example: `<JE802Station earthModel="cellTower" earthScale_m="20" earthName="Cell 01">`.
These choose display geometry; radio gain and radiation pattern remain configured
by `JEAntenna`. Original tower material colors are baked from the bundled textures into triangle colors. KML/KMZ uses self-contained polygons, and Cesium embeds matching
person geometry. Device pin/point markers are suppressed; labels remain switchable
in Cesium. Black and white backdrops are full, opaque rectangular ground polygons,
clamped and tessellated to follow terrain. The semi-transparent power layer is also terrain-draped and borderless,
over the enabled white backdrop.

The ETH mobile/tower example opens Cesium at a local follow distance (300 m),
with three pedestrians and a 20 m cell tower. Satellite views retain their
existing large-scale camera defaults.

### Optional Swiss 3D buildings in Cesium

`showBuildings="true"` on `JE802Animation` enables the Buildings toggle. It is
available in the ETH example; the layer starts off until toggled on. The viewer loads public
swisstopo Swiss buildings and samples Swiss terrain to align the building layer
with the simulation's local zero-height ground reference. This is a visual layer;
it does not add obstacle loss, indoor propagation or shadowing to the radio model.
It requires network access. Building data is streamed into Cesium rather than
bundled in the downloaded KMZ. Source:
[swisstopo 3D Tiles](https://sys-docs.int.bgdi.ch/visualize-data/3d-tiles.html).

### Walking direction and ground planes in Cesium

Moving person models face their horizontal direction of travel and stay upright.
A short time window smooths turns, and stationary moments retain the last heading.
`earthHeading_deg` remains a model-facing offset. The ETH example includes a
north-to-east turn and pedestrian-scale speeds so the rotation is easy to inspect.

When ground heatmaps are exported, the animation includes a **Ground** selector:
**Off**, **White**, **Black**, or **Radio power**. Radio power shows the existing
snapshot layer over white by default. These are imported from the same generated
KML ground geometry; they are not recalculated by Cesium. Synchronous meshes keep
them visible without ground-geometry workers; centimetre display offsets prevent
coincident-layer flicker. Ground layers do not alter the radio simulation.

The ETH example uses an illustrative local path-loss exponent of 2.3, a 200 m
coverage margin, and a tower-only heatmap (`heatmapSources="fixed"`). This is a
synthetic local Wi-Fi example, not a calibrated urban propagation model. Buildings
remain visual and do not add wall loss. `PixelSize_m="5"` and
`heatmapMaxGrid="96"` preserve roughly 5 m cells over the 400 m square around the
tower. The optional grid limit accepts 1–128; omitted, it retains the legacy
24-cell limit. `heatmapSources="all"` preserves the original sum of all stations'
potential power. These heatmaps are coverage snapshots, not packet activity.
