# Non-polar 64-satellite constellation

Run [JemulaX_Constellation_64.xml](../my-simulations/scenarios/examples/JemulaX_Constellation_64.xml)
from the JemulaX console, or from the repository root:

```powershell
.\gradlew.bat :engine:run --args="my-simulations/scenarios/examples/JemulaX_Constellation_64.xml"
```

Open `results/JemulaX_Constellation_64/index.html` for the full menu.
Select **View > 3D Animation** to explore the constellation. Click the red and
white compass at the upper right to align the view with geographic north.
The Bern single-satellite pass remains a separate example.

## Orbital layout

| Parameter | Value |
|---|---|
| Satellites / distinct orbital planes | 64 / 64, one satellite per plane |
| Sat01–Sat48 | 48 satellites at 53° inclination |
| Sat49–Sat64 | 16 satellites at 72° inclination |
| Sub-satellite latitude limits | ±53° and ±72°, respectively |
| Circular altitude | 550 km for both groups |
| RAAN spacing within each group | 7.5° and 22.5°, respectively |
| Adjacent-plane phase step | 97.5° and 112.5°, respectively |
| Walker Delta groups | 53:48/48/13 and 72:16/16/5 |
| Orbital period | About 5,725.712 s: 95 min 26 s |
| Mobility trace positions | 1,000 per satellite, about 5.73 s apart |

Both groups distribute orbital planes around the full 360° in RAAN and stagger
satellite phases. Sat01 starts 10° before its northbound crossing near Zimmerwald.
The second group uses additional generator offsets of 3.75° in plane rotation
and 11.25° in phase. These are relative to each inclination's Bern-based reference
orbit; **3.75° is not the RAAN difference between Sat01 and Sat49**. Actual
`raan_epoch_relative_deg` values are recorded per satellite in `constellation.json`.

The generator uses circular two-body dynamics and Earth's rotation, with the
simulator's spherical Earth radius. Its inertial axes coincide with Earth-fixed
axes at the configured epoch; these are not J2000 elements or fitted TLE orbits.
It excludes J2, atmospheric drag, station keeping and collision avoidance.
Smooth playback interpolates between mobility positions. The exported tracks
also retain antenna-command timestamps.

## Ground stations and beam handoffs

The scenario contains 13 ground stations:

| Station | Location |
|---|---|
| Bern | Zimmerwald Onyx site near Bern |
| Madrid | Madrid, Spain |
| Oslo | Oslo, Norway |
| Hawaii | Honolulu, Hawaii |
| San Francisco | San Francisco, California |
| New York | New York City, New York |
| Seattle | Seattle, Washington |
| Austin | Austin, Texas |
| Mexico City | Mexico City, Mexico |
| Buenos Aires | Buenos Aires, Argentina |
| Tokyo | Tokyo, Japan |
| Seoul | Seoul, South Korea |
| Sydney | Sydney, Australia |

Bern keeps its Zimmerwald coordinates. The other sites use illustrative city-centre
positions, not claimed antenna facilities. Exact configured coordinates and MAC
addresses are recorded under `ground_stations` in `constellation.json`.

All stations use the same nominal 20 m dish and 7 dBi upward-facing Gaussian
antenna. Each satellite has one steerable beam at 20 dBi. Once per simulation
second, the generated antenna schedule selects the station closest to nadir among
those with line of sight and at most **60° off nadir**. Ties use station order.
Without an eligible station, the satellite points straight down. Target-to-target
handoffs are written to the trace even when its mode stays `target`.

The same antenna traces drive simulator direction and JemulaX Earth beam direction.
Gain determines the Gaussian pattern's 3 dB opening: approximately 19.1° full
width for satellites and 85.2° for ground stations. Illustrated cones and footprint
rings are geometry, not a radio-service guarantee. Ground Station Bern (MAC 1)
and Ground Station Madrid (MAC 66) each send 1,000-byte UDP packets to Sat01
(MAC 2) every 20 seconds, at 00:20 through 10:00: 30 application packets per
source. No new packets are generated after that. Both send DATA directly (RTS
threshold 2,346 bytes); unacknowledged frames can retry. With nonzero flight
time, unrelated reception wake-ups leave the pending ACK/CTS deadline intact.
This corrects an endless retransmission loop exposed by simultaneous uplinks;
zero-flight-time scheduling is unchanged.

