# JemulaX Earth

Run the Bern satellite pass, the 64-satellite constellation or the ETH Zurich
mobile example. Open `results/<run>/index.html` and choose **View > 3D Animation**.
To open the 3D player on its own, use the generated
`results/<run>/animation/<run>-earth.html` in a WebGL 2 browser. The HTML contains
the renderer, maps and tracks. Copying this one file is sufficient for playback.
The console can display a saved run with its current results viewer, but the
animation controls come from the run's own Earth HTML file. To update those
controls, rerun the scenario with **3D Animation** enabled.

## Explore a run

The camera button shows the active mode. Click it to cycle through **Follow**
→ **Inspect** → **Overview** → **Follow**. The point-only fleet viewer skips
Inspect. Double-click the globe to explore a location.

**Shift + drag** pans the map independently of the selected device. Drag
without Shift to orbit the new target. The wheel and zoom buttons change
the distance. Zoom out for longer trips, then zoom in to load finer detail.
With north up, drag the map right and slightly up to travel southwest from
Zürich towards Bern. The coordinates in the left panel show the current
target. Click **View: Follow** to return to the selected device.

- **Follow** keeps geographic north at the top as the selected satellite or
  ground device moves. Drag to orbit and pinch or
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
- **Orbits** shows the polar axis and equator along with the paths. Drag to see the tilt from different
  angles. **Atmosphere** switches off the blue rim and twilight glow.
- **Labels** starts off and controls device names. **Place names** works independently.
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

In Getting Started, both antennas are omnidirectional. Gold rings identify a
fixed transmitter and cyan rings a mobile one. These markers illustrate the
antenna pattern. Their radius uses the scenario's coverage range capped at
1 km (50 m in Getting Started). The rings do not predict signal strength.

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
The regular player embeds its KML tracks with UTC samples and antenna
commands directly in the HTML. Fleet exports embed the `-orbits.json` catalogue. Both use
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

**3D terrain** starts enabled. Drag to orbit and scroll or pinch to zoom. Double-click the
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

### Online detail and lighting

For a daytime view of Oahu, follow **Ground Station Hawaii** in the
64-satellite example and switch to **Inspect**. Double-click a ridge inland from
Honolulu to explore it. Drag to look across the slopes and scroll to zoom.
The dish measures 20 m across in Follow, Inspect and terrain exploration.
Only Overview enlarges the dish for visibility from space.

| Switch | Default | Effect |
|---|---|---|
| Daylight | On | Lights the current view from above and to the northwest, including terrain and devices. The simulation clock, trajectories and playback stay unchanged. Turn it off to restore simulated lighting. |
| 3D terrain | On | Shows embedded relief and requests more elevation detail below 350 km when following or inspecting a ground device or exploring a point. |
| Online imagery | On | Adds Esri aerial photography in Follow, Inspect and Explore, independently of elevation. |
| Buildings | On | Shows bundled buildings and loads nearby structures below 30 km. In Switzerland this includes swisstopo buildings, trees and transport infrastructure. |
| Place names | Off | Shows Swiss geographic names at scales appropriate to the camera distance. |
| Progressive loading | On | Shows a terrain preview and draws other map features as tiles arrive. Turn off to wait for each layer's final batch. |
| Shared tile cache | On | Reuses downloaded map tiles across results in this browser. Turn off to bypass storage and fetch fresh tiles, or choose **Clear saved tiles** to delete the shared copies. |

