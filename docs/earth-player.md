# JemulaX Earth

Run the Bern satellite pass, the 64-satellite constellation or the ETH Zurich
mobile example. Open `results/<run>/index.html` and choose **View > Animation**.
To open the 3D player on its own, use the generated
`results/<run>/animation/<run>-earth.html` in a WebGL 2 browser. The HTML contains
the renderer, maps and tracks. Copying this one file is sufficient for playback.
Older exports keep their original viewer until regenerated.

## Explore a run

The camera button shows the active mode. Click it to cycle through **Follow**
→ **Inspect** → **Overview** → **Follow**. The point-only fleet viewer skips
Inspect. The **Alps** button at the bottom of the controls opens the Swiss terrain view.

- **Follow** tracks the selected satellite in its direction of travel or a
  ground device in local geographic coordinates. Drag to orbit and pinch or
  scroll to adjust range. The red compass needle at the upper right points
  north. Click it to align the camera with geographic north and keep following
  the selected device.
  Choosing another device smoothly flies the camera to it, including while paused.
  Inspect keeps its close-up mode and your camera elevation angle. Dragging, zooming or changing the view ends
  the flight; reduced-motion settings use an immediate change.
- **Inspect** brings a satellite, dish, tower, access point or pedestrian
  into close view. Choosing another device keeps the close-up.
- **Overview** fixes the camera relative to space. Select a satellite to
  highlight its orbit without moving the camera. **All** restores the group view.
- **Earth axis** draws the polar axis and equator. The Sun button frames the
  night side with the Sun near the limb. Drag to see the tilt from different
  angles. **Atmosphere** switches off the blue rim and twilight glow.
- The slider seeks within one playback interval. The speed menu includes
  reverse playback. **Restart** restores the recorded start time, selection
  and speed while preserving the **Loop** setting.
- The [fleet example](starlink-constellation.md) draws points for scale.
  Its orbit and label controls cycle between selected, all and off. Labels
  in dense areas are thinned to reduce overlap. There are no beam commands
  or individual model close-ups in this mode.

## Antenna patterns

**Beams** cycles **Off → Always → Activities → Off** and starts at **Always**.
The mode applies to all devices in Follow, Inspect, Overview and terrain exploration,
regardless of the selected target. Activities shows a device's pattern when it
transmits any frame (including control frames) within that animation sample.
Samples use `trajectoryInterval_ms`, aligned with the evaluation start time.
The pattern disappears in the next sample unless that sample also contains a
transmission. Pausing, seeking and reverse playback use the displayed simulation time. Orbit preview does not invent new
transmissions. Older exports need a new simulation run to include activity data.
The fleet viewer keeps Beams disabled because its catalogue has no antenna data.

## Looping a complete orbit

In the 64-satellite and Bern pass examples, Earth rotates about 23.92° per
orbit. With **Loop** on, the satellites continue along their paths in space
as Earth, the sky and the UTC clock advance. The slider wraps once per orbit.
Turn Loop off to return to the same point in the recorded orbit.

Outside the recorded interval the player displays **Orbit preview**. Beam
directions are estimates using the closest visible station within 60° of
nadir, or straight down when none qualifies. The original antenna commands
apply within the recording. Playback never changes the saved results.
Partial passes, stepped tracks, mixed ground motion and fleet forecasts
replay their recorded interval.

## Geometry and time

[JE802EarthPlayer](../simulator/engine/src/visualization/JE802EarthPlayer.java)
bundles the [viewer sources](../simulator/engine/webui/earth) from the engine jar.
The regular export embeds its exact `-track.kml` with UTC samples and antenna
commands. Fleet exports embed the `-orbits.json` catalogue. Both use
`JE802Control startDateTime` with the legacy trajectory epoch fallback.

The globe shader intersects each view ray with a WGS84 ellipsoid. Models and
ground layers use camera-relative coordinates to retain precision. Satellite
geometry and dishes are generated from local primitives. The original person
and tower meshes supply their triangle positions and tower colors. Orbital
display sizes are exaggerated. These choices leave simulation geometry and
radio calculations unchanged.

