<img src="docs/assets/jemulax-logo.png" alt="JemulaX logo" width="360">

JemulaX is a Java discrete-event simulator for IEEE 802.11 wireless networks,
used to explore Wi-Fi behavior and teach wireless networking. Define a network
in XML, run an experiment, and inspect throughput, delay, and packet exchanges
in your browser.

It brings the Jemula simulation kernel and Jemula802 wireless engine together
in one repository, with a Gradle build, a browser console, and a packet timeline.
Your scenarios and custom MAC algorithms live in `my-simulations/`; simulation
output goes into `results/`.

Geographic exports target **Google Earth Web**: devices, satellite solar panels,
and antenna beams are native KML polygons in one self-contained KMZ file.
Try the [Bern satellite example](my-simulations/scenarios/examples/JemulaX_Bern_Downlink_3D.xml),
or the [moving satellite pass](my-simulations/scenarios/examples/JemulaX_Bern_Satellite_Pass.xml)
with time-stamped mobility traces and offline JemulaX Earth playback.
The [64-satellite constellation](my-simulations/scenarios/examples/JemulaX_Constellation_64.xml)
adds 64 inclined, non-polar orbital planes; see the [constellation guide](docs/satellite-constellation.md).
The [real Starlink example](docs/starlink-constellation.md) uses a pinned
11,147-satellite catalogue and SGP4 with radio disabled.

![JemulaX Earth satellite constellation](docs/assets/JemulaX-Earth.png)

[JemulaX Earth](docs/earth-player.md) is a self-contained WebGL 2 player.
Follow a satellite with north at the top, inspect a ground station or
use **Shift + drag** to explore the map. The bundled maps and tracks work
offline. The player shares downloaded tiles across simulations opened
at the same console address in the same browser profile.

## Get started

Install **JDK 17 or newer**, or use **Docker Desktop** with Docker running.
Use the included Gradle wrapper (`./gradlew` or `gradlew.bat`); Gradle 9.3.1
supports running the build on JDK 17 through 25. In an IDE, select the project's
Gradle wrapper rather than a separately installed Gradle version.
From the project folder, start the browser console:

| Environment | Local JDK | Docker |
|---|---|---|
| Windows PowerShell | `.\jemula.cmd` | `.\jemula-docker.cmd` |
| macOS / Linux | `./jemula.sh` | `./jemula-docker.sh` |

Open <http://localhost:8080/> and select **Jemula802GettingStarted**.
Scenarios with saved results appear first in bold. Selecting one opens its
results immediately. **Setup edits are saved to the selected XML file.**
To keep the original settings, copy the scenario and give it a separate
results folder before editing.

Under **Generate**, choose **Timeline**, **Google Earth**, **3D Spectrum**
or **3D Animation** in any combination supported by the scenario. Enabling
3D Spectrum selects power reception, which can change packet results.
Press **Run** to compile your custom algorithms and start the simulation.
Follow progress in the log below the controls.

To reopen a run locally, open `results/<run>/index.html`. Use **View** to
switch between Timeline, Throughput, Delay, 3D Spectrum, 3D Animation and any
additional plots available for that run.

See the **[JemulaX User Guide](USER_GUIDE.md)** for a first-run walkthrough,
command-line runs, Docker output, scenario editing, experiment comparisons,
and model limitations.

## From Jemula to JemulaX

JemulaX continues the Jemula family of simulation tools maintained by Lovefield
Wireless and used in teaching at ETH Zurich.

The original project had two complementary parts. **Jemula**, also known as
**Jemula++**, provided the event-driven stochastic simulation kernel: the
scheduler, simulation time, and statistical foundations. **Jemula802**, also
known as **Jemula802++**, built on that kernel to model IEEE 802.11 wireless
networks, including MAC and PHY behavior, traffic, mobility, and network
experiments. The projects were hosted separately on Bitbucket as `jemula` and
`jemula802`, with builds that depended on their relative directory layout.

The project's path then led from **Bitbucket to ETH Zurich's GitLab**, where it
supported the **Wireless Networking and Mobile Computing** course and its
assignments. The `WNMC_*` scenarios and course algorithm examples in this
repository carry that teaching history forward.

**JemulaX** is the next stage, here on **GitHub under LovefieldWireless**.
The kernel and wireless engine now share a single Gradle project, and the
workflow has moved from the legacy Java desktop interface to a browser console
and HTML timeline. JDK 17 support, Docker launchers, automated tests, and a
whole-simulation regression harness provide a maintained base for further
experiments. Documented model corrections and limitations are covered in the
[user guide](USER_GUIDE.md), so earlier and current results can be interpreted
with their modeling assumptions in view.

