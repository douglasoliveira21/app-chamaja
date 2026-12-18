package br.com.chamaja.app.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import br.com.chamaja.app.BuildConfig
import br.com.chamaja.app.data.Place
import br.com.chamaja.app.data.Professional
import br.com.chamaja.app.data.distanceKm
import kotlinx.coroutines.delay
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

/** Região visível: centro e raio até o canto da tela. */
data class Region(val lat: Double, val lng: Double, val radiusKm: Double)

/** Centro usado antes de o cliente informar onde está (Praça da Sé, São Paulo). */
private val FALLBACK = LatLng(-23.5505, -46.6333)

/**
 * Mapa com a posição do cliente e os profissionais. [recenter] muda quando a câmera deve voltar para [me].
 * Ruas do OpenStreetMap, desenhadas pelo MapLibre, sem chave de API.
 */
@Composable
fun ProMap(me: Place?, pros: List<Professional>, selected: String?, recenter: Int, onSelect: (String?) -> Unit, onRegion: (Region) -> Unit, modifier: Modifier = Modifier) {
    // Criar o mapa custa caro: espera a transição de tela terminar para não travar a animação.
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(MAP_DELAY_MS); show = true }
    Box(modifier.clipToBounds().background(Color(0xFFE6E6EA))) {
        AnimatedVisibility(show, Modifier.fillMaxSize(), enter = fadeIn(tween(200)), exit = ExitTransition.None) {
            StreetMap(me, pros, selected, recenter, onSelect, onRegion, Modifier.fillMaxSize())
        }
    }
}

/** Um pouco mais longo que as transições de tela (300 ms). */
private const val MAP_DELAY_MS = 320L

@Composable
private fun StreetMap(me: Place?, pros: List<Professional>, selected: String?, recenter: Int, onSelect: (String?) -> Unit, onRegion: (Region) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val uri = LocalUriHandler.current
    val select by rememberUpdatedState(onSelect)
    val report by rememberUpdatedState(onRegion)
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var late by remember { mutableStateOf(false) }
    var moves by remember { mutableIntStateOf(0) }
    val view = remember {
        MapLibre.getInstance(context.applicationContext)
        val start = me?.let { LatLng(it.lat, it.lng) } ?: FALLBACK
        // textureMode evita que o mapa cubra os outros elementos nas transições de tela.
        MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true).logoEnabled(false).attributionEnabled(false).compassEnabled(false)
            .rotateGesturesEnabled(false).tiltGesturesEnabled(false).camera(CameraPosition.Builder().target(start).zoom(STREET_ZOOM).build())).apply {
            onCreate(null)
            getMapAsync { m ->
                map = m
                m.addOnCameraIdleListener { moves++ }
                m.addOnMapClickListener { at ->
                    val p = m.projection.toScreenLocation(at); val slop = 10 * density
                    val hit = m.queryRenderedFeatures(RectF(p.x - slop, p.y - slop, p.x + slop, p.y + slop), PINS).firstOrNull()
                    select(hit?.getStringProperty("id")); true
                }
                m.setStyle(Style.Builder().fromUri(BuildConfig.MAP_STYLE_URL)) { s -> prepare(s, density); style = s }
            }
        }
    }
    DisposableEffect(lifecycle) {
        var started = false; var resumed = false
        val observer = LifecycleEventObserver { _, e -> when (e) {
            Lifecycle.Event.ON_START -> { view.onStart(); started = true }
            Lifecycle.Event.ON_RESUME -> { view.onResume(); resumed = true }
            Lifecycle.Event.ON_PAUSE -> { view.onPause(); resumed = false }
            Lifecycle.Event.ON_STOP -> { view.onStop(); started = false }
            else -> Unit
        } }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); if (resumed) view.onPause(); if (started) view.onStop(); view.onDestroy() }
    }
    LaunchedEffect(Unit) { delay(5000); late = true }
    LaunchedEffect(me, recenter, style) {
        if (style != null && me != null) map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(me.lat, me.lng), STREET_ZOOM))
    }
    LaunchedEffect(moves, style) {
        val m = map ?: return@LaunchedEffect
        if (style == null) return@LaunchedEffect
        delay(400)
        val c = m.cameraPosition.target ?: return@LaunchedEffect
        val corner = m.projection.visibleRegion.latLngBounds.northEast
        report(Region(c.latitude, c.longitude, distanceKm(c.latitude, c.longitude, corner.latitude, corner.longitude).coerceIn(0.5, 500.0)))
    }
    LaunchedEffect(style, me) {
        val s = style ?: return@LaunchedEffect
        val none = FeatureCollection.fromFeatures(emptyList<Feature>())
        s.getSourceAs<GeoJsonSource>(ME)?.setGeoJson(me?.let { FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(it.lng, it.lat))) } ?: none)
        s.getSourceAs<GeoJsonSource>(AREA)?.setGeoJson(me?.let { FeatureCollection.fromFeature(Feature.fromGeometry(circle(it, 0.9))) } ?: none)
    }
    LaunchedEffect(style, pros, selected) {
        style?.getSourceAs<GeoJsonSource>(PINS)?.setGeoJson(FeatureCollection.fromFeatures(pros.map { p ->
            Feature.fromGeometry(Point.fromLngLat(p.lng, p.lat)).apply {
                addStringProperty("id", p.id); addStringProperty("icon", if (p.id == selected) "active" else "normal"); addNumberProperty("order", if (p.id == selected) 1 else 0)
            }
        }))
    }
    Box(modifier.clipToBounds().background(Color(0xFFE6E6EA))) {
        AndroidView({ view }, Modifier.fillMaxSize()) { it.contentDescription = "Mapa com profissionais. Arraste para mover e use dois dedos para aproximar." }
        Text("OpenFreeMap © OpenMapTiles © OpenStreetMap", Modifier.align(Alignment.BottomStart).clickable { uri.openUri("https://www.openstreetmap.org/copyright") }
            .background(Color(0xCCFFFFFF)).padding(horizontal = 6.dp, vertical = 2.dp), fontSize = 10.sp, lineHeight = 13.sp, color = Muted)
        // Provedor lento ou sem conexão: cobre o mapa vazio até as ruas chegarem.
        if (style == null && late) SimpleProMap(me, pros, selected, recenter, onSelect, onRegion, Modifier.fillMaxSize())
    }
}