Madrid and Sat01 use the same illustrative 50 dBm transmit setting as the paired
Madrid timing examples below. Sat01 initially points at Madrid, then switches to
Bern at 74 s. The first Madrid packets can therefore be received during the
initial pass. Delivery later in the run depends on radio geometry and pointing;
this example does not validate an 802.11 satellite link budget. Regional coverage
analysis is not part of the default generation step.

The scenario enables `timeOfFlight="true"`. Animation activity uses 10-second
samples, so successive packet attempts are separated by inactive samples.
JemulaX Earth animation, packet Timeline and KMZ export remain enabled.

## AP beacons

Each ground station is explicitly configured as an AP in `JE802SME`, with
1000-byte beacons every 1000 ms. First target times are staggered by 71 ms in
ground-station order. Beaconing can be disabled per AP with
`beaconEnabled="false"`; the 20-second Bern/Madrid DATA schedules are independent.
Beacons use the basic PHY rate, a separate PIFS queue and fixed CW 0, with no
ACKs, RTS/CTS or retries. See [the beacon model](beacons.md) for the access-policy
assumptions and XML settings. The one-second beacon cadence keeps ground AP
patterns visible throughout each 10-second animation activity sample.

## Viewer controls

The page opens in **Follow Sat01**, with these defaults:

| Setting | Default |
|---|---|
| Playback speed | 5×; maximum 5,000× |
| Orbits | Off |
| Beams | Always |
| Labels | Off |
| Loop | Off; playback pauses at the end |
| Legend | Expanded |

The JemulaX title links to the project on GitHub. Use −/+ to collapse the controls. Collapsing
the legend preserves the selected target and display settings. The viewer uses
lovefield.ch's embedded favicon. Rendering uses native device resolution with no
quality picker.
The red compass needle at the upper right points to geographic north.
Follow starts north-up and keeps that heading as the satellite moves.
Drag to rotate the view and click the compass to restore north-up.

### Follow, Inspect and Overview

The camera button shows the current mode. Click it to cycle
from **Follow** to **Inspect** for a close-up, then to **Overview** and back
to **Follow**. The player remembers the last device when returning from All.

The picker contains Sat01–Sat64 and all 13 ground stations. In **Follow**, choosing
a target centres the camera on it and restores north-up.

Switching to **Overview** selects **All**, the first picker entry, and enables
Orbits. Overview keeps its camera frame fixed relative to space while Earth
rotates beneath it. Choosing a satellite or ground station **while in Overview
does not move or rotate the camera and does not switch to Follow**. Switching
back to Follow uses the selected target; All is unavailable in Follow.

**Restart** returns to the start time, selects Sat01, restores its default Follow
camera and starts playback at 5×. It preserves the display-toggle and Loop settings.

