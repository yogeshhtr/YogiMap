# Yogi Map 🗺

The same code also builds **HTR Map** for Hydro Tunnelling and Research Pvt. Ltd (`HTRMap.apk` in each release): company name, colours and icon, Project tab first, Nepal MUTM exports, and no personal health tab.

A clean, open map and field-survey app for Android, in the spirit of Apple Maps and SW Maps. It has a full-screen map, big round buttons and a rounded panel that sits at the bottom on phones and at the side in landscape or on tablets. Text is large and easy to read. No ads, no tracking and no account needed.

## What it does

- **Maps (switch with 🗺):**
  - *Open:* OpenStreetMap, OpenTopoMap (contours), CyclOSM, Humanitarian.
  - *Imagery:* Sentinel-2 cloudless 2023 (whole world, 10 m), USGS aerial photos and topo maps (USA).
  - *NASA:* Blue Marble, ASTER 30 m terrain relief, Earth at night (2012), Black Marble (2016).
  - *QuickMapServices:* search the NextGIS QuickMapServices catalogue (the same one the QGIS plugin uses) inside the app and add a layer with one tap. Layers from providers whose terms forbid it are flagged.
  - *My layers:* add any XYZ tile URL, or import your QGIS “XYZ Tiles” connections file.
  - *Overlays on top of any map:* hiking routes, railways, NASA hill shading, surface water 1984–2021 (JRC).
- **Offline:** every map area you look at is kept on the phone (up to 200 MB to 2 GB).
- **GPS info:** latitude and longitude in decimal and DMS, UTM, plus code, altitude (above sea level on Android 14+), accuracy, speed, heading, and satellites used/in view for each system.
- **Compass:** a large dial with true or magnetic north, the local declination, a back bearing, mils, a sensor-accuracy and calibration hint, and a "hold reading" button. It can point to a target (any place, survey point or the map centre) and show the distance to it. The map can also turn with you: tap ➤ twice for heading-up.
- **🌍 3D Earth (like Google Earth, from open data):** a turning globe with real 3D mountains (AWS Terrain Tiles) and Sentinel-2 satellite pictures, OSM or topo maps, height exaggeration, tilt and rotate, with your survey and places shown on it. It is powered by the open-source MapLibre engine. **Open in Google Earth app** sends your survey, places and tracks to the real Google Earth app as KML.
- **🛰 Satellite tab:**
  - *Live NASA layers on any map, with a date picker:* daily true-colour pictures (MODIS Terra, VIIRS NOAA-20), flood water (3-day), water seen through clouds by Sentinel-1 radar (NASA OPERA, 30 m), vegetation health (NDVI), snow cover, ground temperature, haze/smoke/dust, land cover, built-up areas, population density, night lights, and JRC surface-water history.
  - *Compare years:* Sentinel-2 cloud-free pictures for 2016–2024, plus **change detection**, which marks lost vegetation, new vegetation and other changes such as buildings, roads, landslides and rivers.
  - *Data for a place:* weather and 7-day forecast, **river-flow forecast (GloFAS)**, rainfall for the last 12 months (ERA5), air quality (CAMS), and sun position, sunrise and sunset.
  - *Hazards and space:* earthquakes (USGS, live), natural events (NASA EONET: fires, storms, floods, volcanoes, landslides), and the live position of the ISS.
- **Terrain analysis (30 m elevation model, on the phone):**
  - Ground height, slope and aspect for any point.
  - Elevation profiles of lines, tracks and measurements.
  - **Catchment/watershed delineation:** priority-flood depression filling, then D8 flow. It gives the area, outlet, mean slope, longest flow path and Kirpich time of concentration, and the boundary can be saved as a survey area for SHP/DXF.
  - **Volume/reservoir capacity:** cut/fill to a design level and an area–capacity curve.
  - **Line of sight/radio link:** Earth's curvature (k = 4/3) and the 60 % Fresnel zone.
- **Survey (like SW Maps):**
  - Collect **points, lines and areas** into your own layers, each with a colour. Every feature has a name or ID (P001, L001…), a code, notes and a photo.
  - **GPS point averaging:** stand still for 5, 15, 30 or 60 s, or until you stop. Each reading is weighted by its accuracy and poor ones are dropped. It shows the accuracy of the average and the spread of the readings, and takes off a pole/antenna height.
  - Line and area corners come from the **crosshair**, a tap on the map, a quick GPS average, or **walk mode** (a corner every few metres).
  - Names are drawn on the map. Tap a feature to see its coordinates, length, area (m², ha, km², ropani, bigha) and height range.
