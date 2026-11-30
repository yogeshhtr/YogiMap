# Yogi Map 🗺

A clean, open map and field-survey app for Android, in the spirit of Apple Maps and SW Maps. It has a full-screen map, big round buttons and a rounded panel that sits at the bottom on phones and at the side in landscape or on tablets. Text is large and easy to read. No ads, no tracking and no account needed.

## What it does

- **Maps (switch with 🗺):**
  - *Open:* OpenStreetMap, OpenTopoMap (contours), CyclOSM, Humanitarian.
  - *Imagery:* Sentinel-2 cloudless 2023 (whole world, 10 m), USGS aerial photos and topo maps (USA).
  - *NASA:* Blue Marble, ASTER 30 m terrain relief, Earth at night (2012), Black Marble (2016).
  - *With your own free key:* Google Roadmap, Satellite, Hybrid and Terrain (official Map Tiles API); Esri World Imagery (ArcGIS Location Platform); Tianditu 天地图 satellite, map and terrain with names.
  - *Overlays on top of any map:* hiking routes, railways, NASA hill shading.
- **Offline:** every map area you look at is kept on the phone (up to 200 MB to 2 GB).
- **GPS info:** latitude and longitude in decimal and DMS, UTM, plus code, altitude (above sea level on Android 14+), accuracy, speed, heading, and satellites used/in view for each system.
- **Compass:** a large dial with true or magnetic north, the local declination, a back bearing, mils, a sensor-accuracy and calibration hint, and a "hold reading" button. It can point to a target (any place, survey point or the map centre) and show the distance to it. The map can also turn with you: tap ➤ twice for heading-up.
- **Survey (like SW Maps):**
  - Collect **points, lines and areas** into your own layers, each with a colour. Every feature has a name or ID (P001, L001…), a code, notes and a photo.
  - **GPS point averaging:** stand still for 5, 15, 30 or 60 s, or until you stop. Each reading is weighted by its accuracy and poor ones are dropped. It shows the accuracy of the average and the spread of the readings, and takes off a pole/antenna height.
  - Line and area corners come from the **crosshair**, a tap on the map, a quick GPS average, or **walk mode** (a corner every few metres).
  - Names are drawn on the map. Tap a feature to see its coordinates, length, area (m², ha, km², ropani, bigha) and height range.
- **Export for GIS and CAD:**
  - **Shapefile .zip** (points, lines and areas, with .prj and attributes) for QGIS and ArcGIS.
  - **DXF** for AutoCAD and Civil 3D: one CAD layer per survey layer, 3D points and polylines in UTM metres with name labels.
  - **GeoJSON** and **KML** for QGIS, the web and Google Earth.
  - **CSV** with latitude/longitude and UTM easting/northing for every corner.
  - Coordinates in **UTM** (one zone for the whole job) or **WGS84**. You can also include saved places and tracks.
- **Converters for engineers:**
  - *Coordinates:* decimal ⇄ DMS ⇄ degrees-decimal-minutes ⇄ UTM ⇄ MGRS ⇄ **Nepal MUTM (Nagarkot)** ⇄ Nepal 1981 lat/lon ⇄ Web Mercator ⇄ plus code. Input can be lat/lon (any format), UTM or MUTM, and you can copy any line.
  - *Units:* length (including US survey foot, chain and haat), area (m², ha, acre, ft², **ropani-aana-paisa-daam**, **bigha-kattha-dhur**, with an R-A-P-D breakdown), angle (degrees, gon, mils, radians) and slope (%, degrees, 1:n, ‰).
  - *Point to point (COGO inverse):* ellipsoidal and grid distance, true, back and grid bearing, ΔE/ΔN in UTM and MUTM, height difference, slope and slope distance.
- **Nepal MUTM:** Everest 1830 (1937) ellipsoid, Nagarkot datum (Nepal 1981, EPSG:6207). Central meridians are 81°, 84° and 87° E, with scale 0.9999 and false easting 500 000 m, and the datum shift is EPSG:6208 (±0.3 m). The values match PROJ/pyproj to 0.1 mm. They are shown automatically inside Nepal (this can be changed in ⚙) and are available as an export coordinate system for Shapefile and DXF; CSV gets MUTM columns.
- **Accuracy:** distances use Vincenty's formula on the WGS84 ellipsoid. Areas are worked out in UTM and corrected for the UTM scale factor, so they match QGIS and AutoCAD. Go to coordinates accepts decimal degrees or UTM.
- **Places:** saved points with a name, note, colour and photo; import and export GPX, KML and CSV.
- **Tracks:** record routes with the screen off. Shows live distance, time, speed and climb, a height profile, and GPX share. A recording is recovered if the app is killed.
- **Health:** daily distance from the step counter and walks, a goal ring, a 7- or 30-day chart, streaks and a calorie estimate.
- **Tools:** measure distance and area, search places, walk, cycle and car routes (demo servers), and open the view in Google Maps or Google Earth.

## Map sources and their rules

| What | Source | Note |
|---|---|---|
| Map data | © OpenStreetMap contributors (ODbL) | viewed tiles are cached, never bulk-downloaded |
| Topographic | OpenTopoMap (CC-BY-SA) | |
| Cycle, Humanitarian | CyclOSM, HOT · tiles by OpenStreetMap France | |
| Sentinel-2 | s2maps.eu by EOX IT Services GmbH (contains modified Copernicus Sentinel data 2023), CC BY-NC-SA 4.0 | free for non-commercial use, with credit |
| NASA | NASA EOSDIS GIBS | free, with credit |
| USGS | The National Map | public domain (USA only) |
| Hiking / railways | waymarkedtrails.org, OpenRailwayMap (CC-BY-SA) | |
| Google | Google Maps Platform **Map Tiles API** | your own key; Google gives a free monthly amount (billing account needed) |
| Esri | ArcGIS Location Platform basemaps | your own free key |
| Tianditu 天地图 | National Platform for Common Geospatial Information Services, China | your own free key; CGCS2000 ≈ WGS84, no offset |
| Search, height, routes | Nominatim, OpenTopoData / Open-Elevation, FOSSGIS OSRM demo servers | used gently (1 request a second) |

**Not included, on purpose:**
- The unofficial Google tile links some QGIS plugins use, because Google's terms forbid them.
- Baidu and Gaode (AMap) maps, because they use China's shifted coordinates (GCJ-02/BD-09), which put GPS points 100–700 m off. That's not acceptable for surveying.

## Accuracy notes

Phone GPS is usually ±2–5 m in open sky; heights are less accurate than positions. For the best results:
- let the GPS settle outdoors for a minute;
- average 30–60 s per point;
- set the pole height;
- keep "Ignore readings worse than" at 5–10 m.

Heights are above sea level on Android 14+, and GPS ellipsoid heights on older phones.

Steps are added up when Yogi Map is open or recording, so open it once a day to keep the health numbers right.

## Build

GitHub Actions builds a signed release APK on every push. Download it from the latest release.
