package com.pt2vhf.sattool.ui.screens

import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pt2vhf.sattool.core.Geometry
import com.pt2vhf.sattool.core.Tracker
import com.pt2vhf.sattool.ui.MainViewModel
import com.pt2vhf.sattool.ui.components.Fmt
import com.pt2vhf.sattool.ui.theme.Amber
import com.pt2vhf.sattool.ui.theme.Mono
import com.pt2vhf.sattool.ui.theme.Panel
import com.pt2vhf.sattool.ui.theme.Signal
import com.pt2vhf.sattool.ui.theme.Sky
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline

@Composable
fun MapScreen(vm: MainViewModel, onOpen: (Int) -> Unit) {
    val context = LocalContext.current
    val tles by vm.repository.tles.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val obs by vm.observer.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val favTles = remember(tles, settings.favorites) { tles.filter { it.catalogNumber in settings.favorites } }
    val trackers = remember(favTles) { favTles.map { Tracker(it) } }
    var selected by rememberSaveable { mutableIntStateOf(25544) }
    if (trackers.isNotEmpty() && trackers.none { it.catalogNumber == selected }) selected = trackers.first().catalogNumber

    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            minZoomLevel = 2.0
            controller.setZoom(2.5)
            isHorizontalMapRepetitionEnabled = true
            isVerticalMapRepetitionEnabled = false
            setScrollableAreaLimitLatitude(85.0, -85.0, 0)
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obsv = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> {}
            }
        }
        lifecycle.addObserver(obsv)
        onDispose { lifecycle.removeObserver(obsv); mapView.onDetach() }
    }
    var centered by remember { mutableIntStateOf(0) }

    // Positions refresh every 2 s; ground track every minute.
    val tick = now / 2000
    val positions = remember(tick, trackers, obs) {
        trackers.mapNotNull { t -> runCatching { t to t.position(obs.observer, System.currentTimeMillis()) }.getOrNull() }
    }
    val selTracker = trackers.firstOrNull { it.catalogNumber == selected }
    val groundTrack = remember(selTracker, now / 60_000) {
        selTracker?.let { t ->
            val start = System.currentTimeMillis()
            runCatching { t.groundTrack(start - 10 * 60_000L, start + (t.periodMinutes * 60_000 * 1.5).toLong(), 30_000L) }.getOrDefault(emptyList())
        }.orEmpty()
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize()) { map ->
            map.overlays.clear()
            // ground track, split at the antimeridian
            var seg = ArrayList<GeoPoint>()
            var prevLon: Double? = null
            fun flush() {
                if (seg.size > 1) map.overlays.add(Polyline(map).apply {
                    setPoints(seg)
                    outlinePaint.color = Sky.toArgb()
                    outlinePaint.strokeWidth = 5f
                })
                seg = ArrayList()
            }
            for ((lat, lon) in groundTrack) {
                if (prevLon != null && kotlin.math.abs(lon - prevLon!!) > 180) flush()
                seg.add(GeoPoint(lat, lon))
                prevLon = lon
            }
            flush()
            // footprints + markers
            for ((t, p) in positions) {
                val isSel = t.catalogNumber == selected
                if (isSel) {
                    val radiusM = Geometry.footprintRadiusKm(p.altKm) * 1000
                    map.overlays.add(Polygon(map).apply {
                        setPoints(Polygon.pointsAsCircle(GeoPoint(p.latDeg, p.lonDeg), radiusM))
                        fillPaint.color = Amber.copy(alpha = 0.12f).toArgb()
                        outlinePaint.color = Amber.toArgb()
                        outlinePaint.strokeWidth = 3f
                    })
                }
                map.overlays.add(Marker(map).apply {
                    position = GeoPoint(p.latDeg, p.lonDeg)
                    title = t.name
                    snippet = "Az ${Fmt.deg(p.azimuthDeg)} El ${Fmt.deg(p.elevationDeg)} · ${Fmt.km(p.altKm)}"
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = dotDrawable(context, if (p.elevationDeg > 0) Signal.toArgb() else if (isSel) Amber.toArgb() else Sky.toArgb(), if (isSel) 28 else 20)
                    setOnMarkerClickListener { _, _ ->
                        if (selected == t.catalogNumber) onOpen(t.catalogNumber) else selected = t.catalogNumber
                        true
                    }
                })
            }
            map.overlays.add(Marker(map).apply {
                position = GeoPoint(obs.observer.latDeg, obs.observer.lonDeg)
                title = "QTH"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = dotDrawable(context, android.graphics.Color.WHITE, 16)
            })
            if (centered == 0) {
                map.controller.setCenter(GeoPoint(obs.observer.latDeg, obs.observer.lonDeg))
                centered = 1
            }
            map.invalidate()
        }
        // selector chips
        Row(
            Modifier.align(Alignment.TopStart).horizontalScroll(rememberScrollState()).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            trackers.forEach { t ->
                FilterChip(
                    selected = t.catalogNumber == selected,
                    onClick = { selected = t.catalogNumber },
                    label = { Text(t.name, maxLines = 1) },
                )
            }
        }
        positions.firstOrNull { it.first.catalogNumber == selected }?.let { (t, p) ->
            Column(
                Modifier.align(Alignment.BottomStart).padding(8.dp)
                    .background(Panel.copy(alpha = 0.92f), RoundedCornerShape(12.dp))
                    .clickable { onOpen(t.catalogNumber) }
                    .padding(12.dp),
            ) {
                Text(t.name, style = MaterialTheme.typography.titleMedium)
                Text("Az ${Fmt.deg(p.azimuthDeg)}  El ${Fmt.deg(p.elevationDeg)}", fontFamily = Mono, color = if (p.elevationDeg > 0) Signal else Amber)
                Text("${Fmt.latLon(p.latDeg, p.lonDeg)} · ${Fmt.km(p.altKm)}", fontFamily = Mono, fontSize = 12.sp)
            }
        }
    }
}

private fun dotDrawable(context: android.content.Context, color: Int, sizeDp: Int): android.graphics.drawable.Drawable {
    val px = (sizeDp * context.resources.displayMetrics.density).toInt()
    val bmp = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = android.graphics.Color.BLACK
    c.drawCircle(px / 2f, px / 2f, px / 2f, p)
    p.color = color
    c.drawCircle(px / 2f, px / 2f, px / 2f - px * 0.12f, p)
    return android.graphics.drawable.BitmapDrawable(context.resources, bmp)
}