private const val ME = "me"
private const val AREA = "me-area"
private const val PINS = "pros"
/** O MapLibre usa blocos de 512 px: um nível a menos que a escala usual. */
private const val STREET_ZOOM = 12.6

/** Cria as camadas do app sobre as ruas. */
private fun prepare(s: Style, density: Float) {
    // A densidade explícita mantém o pino no mesmo tamanho em qualquer tela.
    for ((name, width, color) in listOf(Triple("normal", 38f, Purple), Triple("active", 48f, Ink)))
        s.addImage(name, pin(density, width, color).apply { this.density = (density * 160).toInt() })
    for (id in listOf(AREA, ME, PINS)) s.addSource(GeoJsonSource(id))
    val blue = android.graphics.Color.rgb(47, 107, 255)
    s.addLayer(FillLayer(AREA, AREA).withProperties(fillColor(blue), fillOpacity(.2f)))
    s.addLayer(LineLayer("me-border", AREA).withProperties(lineColor(blue), lineOpacity(.5f), lineWidth(1f)))
    s.addLayer(CircleLayer(ME, ME).withProperties(circleColor(android.graphics.Color.rgb(23, 105, 255)), circleRadius(8f), circleStrokeColor(android.graphics.Color.WHITE), circleStrokeWidth(3f)))
    s.addLayer(SymbolLayer(PINS, PINS).withProperties(iconImage(Expression.get("icon")), iconAnchor(Property.ICON_ANCHOR_BOTTOM), iconAllowOverlap(true), iconIgnorePlacement(true), symbolSortKey(Expression.get("order"))))
}

/** Círculo geográfico com raio em quilômetros. */
private fun circle(at: Place, km: Double) = Polygon.fromLngLats(listOf((0..64).map {
    val a = 2 * Math.PI * it / 64
    Point.fromLngLat(at.lng + km / (111.32 * cos(Math.toRadians(at.lat))) * cos(a), at.lat + km / 110.57 * sin(a))
}))

/** Pino do mockup: gota roxa com o contorno de uma pessoa. */
private fun pin(density: Float, widthDp: Float, color: Color): Bitmap {
    val w = widthDp * density; val h = w * 1.25f
    val bitmap = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bitmap)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = android.graphics.Color.rgb((color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt()) }
    val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = android.graphics.Color.WHITE }
    val r = w * .47f
    c.drawPath(Path().apply { moveTo(w * .14f, w * .68f); lineTo(w / 2, h); lineTo(w * .86f, w * .68f); close() }, fill)
    c.drawCircle(w / 2, r, r, fill)
    c.drawCircle(w / 2, r * .72f, w * .14f, white)
    c.drawRoundRect(w * .26f, r * 1.1f, w * .74f, r * 1.52f, w * .2f, w * .2f, white)
    return bitmap
}

