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
