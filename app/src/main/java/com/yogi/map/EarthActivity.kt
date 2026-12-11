package com.yogi.map

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.FrameLayout
import java.util.Locale

/**
 * 3D Earth: a globe with real 3D mountains, open satellite pictures and the person's survey,
 * drawn by MapLibre GL JS (open source) in a WebView. Like Google Earth, but from open data.
 */
class EarthActivity : Activity() {
    companion object {
        /** Survey and places as GeoJSON, handed over from the map. */
        var geojson: String = "{\"type\":\"FeatureCollection\",\"features\":[]}"
    }

    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        window.statusBarColor = Color.BLACK
        val lat = intent.getDoubleExtra("lat", 27.7172)
        val lon = intent.getDoubleExtra("lon", 85.324)
        val zoom = intent.getDoubleExtra("zoom", 10.0)
        val root = FrameLayout(this)
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.cacheMode = WebSettings.LOAD_DEFAULT
        web.settings.userAgentString = web.settings.userAgentString + " " + Net.UA
        web.webChromeClient = WebChromeClient()
        web.setBackgroundColor(Color.BLACK)
        root.addView(web, FrameLayout.LayoutParams(MATCH, MATCH))
        val close = label("✕", 22f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = ripple(0x99000000.toInt(), 24f)
            setOnClickListener { finish() }
        }
        root.addView(close, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END).also { it.setMargins(0, dp(12), dp(12), 0) })
        setContentView(root)
        val html = HTML
            .replace("__LAT__", String.format(Locale.US, "%.6f", lat))
            .replace("__LON__", String.format(Locale.US, "%.6f", lon))
            .replace("__ZOOM__", String.format(Locale.US, "%.2f", zoom.coerceIn(1.0, 16.0)))
            .replace("__GEO__", geojson.replace("</", "<\\/"))
        web.loadDataWithBaseURL("https://yogimap.app/earth", html, "text/html", "utf-8", null)
    }

    override fun onDestroy() { web.destroy(); super.onDestroy() }

    @Deprecated("old API")
    override fun onBackPressed() { finish() }
}

fun MainActivity.openEarth(lat: Double = Double.NaN, lon: Double = Double.NaN, zoom: Double = Double.NaN) {
    val c = map.mapCenter
    EarthActivity.geojson = try {
        Export.geojson(Export.collect(true, true, false, true))
    } catch (_: Exception) { "{\"type\":\"FeatureCollection\",\"features\":[]}" }
    startActivity(Intent(this, EarthActivity::class.java)
        .putExtra("lat", if (lat.isNaN()) c.latitude else lat)
        .putExtra("lon", if (lon.isNaN()) c.longitude else lon)
        .putExtra("zoom", if (zoom.isNaN()) map.zoomLevelDouble - 1 else zoom))
}

private const val ML = "https://unpkg.com/maplibre-gl@5.24.1/dist"

