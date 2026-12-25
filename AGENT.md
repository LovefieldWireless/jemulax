# Working on JemulaX

JemulaX is a Java 17+ Gradle project with kernel and engine modules.
Scenario XML, the DTD and user algorithms live in my-simulations.
Results, console-runs, build output and temporary browser profiles are generated.

Read README.md and USER_GUIDE.md before changing scenario behavior.
The current satellite and viewer details are in docs/satellite-constellation.md.
Local modernization notes, when present, live in the ignored _project folder.

Preserve existing numerical behavior when timeOfFlight is omitted or false.
The optional flag belongs to JEWirelessChannels. Its enabled implementation
schedules receiver-specific signal arrivals and departures, extends response
deadlines and adjusts NAV reservations. Delay is sampled at emission and rounded
to microseconds. Fixed-channel examples are supported. Motion during flight,
Earth obstruction and Doppler remain outside this implementation.

## Console and results

The localhost setup lives in `simulator/engine/webui/viewer/console.html`.
`JE802WebConsole` saves settings to the selected scenario XML. Each run uses
a snapshot. Use a separate scenario and results folder for experiments.
Turning on 3D Spectrum also selects power reception. Turning recording off
leaves the reception model unchanged.

Keep a single scenario picker. List scenarios with matching saved results
first in bold, then other scenarios in gray. Check the configured results
folder and scenario identity. Keep the selection when a run or Clear Results
changes the order. Clear Results requires confirmation and applies only to
that scenario's matching folder. Open belongs beside Results folder.

Restore the scenario and view on reload. Otherwise show the first available
view, or `(results not available)` if none exist. Keep unavailable standard
views visible but disabled. Grid belongs on the Timeline toolbar and toggles
grid lines and time labels. Station names overlay the rows by default and
fold separately from event labels.

The console serves the current `viewer/index.html` for saved runs. Opening a
result from disk uses its exported page. Both load the run's own animation
from `animation/`. Keep relative links working in both contexts. Rebuild and
generate a fresh test export when checking changes to the Earth player.

## JemulaX Earth

The self-contained WebGL 2 player in `simulator/engine/webui/earth` serves
device and fleet exports. See [Earth playback](docs/earth-player.md) and
[fleet generation](docs/starlink-constellation.md). Follow starts north-up.
Keep ground dishes at their exported diameter in Follow, Inspect and Explore.
Only Overview enlarges them. Labels and Place names start off. Orbits also
controls the polar axis and equator. The point fleet starts with the selected
orbit visible and Beams disabled. Detailed device scenes start with Orbits off.

Keep NASA maps and Esri imagery in the same globe shader. 3D terrain controls
embedded elevation and online refinement. Buildings controls bundled and
online buildings, Swiss trees and infrastructure. Both start on. Keep bundled
assets usable offline. Share downloaded tiles across runs in the browser's
origin-scoped IndexedDB cache. Grid spacing, loading progress and tile counts
belong with the map credits. Clear saved tiles is independent of Clear Results.

Geometry-only radioEnabled=false bypasses the dense radio cache and rejects traffic.
Starlink generation uses versioned catalogue provenance, not file modification dates.

## Validation

