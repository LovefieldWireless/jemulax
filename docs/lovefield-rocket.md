# Lovefield rocket landmark

Scenarios with `lovefieldRocket="true"` on `JE802Animation` include a 3D rocket in
their Cesium viewer and Google Earth Web KML/KMZ exports. The two Bern examples
and the 64-satellite constellation enable it. The default for other scenarios is
to omit the landmark.

The rocket is anchored at the Lovefield Wireless business pin:
**46.9256369 N, 7.4151673 E**, near Gartenstadtstrasse 5, 3098 Köniz. This is the
company website's directions-map pin, rather than the nearby street-address
entrance.

Its silver/slate body, round dark porthole, nozzle and three swept fins spaced
120° apart follow the existing Lovefield Wireless rocket logo. It is a triangle-mesh
interpretation of the logo. The broader body has a less pointed silhouette and no
round ground pad.

The rocket remains **20 m tall** in both Cesium and Google Earth, without a minimum
screen-size enlargement. In Cesium it is anchored to the displayed ellipsoid;
the KML uses coordinates relative to ground. It is a visual landmark and does not
add a simulated radio or change the radio configuration.

## Generate the assets

From the repository root, without external Python packages:

```sh
python3 tools/generate_lovefield_rocket.py
```

| Output | Purpose |
|---|---|
| `simulator/engine/webui/lovefield-rocket.json` | ENU/Z-up mesh rendered by Cesium |
| `simulator/engine/webui/lovefield-rocket.glb` | Standalone glTF 2.0/Y-up model for 3D applications |
| `simulator/engine/webui/lovefield-rocket.kml` | Native polygons, relative to ground, for Google Earth Web |

The exporter embeds the JSON mesh in the Cesium HTML and renders it synchronously.
Opening the exported viewer requires no separate model download or background
geometry worker for the rocket. Rerun the relevant scenario after changing the
assets to refresh its HTML and KML/KMZ exports.