Earth-fixed samples rotate into the inertial frame at their own sample times
using the trace generator's rotation rate. TEME forecasts use Greenwich mean
sidereal time. The overview camera uses ecliptic north unless aligned to
geographic north. US Naval Observatory approximations for
[solar coordinates](https://aa.usno.navy.mil/faq/sun_approx) and
[sidereal time](https://aa.usno.navy.mil/faq/GAST) use UTC as an approximation
to UT1. The obliquity is about 23.44°. The atmosphere and stars are illustrative.
The night lights come from a fixed composite.

## Terrain

**3D terrain** starts enabled. **Alps** looks towards the Eiger, Mönch
and Jungfrau. Drag to orbit and scroll or pinch to zoom. Double-click the
ground to move the camera target. The readout shows latitude, longitude and
approximate model height at the target. Use **Follow** to return to the run.
The simulation clock continues while exploring.

The player draws an indexed WGS84 mesh with denser triangles near the target.
It uses the [swisstopo Terrain Service](https://docs.geo.admin.ch/visualize-data/terrain-service.html)
snapshot from 1 January 2025 for Switzerland. The regional grid spacing is
roughly 240 m, with finer grids around the Jungfrau massif (about 50 m) and
Zurich (about 25 m). These are resampled grid spacings. Source detail varies.
For the rest of the globe, [Mapzen Terrain Tiles](https://registry.opendata.aws/terrain-tiles/)
at zoom 3 give a coarse overview, about 20 km per sample at the equator.
Negative heights are clipped to sea level. Coverage fades out near ±85°.
Heights are for visualization and use no vertical datum conversion.

Where a building mesh or heatmap uses a flat site, the viewer raises this
plane and the ground devices together. Elevation stays constant within 850 m
of the site centre and blends into the regional terrain by 2.2 km. The
original positions, KML and radio calculations are unchanged. The viewer
does not model radio blockage by ridges.

The offline player needs no terrain service at runtime. To rebuild its grids,
run the following from the project root with Node 22 or newer. The generator
caches source tiles and decodes them directly. The [credits](../simulator/engine/webui/earth-blue-marble-CREDITS.txt)
include the source URLs and checksums of the packaged grids and photos.

```sh
npm install --prefix tools --no-save --no-package-lock --ignore-scripts pngjs@7.0.0
node tools/generate_terrain.cjs _project/terrain-cache simulator/engine/webui/earth/terrain.gz
```

## Buildings

Enable **Buildings** in the ETH example. The player embeds a 296-feature local
mesh from © swisstopo, [swissBUILDINGS3D via 3D Tiles](https://docs.geo.admin.ch/visualize-data/3d-tiles.html).
The snapshot uses the [16 November 2026 tileset](https://3d.geo.admin.ch/ch.swisstopo.swissbuildings3d.3d/v1/20261116/sb3_0/tileset17.json)
and its 29 B3DM files under `11/{x}/{y}.b3dm`, x = 1332–1336 and y = 1606–1611,
excluding the absent 1335/1608. Geometry is local to ETH and appears within
30 km. Buildings start hidden because several illustrative pedestrian routes
pass through real buildings. They do not affect propagation.

For a visual check, follow **ETH Main Building AP**, change **Radio power** to
**Aerial photo** and toggle **Buildings** while looking straight down. The
ETH export includes a 4096 × 4096 [SWISSIMAGE](https://www.swisstopo.admin.ch/en/orthoimage-swissimage-10)
photo from © swisstopo. It takes precedence over online imagery inside the
campus area. Compare the bases of walls with paths and streets. Roofs in a
flat aerial photograph can appear displaced, especially on tall buildings.

The [WMS request](../simulator/engine/webui/earth-blue-marble-CREDITS.txt)
covers a square in EPSG:3857 from (950813, 6002962) to (952349, 6004498).
The renderer computes a local Web Mercator origin in double precision and
projects nearby ground intersections relative to it. This keeps the photo
and online tiles aligned with the WGS84 mesh as the camera moves.

For another site, put the downloaded swisstopo v3 Draco-compressed B3DM files
in one directory, including any subdirectories. Choose a centre within 655 m
east and north of every vertex. Run the converter from the project root using
Node 22 or newer. Only the converter needs the Draco decoder.

```sh
npm install --prefix tools --no-save --no-package-lock --ignore-scripts draco3d@1.5.7
node tools/generate_buildings.cjs path/to/tiles 8.5482 47.3764 my-simulations/campus.gz
```

Pass longitude first and latitude second in degrees. Set
`showBuildings="true" buildingMesh="my-simulations/campus.gz"` on
`JE802Animation` and rerun the scenario. The converter expects the flat glTF
nodes, RTC centre, batch IDs and height fields in the swisstopo v3 snapshot.
It applies the node transforms and uses each building's measured height to
place it on the local zero plane. Basement walls may extend below the plane.
The gzip payload contains the JXB1 header,
feature count and WGS84 centre followed by triangle vertices in local
east/north/up coordinates quantized to 2 cm.

## Maps and validation

NASA Earth Observatory supplies the embedded
[Blue Marble August topography](https://science.nasa.gov/earth/earth-observatory/blue-marble-next-generation/base-topography/)
and [Black Marble 2016](https://science.nasa.gov/earth/earth-observatory/earth-at-night/maps/)
maps. Optional **Online imagery** requests Esri World Imagery tiles in Follow
and exploration views. Embedded maps remain visible if tiles fail to load. No other viewer
features need a network connection.

After generating the corresponding results, exercise the player with headless
Chrome. Set `CHROME_BIN` to override its location. The fleet check uses HTTP
and the other checks open the HTML from disk.

```sh
node tools/tests/earth-geometry.cjs
node tools/tests/constellation-navigation.cjs results/JemulaX_Bern_Satellite_Pass
node tools/tests/constellation-navigation.cjs results/JemulaX_Constellation_64
node tools/tests/constellation-navigation.cjs results/JemulaX_ETH_Zurich_Mobile
node tools/tests/constellation-navigation.cjs
```
