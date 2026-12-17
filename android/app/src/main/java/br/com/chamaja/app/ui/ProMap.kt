package br.com.chamaja.app.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Path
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.chamaja.app.BuildConfig
import br.com.chamaja.app.data.Place
import br.com.chamaja.app.data.Professional
import br.com.chamaja.app.data.distanceKm
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.*
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow

/** Região visível: centro e raio até o canto da tela. */
data class Region(val lat: Double, val lng: Double, val radiusKm: Double)

/** Centro usado antes de o cliente informar onde está (Praça da Sé, São Paulo). */
private val FALLBACK = LatLng(-23.5505, -46.6333)
private const val ZOOM = 13.6f

/** Mapa com a posição do cliente e os profissionais. [recenter] muda quando a câmera deve voltar para [me]. */
@Composable
fun ProMap(me: Place?, pros: List<Professional>, selected: String?, recenter: Int, onSelect: (String?) -> Unit, onRegion: (Region) -> Unit, modifier: Modifier = Modifier) {
    if (BuildConfig.HAS_MAPS) GoogleProMap(me, pros, selected, recenter, onSelect, onRegion, modifier)
    else SimpleProMap(me, pros, selected, recenter, onSelect, onRegion, modifier)
}

@Composable
private fun GoogleProMap(me: Place?, pros: List<Professional>, selected: String?, recenter: Int, onSelect: (String?) -> Unit, onRegion: (Region) -> Unit, modifier: Modifier) {
    val camera = rememberCameraPositionState { position = CameraPosition.fromLatLngZoom(me?.let { LatLng(it.lat, it.lng) } ?: FALLBACK, ZOOM) }
    val density = LocalDensity.current.density
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(me, recenter, loaded) {
        if (loaded && me != null) camera.animate(CameraUpdateFactory.newLatLngZoom(LatLng(me.lat, me.lng), ZOOM))
    }
    LaunchedEffect(camera.isMoving, loaded) {
        if (camera.isMoving || !loaded) return@LaunchedEffect
        delay(400)
        val b = camera.projection?.visibleRegion?.latLngBounds ?: return@LaunchedEffect
        val c = camera.position.target
        onRegion(Region(c.latitude, c.longitude, distanceKm(c.latitude, c.longitude, b.northeast.latitude, b.northeast.longitude).coerceIn(0.5, 500.0)))
    }
    GoogleMap(modifier, cameraPositionState = camera, onMapLoaded = { loaded = true }, onMapClick = { onSelect(null) },
        uiSettings = MapUiSettings(zoomControlsEnabled = false, myLocationButtonEnabled = false, mapToolbarEnabled = false, compassEnabled = false)) {
        // Os ícones só podem ser criados depois que o SDK do mapa inicia.
        val normal = remember { BitmapDescriptorFactory.fromBitmap(pin(density, 38f, Purple)) }
        val active = remember { BitmapDescriptorFactory.fromBitmap(pin(density, 48f, Ink)) }
        me?.let {
            val at = LatLng(it.lat, it.lng)
            Circle(at, radius = 900.0, fillColor = Color(0x332F6BFF), strokeColor = Color(0x882F6BFF), strokeWidth = 2f)
            Circle(at, radius = 75.0, fillColor = Color(0xFF1769FF), strokeColor = Color.White, strokeWidth = 8f, zIndex = 1f)
        }
        pros.forEach { p -> key(p.id) {
            Marker(rememberUpdatedMarkerState(LatLng(p.lat, p.lng)), contentDescription = p.name, icon = if (p.id == selected) active else normal, zIndex = if (p.id == selected) 2f else 0f,
                onClick = { onSelect(p.id); true })
        } }
    }
}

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
 * Mapa usado quando não há chave do Google Maps. As ruas são apenas ilustrativas,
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