With **Loop** enabled, the [orbit preview](earth-player.md#looping-a-complete-orbit)
continues after the first revolution. Earth turns about 23.92° during each
orbit, so the ground track moves west. The preview estimates beam directions
from current station geometry. Turn Loop off to see the recorded pass again.

### Orbits, Beams and Labels

**Orbits** controls the orbital lines, polar axis and equator together.
In Overview with All selected, every
orbit is subdued cyan. Selecting a satellite in either view highlights its
orbit in bright cyan and dims the other orbits. The selected satellite
has a yellow selection ring. Selecting a ground station leaves all orbital lines
gray and thin. Selecting All enables Orbits again.

**Beams** cycles **Off → Always → Activities → Off**. The same mode applies in
Follow, Inspect, Overview and terrain exploration, regardless of the selected
device. Always shows every satellite beam and footprint in gold and every
ground-station cone in blue. Activities shows each device's pattern when it
transmits within the current animation sample (`trajectoryInterval_ms`), and hides
it in samples without transmissions.
Seeking and reverse playback use recorded activity at the displayed time.
Rotate the globe to see beams on the far side.

Near the horizon, the satellite footprint rim is clipped towards Earth's limb
when some cone-edge rays miss Earth, rather than hiding the entire beam. Ground
cones extend to an illustrative 600 km above the station; that is not a range
prediction.

**Labels** controls all visible satellite and ground-station names. Labels have no
background. Ground labels sit above the displayed antenna models and have no point
marker. Earth occludes labels on its far side. Labels does not control the yellow
satellite selection ring.

### Display scale and Earth imagery

Ground stations use their 20 m dish diameter in Follow, Inspect and terrain
exploration. At the initial 180 km Follow range a dish can be smaller than
one pixel. Turn on **Labels** to locate it and zoom in. Inspect opens at
22 km to show the surrounding terrain. Only Overview enlarges dishes to
4,800 m. The Google Earth export keeps the 20 m diameter.

JemulaX Earth exaggerates satellite size separately from the physical 1 km overall span
with a fixed 96 km display span that shrinks naturally when zooming out.

The WGS84 surface uses embedded NASA Blue Marble and Black Marble imagery.
For **Ground Station Hawaii**, switch to Inspect. **Daylight**, **3D terrain**
and **Online imagery** start enabled. **Buildings** also starts on and
shows mapped buildings around Honolulu. Double-click the mountains to explore them. The
[loading and cache switches](earth-player.md#online-detail-and-lighting)
control how the player fetches and reuses tiles.
See [JemulaX Earth](earth-player.md) for the orientation, lighting and model pipeline.

Orbit curves are stored once and moved using primitive transforms. Satellite cones
use 16 side panels in large constellations and 48 in the single-satellite example.
Disabling Beams avoids their moving beam-geometry calculations. Performance still
depends on the laptop's graphics hardware.

## Reproduce the scenario and traces

From the repository root:

```sh
python3 tools/generate_constellation.py
python3 -m unittest discover -s tools/tests
```

The generator writes the XML scenario under `my-simulations/scenarios/examples/`
and the 64 geographic traces, 64 antenna traces and `constellation.json` under
`my-simulations/scenarios/traces/JemulaX_Constellation_64/`. Rerun the simulation
after generation to refresh its KMZ and HTML exports.

Optional sampled global geometric visibility analysis is available with:

```sh
python3 tools/generate_constellation.py --visibility-report
```

This adds a `visibility` section to the metadata. Visibility above a minimum
elevation is different from coverage by the configured narrow antenna beams.

## Packet timing examples

### Sat01 and Madrid

Run both examples from the same checkout. Their XML settings differ only in
`timeOfFlight` and the results folder.

- [With flight time](../my-simulations/scenarios/examples/JemulaX_Sat01_Madrid_ToF.xml)
- [Without flight time](../my-simulations/scenarios/examples/JemulaX_Sat01_Madrid_NoToF.xml)

The satellite initially points at Madrid. Sat01 (MAC 2) offers ten 1,000-byte
UDP packets at 10 ms intervals from 10 through 100 ms. Madrid (MAC 66)
replies with ten packets from 110 through 200 ms. Both use channel 6,
6 Mb/s, 50 dBm, AC 2 and RTS/CTS. The other 75 radios stay silent on
channel 11. The transmit power is an illustrative timing-test setting.
Both scenarios retain the full 5,725.712 s orbit and the original antenna
traces. Spectrum recording stops at 220 ms.

Open each run's `index.html` for Timeline, 3D Spectrum and 3D Animation. Select
Madrid to inspect received downlink DATA, or Sat01 for uplink DATA. Run
`python tools/compare_madrid.py` from the repository root after both simulations
to check every exchange and write `results/JemulaX_Sat01_Madrid_compare.html`.
This page aligns transmissions and receptions on a shared 10 ms window per
packet. The displayed duration runs from RTS transmission to ACK reception.
The full results and spectrum links resolve relative to the comparison file.

Use `python tools/generate_madrid_exchange.py` to regenerate the two XML files
from the constellation geometry.

### Sat01 and Bern

The Sat01–Bern diagnostic scenarios retain the constellation geometry and add
traffic near the overhead pass. The RTS/CTS versions add Zimmerwald as a NAV
listener. The `_ToF` version enables `timeOfFlight="true"` globally.
See [the radio timing guide](../USER_GUIDE.md#radio-time-of-flight).

JemulaX Earth models now keep a fixed world-space display span, so they shrink with
zoom distance. Generated players embed their tracks and live in the result
folder's `animation/` subfolder. The results page embeds the player under **View > 3D Animation**.
