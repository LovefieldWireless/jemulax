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
- [What the model does not include](#what-the-model-does-not-include)
- [What is experimental](#what-is-experimental)
- [Layout](#layout)

## Working folders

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
| `earthModel` | `auto` (default), `accessPoint`, `mobile`, or `satellite` |
| `earthName` | Label shown in Earth Web |
| `earthScale_m` | Device display size in metres: mast height, mobile height, or satellite body width |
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
adds a ten-minute south-to-north trajectory at 550 km altitude. It passes directly
over Bern at 300 seconds. The XML controls the motion; the simulator exports
601 UTC time-stamped positions and an interactive CesiumJS viewer from those
same positions. Traffic is disabled: this remains a kinematic pass demonstration.

Run it from the console, or:

```bash
./gradlew run --args="my-simulations/scenarios/examples/JemulaX_Bern_Satellite_Pass.xml"
```

Open `JemulaX_Bern_Satellite_Pass-cesium.html` by clicking its name in the console's
results list. The page must be served over **HTTP** for Cesium globe workers and
imagery to load reliably. For command-line runs, serve the results folder locally:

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
between exported samples; the example samples every second.

Inside a mobile station, add at least two geographic waypoints:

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
| `dot11EDCATXOPLimit` | `0` | no transmission opportunity | no bursting — one exchange per contention win |

Those values used to be `512` and `3008`, which claimed three-fragment bursts
and a 3 ms hold on the medium. Neither happened. Changing the values alone
would have left the next author free to write `512` again and get silence;
guarding alone would have rejected every shipped scenario. Both together make
the scenario file a description of what the simulator does.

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
