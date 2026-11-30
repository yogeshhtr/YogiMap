# Yogi Map 🗺

A clean, open map for Android in the spirit of Apple Maps: a full-screen map, big round buttons and a rounded bottom sheet, with large, easy-to-read text. No Google account or API key needed, and no ads or tracking.

## What it does

- **Maps:** Standard (OpenStreetMap), Terrain with contour lines (OpenTopoMap), Cycle (CyclOSM), Humanitarian and Satellite (Sentinel-2 cloudless). You can turn on an overlay of hiking routes. A blue dot shows where you are and which way you face. There is a compass and north-up button, a scale bar and zoom buttons.
- **Offline:** every map area you look at is kept on the phone (up to 200 MB to 2 GB, your choice), so it still shows without internet.
- **GPS info (like SW Maps):** latitude and longitude in decimal and DMS, UTM, plus code, altitude (above sea level on Android 14+), accuracy, speed, heading, and satellites used/in view for each system (GPS, GLONASS, Galileo, BeiDou…).
- **Any point:** tap or long-press the map to see that point's coordinates, address and ground height. You can then copy, share, save, route there or open it in another map app (Google Maps, Google Earth, Maps.me…).
- **Places (survey notes):** save points with a name, note, colour and photo (camera or gallery). Sort by nearest, newest or A–Z, filter by colour and edit the coordinates.
- **Tracks:** record routes with the screen off (Walk, Run, Hike, Cycle or Drive). Shows live distance, time, moving time, speed and climb. Each saved track has a height profile and can be shared or saved as GPX. If the phone kills the app, the track is recovered.
- **Health:** daily distance from the step counter and from walks you record, a goal ring, a 7- or 30-day chart, streaks and a calorie estimate. You can set your goal, weight and step length.
- **Tools:** measure distance and area (in m², ha, km², ropani and bigha), search places, go to coordinates, and get walk, cycle or car routes. Import and export GPX, KML and CSV.

## Data sources and their rules

| What | Source | Note |
|---|---|---|
| Map data | © OpenStreetMap contributors (ODbL) | tiles cached, no bulk download |
| Terrain | OpenTopoMap (CC-BY-SA) | |
| Cycle, Humanitarian | CyclOSM, HOT · tiles by OpenStreetMap France | |
| Satellite | Sentinel-2 cloudless – s2maps.eu by EOX IT Services GmbH (contains modified Copernicus Sentinel data 2020), CC BY-NC-SA 4.0 | free, non-commercial use with credit; about 10 m detail |
| Hiking routes | waymarkedtrails.org | |
| Search | Nominatim | at most 1 request a second, only when you press Search |
| Ground height | OpenTopoData, then Open-Elevation | on failure the app shows "not available" |
| Routes | FOSSGIS OSRM demo servers (routing.openstreetmap.de) | demo servers: they can be slow or down |

**Google maps (Roadmap, Satellite, Hybrid, Terrain)** work through Google's official **Map Tiles API** with your own API key. Open Maps → Add Google key in the app; the key stays on your phone. Google gives a free monthly amount, but you need a Google Cloud account with billing turned on. The app shows Google's required copyright for the area on screen. Yogi Map does not use the unofficial Google tile links that some QGIS plugins use, because Google's terms forbid them. Google Earth (3D) is not available, so use **Open in other map app** for that.

Permissions: location (only while the app is open or recording, with no background-location permission), notifications (for the recording notice) and physical activity (for steps).

Steps are added up when Yogi Map is open or recording, so open it once a day to keep the health numbers right.

## Build

GitHub Actions builds a signed release APK on every push. Download it from the latest release.