- **Projects for site visits (like SW Maps):** each project has its own points, lines, areas, layers, photos and tracks. Save a point where you stand with the blue 📍+ button, or tap the map and choose *Add to project*. Every point keeps its position, height and any number of photos.
  - *Videos and voice notes:* record a video or a voice note on any point. Videos are made smaller on the phone (480p, about 8 MB a minute, or 720p). KMZ, KML, DXF, CSV and Shapefile show each file's name at its point; the project ZIP holds the files and an `OPEN-ME.html` page that plays them.
  - *Follow layout:* live chainage and left/right offset along any line, such as an alignment from a KML drawing.
  - *Export a project:* KMZ with the photos inside, DXF, P,N,E,Z,D points for Civil 3D, Shapefile, CSV, GPX, GeoJSON, or everything in one ZIP. Save it or send it straight to WhatsApp or email.
  - *Heights* are above sea level wherever the phone's GPS chip reports the geoid correction, even on older Android.
- **Open KML and KMZ drawings** (Google Earth, AutoCAD, QGIS), from inside the app or from a file manager, WhatsApp or email. Each file is kept as a map layer you can show, hide, recolour, tap, copy to Survey or remove. KMZ ground pictures are shown too.
- **Export for GIS and CAD:**
  - **KMZ** for Google Earth.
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
| Esri satellite | Esri World Imagery public tiles | Powered by Esri; Source: Esri, Vantor, Earthstar Geographics, and the GIS User Community. Esri's licence does not clearly cover keyless use in other apps, so treat it as personal use |
| USGS | The National Map | public domain (USA only) |
| Hiking / railways | waymarkedtrails.org, OpenRailwayMap (CC-BY-SA) | |
| NASA satellite layers and events | NASA EOSDIS GIBS, NASA EONET | open, credit NASA |
| Water history | EC JRC / Google Global Surface Water | open, with credit |
| Terrain (3D and analysis) | AWS Terrain Tiles (Mapzen: SRTM, GMTED2010, ETOPO1 and others) | open, with credit |
| Weather, river flow, rainfall, air | Open-Meteo (CC BY 4.0): national models, GloFAS (Copernicus), ERA5, CAMS | free for non-commercial use |
| Earthquakes | USGS | public domain |
| ISS | wheretheiss.at | free |
| 3D engine | MapLibre GL JS (BSD-3), loaded from unpkg | needs internet the first time |
| Search, height, routes | Nominatim, OpenTopoData / Open-Elevation, FOSSGIS OSRM demo servers | used gently (1 request a second) |

**Not included, on purpose:** the unofficial Google, Bing and Esri tile links that QGIS plugins such as QuickMapServices use. Those providers' terms don't allow it, so they aren't built in. You can still add any XYZ layer yourself (or import your QGIS connections), at your own responsibility. Google Earth itself can't be embedded in other apps; use **3D Earth** or **Open in Google Earth app** instead. Baidu and Gaode (AMap) use shifted Chinese coordinates (GCJ-02/BD-09), which would put survey points 100–700 m off.

## Accuracy notes

Satellite-derived data has limits: the 30 m elevation model is about ±10–16 m vertically, GloFAS river flow is on a 5 km grid, and ERA5 rainfall is on a 25 km grid. They are good for planning and feasibility, not for final design. Phone GPS is usually ±2–5 m in open sky; heights are less accurate than positions. For the best results:
- let the GPS settle outdoors for a minute;
- average 30–60 s per point;
- set the pole height;
- keep "Ignore readings worse than" at 5–10 m.

Heights are above sea level on Android 14+, and GPS ellipsoid heights on older phones.

Steps are added up when Yogi Map is open or recording, so open it once a day to keep the health numbers right.

## Build

GitHub Actions builds a signed release APK on every push. Download it from the latest release.

## About

Made by **Yogesh Sharma Neupane** · [yogeshsn.com.np](https://yogeshsn.com.np/)