Run Gradle tests and installDist after Java or packaged-resource changes.
For Earth changes, run `node tools/tests/earth-geometry.cjs` and the relevant
`tools/tests/constellation-navigation.cjs` checks. The [validation commands](docs/earth-player.md#maps-and-validation)
cover the campus, orbital playback, shared tile cache and full-fleet HTTP viewer.
Use tools/tests/timeline-navigation.cjs for browser navigation checks after
generating the RTS/CTS baseline result. Set CHROME_BIN when needed.
Bound manual simulation runs and suppress automatic browser launches in batches.
The local golden-master harness can compare legacy numerical results.
Record intentional output-format changes separately from numerical changes.

Keep the default 5 ms packet window, active-station filter, persisted theme,
and panel hide/pin controls consistent with USER_GUIDE.md.
Do not commit generated results or browser profiles. Do not push without user
authorization.

## Simulation and export behavior

Use JE802Control startDateTime for the simulation calendar origin. Trace times
remain relative. Retain trajectoryEpoch only as a legacy fallback.

Optional power reception is selected by receptionModel="power" on
JEWirelessChannels, independently of timeOfFlight. Preserve legacy output when
receptionModel is omitted or legacy. The model is specified in
docs/power-reception-model.md. Acquisition selection and receiver-local SINR
history have focused Java tests. Run tools/tests/test_power_reception.py after
installDist for end-to-end collision and capture checks. These simulations
assert actual overlapping DATA transmissions and ACK destinations. Do not replace
those with checks of configuration alone. Power mode converts linear SINR to dB
for BER lookup and includes MAC header bytes. Its thresholds are synthetic defaults.

The scheduler supports deferAtCurrentTime(phase, key, action). Ordinary events
drain before each deferred phase. Keys coalesce pending work. Closed phases
cannot be reopened within the same timestamp. Power reception uses energy,
completion, acquisition and header phases. Keep same-tick decisions and seeded
error draws independent of arrival insertion order.

Spectrum recording is opt-in via recordSpectrum="true" with power reception.
Keep it an observational sink: do not change random draws or reception decisions.
Export raw mW powers without timeline decimal rounding. The frequency surface uses a normalized illustrative OFDM-like envelope
(90% flat center, cosine shoulders to 140% total width); it changes display only. Preserve exact receiver arrival/departure
steps and mark the separate 100,000-signal recording limit. Viewer resources are
bundled locally, including Plotly's MIT license. See USER_GUIDE.md for checks.

Google Earth and 3D Animation are independent Generate options. Expose
`kmzFile` independently of `animationFile`. Write the Google Earth snapshot
as a self-contained KMZ with native geometry and no standalone KML files.
Keep file downloads out of the View menu. With heatmaps on, export optional
black plus enabled white and power ground layers. Translucent power polygons
sit above white.

Device earthModel values include mobile (original user.dae person), cellTower,
groundStation (dish), satellite and accessPoint. Keep KML and JemulaX Earth geometry
consistent, hide device pin/point icons, and preserve radio settings independently.
Ground backdrops are opaque terrain-draped rectangles under translucent power.

Cell towers reuse Antenna.dae geometry/material colors. Optional showBuildings
embeds converted local swisstopo geometry at display ground level. The player
can still load nearby buildings without a bundled mesh. These layers do not
change simulation coordinates or add building attenuation.

TXOP uses per-AC MIB802.11e dot11EDCATXOPLimit in integer microseconds,
without a global flag. Omitted defaults follow Jemula's priority order:
AC 1=1504, AC 2=3008, AC 3/4=0. Shipped scenarios declare the defaults.
Explicit zero must preserve single-exchange behavior. Admit subsequent queued
same-peer exchanges only if SIFS plus the full RTS/CTS/DATA/ACK exchange and
all ToF legs fit before the original TXOP deadline. End on failure, queue
exhaustion, peer change, channel switch, or shutdown. NAV announces the current
and one admitted next exchange, not an unused full limit. No aggregation,
CF-End cancellation, or PIFS recovery is modeled. Run tools/tests/test_txop.py
after installDist; assert actual frame timing, not only parsed configuration.

Timeline TXOP spans are recorded on successful DATA acknowledgments, using the
original transmit start. Initial failures produce no span; later failures must
not extend it beyond the last successful ACK. Keep this observational:
no scheduler events, random draws, or MAC decisions may depend on recording.
The optional txops payload stores holder/peer rows, AC, channel, start and
occupied duration. Render a borderless translucent background and duration
label only in the transmitting station row; hide them when that station is
hidden. Keep the background behind the grid and frames, and tolerate older
payloads without txops. Browser check:
node tools/tests/timeline-navigation.cjs --txop.

The saturated AC 1/AC 2 example runs for 200 ms, keeps a silent NAV listener,
and sets its two TXOP limits explicitly. Nonzero TXOP prefetches a saturation
successor through the existing empty_queue_ind path; keep explicit-zero timing
unchanged. Optional min_packet_size_byte bounds uniform data/saturation sizes
without changing RNG draws when omitted. TXOP duration labels belong above
frames, honor Labels, and use occupied time. Spectrum has no playback controls;
click its surface for instantaneous packet/power details.

Run node tools/tests/spectrum-navigation.cjs after spectrum UI changes; it checks
static rendering, click inspection and folded layout in headless Chrome.

Frame labels anchor inside the visible portion while panning. NAV triangles
have no text labels; the Labels control still governs frames, backoff and TXOPs.

Timeline paint order: TXOP background, grid, NAV triangles, backoff bars,
frames, then event labels. Keep both backoff bars above NAV and below frames.

TXOP labels use the frame labels' bold 10px font. They are white in dark mode;
in light mode they use the shared frameLabelColor rule.

Always draw positive backoff/CW durations at least one pixel wide. The ten-pixel
threshold applies only to backoff labels, never to the countdown rectangles.

The timeline TXOPs button defaults on and toggles both shading and duration
labels together, without hiding frames, NAVs, or backoff bars.

Frames cycles channel (default), PHY mode, outline, hidden. PHY palette keys
come from the recorded frame PHY label; preserve stable colors across channels
and use the actual selected fill for frame text contrast.

Backoff windows retain their fill and show slot borders above the countdown
fill, using cwTime/CW for spacing. Skip internal dividers only below one pixel
per slot; keep the outer border and the positive countdown visible.

NAV visualization defaults off. Keep its toggle available when NAV data exists;
turning display off does not change NAV recording or active-station filtering.

Keep View > Timeline visible but disabled when packets=false. Menu indices
always reserve its first position, including embedded console menus.
