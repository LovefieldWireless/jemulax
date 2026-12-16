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

Viewer templates live in simulator/engine/webui/viewer. Cesium lives in
simulator/engine/webui/cesium-trajectory.html. Change templates for future runs.
Existing result pages are copies and may need refreshing during manual checks.
Animation files belong in the result folder's animation subfolder. Keep their
relative links valid both through the console and when opened from disk.

Run Gradle tests and installDist after Java or packaged-resource changes.
Use tools/tests/timeline-navigation.cjs for browser navigation checks after
generating the RTS/CTS baseline result. Set CHROME_BIN when needed.
Bound manual simulation runs and suppress automatic browser launches in batches.
The local golden-master harness can compare legacy numerical results.
Record intentional output-format changes separately from numerical changes.

Keep the default 5 ms packet window, active-station filter, persisted theme,
and panel hide/pin controls consistent with USER_GUIDE.md.
Do not commit generated results or browser profiles. Do not push without user
authorization.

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

Geographic exports expose kmzFile independently of optional animationFile.
Keep Download kmz in Options. No separate map view is generated. With heatmaps
on, export optional black plus enabled white/power ground layers; translucent
power polygons sit above white. Preserve self-contained native geometry in KMZ.

Device earthModel values include mobile (original user.dae person), cellTower,
groundStation (dish), satellite and accessPoint. Keep KML and Cesium geometry
consistent, hide device pin/point icons, and preserve radio settings independently.
Ground backdrops are opaque terrain-draped rectangles under translucent power.

Cell towers reuse Antenna.dae geometry/material colors. Optional showBuildings
loads public Swiss 3D Tiles and normalizes their display ground elevation; it
does not change simulation coordinates or add building attenuation.