The online switches send visible tile coordinates to their respective services.
The Swiss layers use [swisstopo 3D Tiles](https://docs.geo.admin.ch/visualize-data/3d-tiles.html).
Each export contains coverage indexes and three reusable tree shapes.
Tree positions, swissTLM3D structure meshes and swissNAMES3D names load
around the current ground target, subject to coverage. To refresh the indexes
and tree shapes, run `node tools/generate_swiss_layers.cjs _project/swiss-layers`.
The viewer downloads [Mapzen Terrain Tiles](https://registry.opendata.aws/terrain-tiles/)
in [Terrarium format](https://github.com/tilezen/joerd/blob/master/docs/formats.md#terrarium)
at zoom levels up to 14. See the [terrain data credits](https://github.com/tilezen/joerd/blob/master/docs/attribution.md).
The grid spacing shown with the map credits depends on latitude and zoom.
Source accuracy and mesh detail vary. Near the Hawaii station the Inspect
view uses about 71 m spacing. Zooming towards the ridges requests finer grids.
The viewer retains finer embedded Swiss terrain and fades the online grids
into their surroundings. The online services use Web Mercator, up to about 85° latitude.

**Buildings** loads a 3 × 3 group of zoom-14 vector tiles starting
at the target. The group moves with the target and covers about 5 km across
in Zürich. Buildings farther away, including those on a distant horizon,
are outside this window. The viewer extrudes [OpenStreetMap](https://www.openstreetmap.org/copyright)
footprints from [OpenFreeMap](https://openfreemap.org/) using the
[OpenMapTiles building layer](https://openmaptiles.org/docs/schema/#building).
Heights are approximate, with a 5 m fallback. In Switzerland, detailed
[swisstopo models](#buildings) replace nearby footprints as they arrive.
Bundled models take priority inside the campus area. All map layers are
visual only and have no effect on the simulation.

While tiles load or if a request fails, the player can still draw the embedded
maps and elevation. The map credits show loading progress, partial coverage,
offline fallback and the number of saved tiles. Toggle a layer off and on to retry.

### Reuse tiles across simulations

With **Shared tile cache** enabled, a tile loaded in one result is available
to any other result that shows the same area at the same zoom. Enable the
desired online layer even when revisiting a location offline. Its saved
tiles load first and the bundled maps cover gaps. **Clear saved tiles** removes saved
tiles for all results that share this cache. Already displayed maps stay
visible. The browser's own HTTP cache is separate.

The console's **Clear Results** deletes a scenario's results folder after
confirmation. It leaves the shared tiles available for other simulations.

The player saves compressed tiles in a local IndexedDB database called
`jemulax-earth-tiles`. Each browser profile and site has its own storage.
For consistent sharing, open results through the same console address and
port. For example, `localhost:8080` and `127.0.0.1:8080` have separate
stores. Chrome also shares tiles among HTML files opened directly from disk,
in a separate cache from the console. Browsers that block local storage
show **Memory only**. The player keeps at most 64 decoded elevation tiles and
72 decoded imagery tiles in memory while open. The building layer keeps the
current group of up to nine footprint tiles and nearby Swiss detail tiles.

The shared store holds up to 2,048 tiles, evicting the oldest in batches.
The displayed count includes stored entries awaiting refresh. Downloads with
a cache lifetime use it. The default is 30 days when no lifetime is specified.
OpenFreeMap tiles expire after at most seven days so newer map data can appear.
The cache also respects the expiry headers on swisstopo model tiles.
Tile URLs reveal the areas viewed. Online tiles stay out of exported result
files, and clearing browser site data also removes the shared cache.

### Rebuilding the embedded grids

The offline player needs no terrain service at runtime. To rebuild its grids,
run the following from the project root with Node 22 or newer. The generator
caches source tiles and decodes them directly. The [credits](../simulator/engine/webui/earth-blue-marble-CREDITS.txt)
include the source URLs and checksums of the packaged grids and photos.

```sh
npm install --prefix tools --no-save --no-package-lock --ignore-scripts pngjs@7.0.0
node tools/generate_terrain.cjs _project/terrain-cache simulator/engine/webui/earth/terrain.gz
```

## Buildings

**Buildings** starts on. The same switch controls bundled models, online
buildings, Swiss trees and infrastructure. Switch it off to hide these
features and cancel their pending downloads. **Place names** works independently.

In Switzerland, follow a ground station or double-click the ground to move
the detailed area. The viewer requests nearby
[swissBUILDINGS3D tiles from swisstopo](https://docs.geo.admin.ch/visualize-data/3d-tiles.html)
and decodes the roof and wall meshes in a background worker. The status shows
the number of Swiss models and remaining simple footprints. Detail varies with
source coverage. Outside the detailed area, or if a download fails, the viewer
keeps the available OpenFreeMap footprints. The models have no effect on radio
propagation or device motion.

The player embeds a compact availability index of the
[16 November 2026 national catalogue](https://3d.geo.admin.ch/ch.swisstopo.swissbuildings3d.3d/v1/20261116/tileset.json).
Each target uses up to 5 × 5 cells of the finer 3.0 grid and 3 × 3 cells of
the larger 2.0 grid where the catalogue lists them. The index contains no
building geometry. Rebuild it with
`node tools/generate_swiss_buildings.cjs _project/swiss-index`.
This downloads the source manifests once. The browser uses the bundled
Draco 1.5.7 decoder to read B3DM tiles from the shared cache or swisstopo.

The **Buildings** switch in Getting Started and ETH enables a 296-feature local
mesh from © swisstopo, [swissBUILDINGS3D via 3D Tiles](https://docs.geo.admin.ch/visualize-data/3d-tiles.html).
The snapshot uses the [16 November 2026 tileset](https://3d.geo.admin.ch/ch.swisstopo.swissbuildings3d.3d/v1/20261116/sb3_0/tileset17.json)
and its 29 B3DM files under `11/{x}/{y}.b3dm`, x = 1332–1336 and y = 1606–1611,
excluding the absent 1335/1608. Geometry is local to ETH and appears within
30 km. The bundled mesh is visible by default, works offline and takes
priority over online models in its area. Several illustrative pedestrian
routes pass through real buildings.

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
Node 22 or newer. Install the Node package for the offline converter.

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
maps. **Online imagery** and **3D terrain** request aerial photos and
elevation in ground views by default. **Buildings** requests nearby buildings
and Swiss trees and infrastructure. Playback and the bundled assets work offline.

After generating the corresponding results, exercise the player with headless
Chrome. Set `CHROME_BIN` to override its location. The fleet check uses HTTP
and the other checks open the HTML from disk.

```sh
node tools/tests/earth-geometry.cjs
node tools/tests/constellation-navigation.cjs results/JemulaX_Bern_Satellite_Pass
node tools/tests/constellation-navigation.cjs results/JemulaX_Constellation_64
node tools/tests/constellation-navigation.cjs results/JemulaX_Constellation_64 --tiles
# The next two checks also require the Sat01 Madrid ToF result.
node tools/tests/constellation-navigation.cjs results/JemulaX_Constellation_64 --shared
node tools/tests/constellation-navigation.cjs results/JemulaX_Constellation_64 --shared --http
node tools/tests/constellation-navigation.cjs results/JemulaX_ETH_Zurich_Mobile
node tools/tests/constellation-navigation.cjs
```