/**
 * Mapa usado quando o provedor das ruas não responde. As ruas são apenas ilustrativas,
 * mas posições, distâncias, arraste e zoom usam coordenadas reais.
 */
@Composable
private fun SimpleProMap(me: Place?, pros: List<Professional>, selected: String?, recenter: Int, onSelect: (String?) -> Unit, onRegion: (Region) -> Unit, modifier: Modifier) {
    val start = me?.let { LatLng(it.lat, it.lng) } ?: FALLBACK
    var center by remember(me, recenter) { mutableStateOf(start) }
    var kmAcross by remember(me, recenter) { mutableFloatStateOf(6f) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val pins = remember { listOf(Purple to 38f, Ink to 48f).map { (c, w) -> pin(density.density, w, c).asImageBitmap() } }
    val report by rememberUpdatedState(onRegion)
    val pxPerKm = if (size.width == 0) 1f else size.width / kmAcross
    fun offset(lat: Double, lng: Double) = Offset(
        (size.width / 2 + (lng - center.longitude) * 111.32 * cos(Math.toRadians(center.latitude)) * pxPerKm).toFloat(),
        (size.height / 2 - (lat - center.latitude) * 110.57 * pxPerKm).toFloat())
    LaunchedEffect(center, kmAcross, size) {
        if (size.width == 0) return@LaunchedEffect
        delay(400)
        val half = kmAcross / 2.0
        report(Region(center.latitude, center.longitude, Math.hypot(half, half * size.height / size.width)))
    }
    Box(modifier.clipToBounds().background(Color(0xFFE6E6EA)).onSizeChanged { size = it }.pointerInput(Unit) {
        detectTransformGestures { _, pan, zoom, _ ->
            kmAcross = (kmAcross / zoom).coerceIn(0.5f, 400f)
            val scale = this.size.width / kmAcross
            center = LatLng((center.latitude + pan.y / scale / 110.57).coerceIn(-85.0, 85.0), center.longitude - pan.x / scale / (111.32 * cos(Math.toRadians(center.latitude))))
        }
    }.clickable(null, null) { onSelect(null) }) {
        Canvas(Modifier.fillMaxSize()) {
            // Malha ancorada nas coordenadas: acompanha o arraste e se adapta ao zoom.
            val level = Math.floor(ln(kmAcross / 6.0) / ln(2.0)); val step = (0.45 * 2.0.pow(level) * pxPerKm).toFloat()
            val origin = offset(FALLBACK.latitude, FALLBACK.longitude)
            rotate(-24f) {
                val reach = maxOf(this.size.width, this.size.height) * 1.6f
                val sx = ((origin.x % (step * 6)) - reach); val sy = ((origin.y % (step * 6)) - reach)
                var i = 0
                while (sx + i * step < reach * 2) {
                    val major = i % 6 == 0
                    drawLine(Color.White, Offset(sx + i * step, -reach), Offset(sx + i * step, reach * 2), if (major) 13f else 5f)
                    drawLine(Color.White, Offset(-reach, sy + i * step), Offset(reach * 2, sy + i * step), if (major) 13f else 5f)
                    if (i % 6 == 2) for (j in 0..24 step 6) drawRect(Color(0xFFCBE8D2), Offset(sx + i * step + 4, sy + (j + (i * 5) % 6) * step + 4), Size(step * 1.6f, step - 8))
                    i++
                }
            }
            me?.let {
                val at = offset(it.lat, it.lng); val r = .9f * pxPerKm
                drawCircle(Color(0x332F6BFF), r, at); drawCircle(Color(0x882F6BFF), r, at, style = Stroke(2f))
                drawCircle(Color.White, 11.dp.toPx(), at); drawCircle(Color(0xFF1769FF), 8.dp.toPx(), at)
            }
        }
        pros.sortedBy { it.id == selected }.forEach { p ->
            val img = pins[if (p.id == selected) 1 else 0]; val at = offset(p.lat, p.lng)
            if (at.x in -100f..size.width + 100f && at.y in -50f..size.height + 150f) androidx.compose.foundation.Image(img, p.name,
                Modifier.offset { IntOffset((at.x - img.width / 2).toInt(), (at.y - img.height).toInt()) }.clickable(null, null) { onSelect(p.id) })
        }
        Text("Mapa ilustrativo", Modifier.align(Alignment.BottomStart).padding(8.dp).background(Color(0xCCFFFFFF)).padding(horizontal = 6.dp, vertical = 2.dp), fontSize = 11.sp, lineHeight = 14.sp, color = Muted)
    }
}