private val HTML = """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<link href="$ML/maplibre-gl.css" rel="stylesheet">
<script src="$ML/maplibre-gl.js"></script>
<style>
html,body,#m{margin:0;padding:0;height:100%;width:100%;background:#000;font-family:sans-serif}
#bar{position:absolute;left:8px;right:72px;top:12px;display:flex;flex-wrap:wrap;gap:6px}
#bar button{font-size:15px;padding:9px 12px;border:0;border-radius:18px;background:rgba(255,255,255,.92);color:#1c1c1e;font-weight:600}
#bar button.on{background:#007AFF;color:#fff}
#msg{position:absolute;left:12px;right:12px;bottom:40px;color:#fff;background:rgba(0,0,0,.6);padding:10px;border-radius:10px;font-size:14px;display:none}
.maplibregl-ctrl-attrib{font-size:10px}
</style></head><body><div id="m"></div>
<div id="bar">
<button id="bSat" class="on" onclick="base('sat')">🛰 Satellite</button>
<button id="bOsm" onclick="base('osm')">🗺 Map</button>
<button id="bTopo" onclick="base('topo')">⛰ Topo</button>
<button id="b3d" class="on" onclick="toggle3d()">3D</button>
<button onclick="ex()">↕ <span id="ex">1.5</span>×</button>
<button onclick="m.easeTo({bearing:0,pitch:0})">⬆N</button>
<button id="bGlobe" class="on" onclick="globe()">🌍 Globe</button>
</div><div id="msg"></div>
<script>
function say(t){var e=document.getElementById('msg');e.textContent=t;e.style.display='block';}
if(!window.maplibregl){say('3D Earth needs an internet connection the first time (to load the open-source MapLibre 3D engine).');}
var exa=1.5, on3d=true, isGlobe=true;
var geo=__GEO__;
var style={version:8,projection:{type:'globe'},
 glyphs:'https://demotiles.maplibre.org/font/{fontstack}/{range}.pbf',
 sources:{
  sat:{type:'raster',tiles:['https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2024_3857/default/g/{z}/{y}/{x}.jpg'],tileSize:256,maxzoom:15,attribution:'Sentinel-2 cloudless 2024 by EOX (Copernicus Sentinel data 2024)'},
  osm:{type:'raster',tiles:['https://tile.openstreetmap.org/{z}/{x}/{y}.png'],tileSize:256,maxzoom:19,attribution:'© OpenStreetMap contributors'},
  topo:{type:'raster',tiles:['https://a.tile.opentopomap.org/{z}/{x}/{y}.png','https://b.tile.opentopomap.org/{z}/{x}/{y}.png'],tileSize:256,maxzoom:17,attribution:'© OpenStreetMap contributors, SRTM · © OpenTopoMap (CC-BY-SA)'},
  dem:{type:'raster-dem',tiles:['https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png'],encoding:'terrarium',tileSize:256,maxzoom:14,attribution:'Terrain: AWS Terrain Tiles (Mapzen)'},
  hs:{type:'raster-dem',tiles:['https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png'],encoding:'terrarium',tileSize:256,maxzoom:14},
  survey:{type:'geojson',data:geo}
 },
 layers:[
  {id:'bg',type:'background',paint:{'background-color':'#0b1a2e'}},
  {id:'sat',type:'raster',source:'sat'},
  {id:'osm',type:'raster',source:'osm',layout:{visibility:'none'}},
  {id:'topo',type:'raster',source:'topo',layout:{visibility:'none'}},
  {id:'hill',type:'hillshade',source:'hs',paint:{'hillshade-exaggeration':0.25}},
  {id:'sfill',type:'fill',source:'survey',filter:['==',['geometry-type'],'Polygon'],paint:{'fill-color':'#34C759','fill-opacity':0.3}},
  {id:'sline',type:'line',source:'survey',filter:['!=',['geometry-type'],'Point'],paint:{'line-color':'#FFCC00','line-width':3}},
  {id:'spt',type:'circle',source:'survey',filter:['==',['geometry-type'],'Point'],paint:{'circle-radius':6,'circle-color':'#FF3B30','circle-stroke-color':'#fff','circle-stroke-width':2}},
  {id:'slab',type:'symbol',source:'survey',layout:{'text-field':['get','name'],'text-font':['Open Sans Semibold'],'text-size':13,'text-offset':[0,1.2],'text-anchor':'top'},paint:{'text-color':'#fff','text-halo-color':'#000','text-halo-width':1.5}}
 ],
 terrain:{source:'dem',exaggeration:1.5},
 sky:{'sky-color':'#5ea7ff','horizon-color':'#cfe6ff','fog-color':'#ffffff','sky-horizon-blend':0.6,'horizon-fog-blend':0.6,'fog-ground-blend':0.4,'atmosphere-blend':['interpolate',['linear'],['zoom'],0,1,10,1,12,0]}
};
var m;
try{
 m=new maplibregl.Map({container:'m',style:style,center:[__LON__,__LAT__],zoom:__ZOOM__,pitch:__ZOOM__>8?60:0,bearing:0,maxPitch:85,attributionControl:{compact:true}});
 m.addControl(new maplibregl.NavigationControl({visualizePitch:true,showZoom:true}),'bottom-right');
 m.addControl(new maplibregl.ScaleControl({unit:'metric'}),'bottom-left');
 m.on('error',function(e){ if(e&&e.error&&String(e.error.message||'').indexOf('WebGL')>=0) say('This phone cannot show 3D (WebGL not available).'); });
}catch(err){say('3D view could not start: '+err.message);}
function base(b){['sat','osm','topo'].forEach(function(x){m.setLayoutProperty(x,'visibility',x==b?'visible':'none');});
 document.getElementById('bSat').className=b=='sat'?'on':'';document.getElementById('bOsm').className=b=='osm'?'on':'';document.getElementById('bTopo').className=b=='topo'?'on':'';}
function toggle3d(){on3d=!on3d; if(on3d){m.setTerrain({source:'dem',exaggeration:exa});m.easeTo({pitch:60});}else{m.setTerrain(null);m.easeTo({pitch:0});}
 document.getElementById('b3d').className=on3d?'on':'';}
function ex(){exa=exa>=3?1:exa+0.5;document.getElementById('ex').textContent=exa;if(on3d)m.setTerrain({source:'dem',exaggeration:exa});}
function globe(){isGlobe=!isGlobe;m.setProjection({type:isGlobe?'globe':'mercator'});document.getElementById('bGlobe').className=isGlobe?'on':'';}
</script></body></html>"""

/** Sends survey, places and tracks to the Google Earth app as a KML file (Google's own app, so this is allowed). */
fun MainActivity.openInGoogleEarth() {
    try {
        val dir = java.io.File(cacheDir, "share"); dir.mkdirs()
        val f = java.io.File(dir, "YogiMap.kml")
        f.writeText(Export.kml(Export.collect(true, true, true)))
        val uri = androidx.core.content.FileProvider.getUriForFile(this, "com.yogi.map.files", f)
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.google-earth.kml+xml")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { startActivity(Intent(i).setPackage("com.google.earth")) }
        catch (_: Exception) {
            try { startActivity(Intent.createChooser(i, "Open in")) } catch (_: Exception) { toast("Install the Google Earth app first") }
        }
    } catch (e: Exception) { toast("Could not open: ${e.message}") }
}
