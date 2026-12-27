# Real Starlink geometry scenario

The CelesTrak GP snapshot retrieved on 16 December 2026 contains 11,147 unique
Starlink entries. This is the snapshot count, not the operational fleet count.
The catalogue and provenance are in `my-simulations/scenarios/catalogues/`.

```sh
python -m pip install -r tools/requirements-starlink.txt
python tools/generate_starlink.py
```

Run the generated `my-simulations/scenarios/examples/JemulaX_Starlink_Real.xml`.
Generated XML and traces are ignored by Git. All catalogue satellites plus 13
ground sites run without radio for 600 seconds from **2026-12-16 12:00 UTC**,
sampled every ten seconds. Invalid propagation aborts generation; no entries
are silently dropped. Other dates may require a fresher catalogue.

Propagation uses SGP4/WGS72, TEME positions, GMST rotation with UTC approximating
UT1, and WGS84 coordinates. Polar motion, maneuvers and precise Earth orientation
corrections are omitted. The viewer interpolates Cartesian samples. These are
public predictions, not operator ephemerides. Results include a catalogue manifest.

The offline [JemulaX Earth](earth-player.md) point viewer retains Follow, Overview, Loop, Labels, Orbits and Restart.
The selected orbit, Earth axis and equator start visible. Labels start off.
Follow keeps geographic north at the top. Showing every orbit or every label
is optional and more demanding. Orbit lines forecast one revolution from the starting
epoch in TEME. The viewer rotates them into Earth-fixed coordinates at playback time. Invalid forecast portions remain undrawn and are
reported in the manifest. Beams stays visible but disabled because the catalogue
provides no actual beam pointing, scheduling or coverage data.

`JEWirelessChannels radioEnabled="false"` skips radio attenuation caching and
rejects transmissions. The 4,096-address guard protects the dense radio cache;
it does not limit geometry-only scenes. Radio-enabled behavior stays unchanged.
`JE802Animation satelliteDisplay="points"` selects the compact exporter.

Validation: Gradle tests and `:engine:installDist`,
`python tools/tests/test_starlink.py`, and
`node tools/tests/constellation-navigation.cjs` against generated results.
The Python checks need the packages in `tools/requirements-starlink.txt`. Without
them the direct command fails and names the missing package. Unittest discovery
prints the same message and counts the four tests as skipped, not as passed.