The names and hosting have changed; the purpose continues: make wireless
protocol behavior visible, let students experiment with it, and provide a base
for developing and comparing algorithms.

## Find your way around

| Location | Purpose |
|---|---|
| [User guide](USER_GUIDE.md) | Running experiments, reading results, model caveats, and validation |
| [Scenarios](my-simulations/scenarios/) | XML examples, ETH course exercises, schema, and mobility traces |
| [Algorithms](my-simulations/algorithms/) | Custom MAC algorithm code |
| [Simulator](simulator/) | Simulation kernel and wireless engine |

## Acknowledgments

Developed with assistance from OpenAI Codex for implementation, debugging, and code review.

## Time of flight and packet inspection

The [Sat01–Bern RTS/CTS example](my-simulations/scenarios/examples/JemulaX_Sat01_Bern_RTS_CTS_ToF.xml)
enables distance-based radio propagation using `timeOfFlight="true"` on
`JEWirelessChannels`. The companion scenario without the `_ToF` suffix keeps
instantaneous delivery. Both retain the constellation and include a nearby
Zimmerwald listener to illustrate NAV reservations.

The timeline opens at 5 ms, shows transmitting and NAV-setting stations, and
uses the station names from XML. It follows the system theme until a manual
choice is saved. Station names overlay the timeline. Use the arrow below
the time axis to hide or restore them. The upper-left arrow folds the
console setup. Reloading restores the scenario and view in the current tab.
Double-click the top triangle to pin or unpin the toolbar.

Generated JemulaX Earth players and their track files live in each result folder's
`animation/` subfolder. Choose **View > 3D Animation** in `index.html` to open
the embedded player. See the [user guide](USER_GUIDE.md) for the controls,
timing assumptions and example parameters.

Set an explicit simulation calendar start with `startDateTime` on `JE802Control`.
Trace times remain relative and artificial orbital positions are unchanged.

## Power reception and capture

Select `receptionModel="power"` on `JEWirelessChannels` for receiver-local
signal acquisition, interference and early capture. The default legacy model
remains available. See the [model specification](docs/power-reception-model.md)
and focused collision/capture regression tests.
Thresholds are configurable synthetic defaults; the model is not hardware validated.

Click the packet timeline zoom value to type a duration in us, ms, s, min or h.
Invalid values are ignored.

The optional **View > 3D Spectrum** display shows received packet energy over
frequency and time, with a blue-to-red power scale, a total-power step trace,
and a packet inspection slider. Try
[`JemulaX_Spectrum_ThreeChannels_RTS_CTS.xml`](my-simulations/scenarios/examples/JemulaX_Spectrum_ThreeChannels_RTS_CTS.xml).
Enable it with `recordSpectrum="true"` on `JEWirelessChannels` using
`receptionModel="power"`. See the [user guide](USER_GUIDE.md#receiver-spectrum-view).

## Geographic exports

**Google Earth** saves a self-contained KMZ snapshot in the results folder.
**3D Animation** generates the interactive player independently. Open it
from **View > 3D Animation** in Getting Started or the
[mobile ETH Zurich example](my-simulations/scenarios/examples/JemulaX_ETH_Zurich_Mobile.xml).
**3D terrain** combines bundled elevation with online detail. **Buildings**
shows local and online models, including trees and infrastructure in
Switzerland. Both switches start on. See the [map controls and cache guide](docs/earth-player.md#online-detail-and-lighting).

With heatmaps enabled, the KMZ includes black and white ground planes and a
semi-transparent received-power layer. White and power are enabled by default.

## Transmission opportunities

TXOP bursting is configured per access category with `dot11EDCATXOPLimit`
in XML (microseconds). Defaults are AC 1: 1504, AC 2: 3008, AC 3/4: 0.
Set a category to zero for one exchange per contention win. See the
[TXOP guide](USER_GUIDE.md#transmission-opportunities-txop) for timing,
propagation accounting, and model limits. The
[200 ms saturation example](my-simulations/scenarios/examples/JemulaX_TXOP_AC1_AC2_Saturation.xml)
compares two TXOP limits with uniform packet sizes, three senders, and a silent
NAV listener. The timeline marks successful TXOPs and provides a default-on
TXOPs toggle, channel/PHY frame colors, and outlined backoff slots.
