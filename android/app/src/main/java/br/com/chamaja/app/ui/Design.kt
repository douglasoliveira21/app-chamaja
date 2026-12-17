package br.com.chamaja.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import br.com.chamaja.app.data.Professional
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---- Cores e tipografia do mockup ----
val Purple = Color(0xFF6040C8)
val PurpleSoft = Color(0xFFEFEBFD)
val Ink = Color(0xFF14112B)
val Muted = Color(0xFF5B586E)
val Line = Color(0xFFE5E4EF)
val Canvas = Color(0xFFF9F9FE)
val Star = Color(0xFFFFB400)
val Green = Color(0xFF15803D)
val GreenSoft = Color(0xFFDFF5E6)
val Danger = Color(0xFFB3261E)
val DangerSoft = Color(0xFFFCE8E6)
val Amber = Color(0xFF7A5200)
val AmberSoft = Color(0xFFFFF1D0)
val CardShape = RoundedCornerShape(14.dp)
val ButtonShape = RoundedCornerShape(12.dp)
val ptBR: Locale = Locale("pt", "BR")

@Composable
fun ChamaJaTheme(content: @Composable () -> Unit) {
    val t = Typography()
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Purple, onPrimary = Color.White, primaryContainer = PurpleSoft, onPrimaryContainer = Purple,
            secondary = Purple, secondaryContainer = PurpleSoft, onSecondaryContainer = Purple,
            background = Canvas, onBackground = Ink, surface = Canvas, onSurface = Ink, onSurfaceVariant = Muted,
            surfaceContainer = Color.White, surfaceContainerLow = Color.White, surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFF1F0F8),
            outline = Color(0xFFC9C7D8), outlineVariant = Line, error = Danger,
        ),
        typography = t.copy(
            headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 37.sp),
            titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 25.sp),
            titleMedium = t.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = 0.sp),
            bodyLarge = t.bodyLarge.copy(letterSpacing = 0.sp), bodyMedium = t.bodyMedium.copy(letterSpacing = 0.sp, fontSize = 15.sp, lineHeight = 21.sp),
            labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, letterSpacing = 0.sp),
        ),
        shapes = Shapes(extraLarge = RoundedCornerShape(20.dp)),
    ) { CompositionLocalProvider(LocalContentColor provides Ink, content = content) }
}

/** Limita o aumento de fonte em rótulos presos a colunas estreitas, para não quebrar palavras no meio. */
@Composable fun labelSize(size: Float) = (size * minOf(1f, 1.05f / androidx.compose.ui.platform.LocalDensity.current.fontScale)).sp

// ---- Formatação ----
fun money(cents: Int): String = NumberFormat.getCurrencyInstance(ptBR).format(cents / 100.0)
fun distance(km: Double?): String? = when {
    km == null -> null
    km < 1 -> "A ${maxOf(50, (km * 20).toInt() * 50)} m"
    km < 100 -> "A ${String.format(ptBR, "%.1f", km)} km"
    else -> "A ${km.toInt()} km"
}
fun rating(v: Double): String = String.format(ptBR, "%.1f", v)
fun reviewsCount(n: Int) = if (n == 1) "1 avaliação" else "$n avaliações"
private val dayFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy", ptBR)
private val shortFormat = DateTimeFormatter.ofPattern("dd/MM 'às' HH:mm", ptBR)
private val hourFormat = DateTimeFormatter.ofPattern("HH:mm", ptBR)
fun day(iso: String): String = runCatching { LocalDate.parse(iso.take(10)).format(dayFormat) }.getOrDefault(iso)
fun moment(iso: String): String = runCatching {
    val z = Instant.parse(iso).atZone(ZoneId.systemDefault())
    if (z.toLocalDate() == LocalDate.now()) "Hoje às ${z.format(hourFormat)}" else z.format(shortFormat)
}.getOrDefault("")
fun localDay(iso: String): LocalDate? = runCatching { Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
fun hour(iso: String): String = runCatching { Instant.parse(iso).atZone(ZoneId.systemDefault()).format(hourFormat) }.getOrDefault("")
fun dayLabel(d: LocalDate) = when (d) { LocalDate.now() -> "Hoje"; LocalDate.now().minusDays(1) -> "Ontem"; else -> d.format(dayFormat) }
/** "1.234,56" ou "1234.5" em centavos; nulo se vazio ou inválido. */
fun parseMoney(text: String): Int? {
    val t = text.replace("R$", "").trim()
    val normal = if (',' in t) t.replace(".", "").replace(',', '.') else if (Regex("""\d{1,3}(\.\d{3})+""").matches(t)) t.replace(".", "") else t
    return normal.toBigDecimalOrNull()?.movePointRight(2)?.setScale(0, java.math.RoundingMode.HALF_UP)?.takeIf { it.signum() >= 0 && it < 1_000_000_000.toBigDecimal() }?.toInt()
}
fun moneyInput(cents: Int?): String = cents?.let { String.format(ptBR, "%.2f", it / 100.0) }.orEmpty()

// ---- Categorias ----
private val Bricks: ImageVector by lazy {
    ImageVector.Builder("Bricks", 24.dp, 24.dp, 24f, 24f).apply {
        for ((x, y, w) in listOf(Triple(2f, 4f, 9f), Triple(12f, 4f, 10f), Triple(2f, 9.5f, 5f), Triple(8f, 9.5f, 8f), Triple(17f, 9.5f, 5f), Triple(2f, 15f, 9f), Triple(12f, 15f, 10f)))
            path(fill = SolidColor(Color.Black)) { moveTo(x, y); horizontalLineToRelative(w); verticalLineToRelative(4.5f); horizontalLineToRelative(-w); close() }
    }.build()
}
private val Faucet: ImageVector by lazy {
    ImageVector.Builder("Faucet", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(8f, 4f); horizontalLineTo(16f); verticalLineTo(6f); horizontalLineTo(13f); verticalLineTo(8.5f)
            horizontalLineTo(15f); curveTo(19f, 8.5f, 21.5f, 11f, 21.5f, 15f); verticalLineTo(16f); horizontalLineTo(16.5f); verticalLineTo(15f)
            curveTo(16.5f, 14f, 16f, 13.5f, 15f, 13.5f); horizontalLineTo(6f); verticalLineTo(15f); horizontalLineTo(2.5f); verticalLineTo(7f); horizontalLineTo(6f); verticalLineTo(8.5f)
            horizontalLineTo(11f); verticalLineTo(6f); horizontalLineTo(8f); close()
            moveTo(19f, 17.3f); curveTo(19f, 17.3f, 20.6f, 19.2f, 20.6f, 20.3f); curveTo(20.6f, 21.2f, 19.9f, 21.9f, 19f, 21.9f)
            curveTo(18.1f, 21.9f, 17.4f, 21.2f, 17.4f, 20.3f); curveTo(17.4f, 19.2f, 19f, 17.3f, 19f, 17.3f); close()
        }
    }.build()
}
val WhatsApp: ImageVector by lazy {
    ImageVector.Builder("WhatsApp", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round) {
            moveTo(3f, 21f); lineTo(4.4f, 16.3f); arcTo(9f, 9f, 0f, true, true, 7.9f, 19.7f); close()
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(9f, 7.4f); curveTo(8.2f, 7.4f, 7.4f, 8.4f, 7.4f, 9.6f); curveTo(7.4f, 12.8f, 11.2f, 16.7f, 14.4f, 16.7f)
            curveTo(15.8f, 16.7f, 16.8f, 15.8f, 16.8f, 14.8f); lineTo(14.3f, 13.5f); lineTo(13.3f, 14.6f); curveTo(11.8f, 14f, 10.2f, 12.4f, 9.6f, 10.9f); lineTo(10.5f, 9.8f); close()
        }
    }.build()
}
data class CategoryStyle(val icon: ImageVector, val tint: Color, val background: Color)
fun categoryStyle(icon: String): CategoryStyle = when (icon) {
    "plumber" -> CategoryStyle(Faucet, Purple, PurpleSoft)
    "electrician" -> CategoryStyle(Icons.Filled.Bolt, Color(0xFFFFAE00), Color(0xFFFFF5DC))
    "painter" -> CategoryStyle(Icons.Filled.ImagesearchRoller, Purple, PurpleSoft)
    "mason" -> CategoryStyle(Bricks, Color(0xFFF4622A), Color(0xFFFFEAE2))
    "cleaner" -> CategoryStyle(Icons.Filled.CleaningServices, Color(0xFF0E8A9E), Color(0xFFE0F4F7))
    "gardener" -> CategoryStyle(Icons.Filled.Yard, Green, GreenSoft)
    "carpenter" -> CategoryStyle(Icons.Filled.Carpenter, Color(0xFF9A5B13), Color(0xFFFAEEDD))
    "mechanic" -> CategoryStyle(Icons.Filled.CarRepair, Purple, PurpleSoft)
    "computer" -> CategoryStyle(Icons.Filled.Computer, Color(0xFF2563EB), Color(0xFFE4ECFE))
    "ac" -> CategoryStyle(Icons.Filled.AcUnit, Color(0xFF0E8A9E), Color(0xFFE0F4F7))
    "furniture" -> CategoryStyle(Icons.Filled.Chair, Color(0xFF9A5B13), Color(0xFFFAEEDD))
    else -> CategoryStyle(Icons.Filled.Handyman, Purple, PurpleSoft)
}

// ---- Botões, campos e cartões ----
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, loading: Boolean = false, enabled: Boolean = true) {
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled && !loading, shape = ButtonShape,
        colors = ButtonDefaults.buttonColors(disabledContainerColor = Purple.copy(alpha = .45f), disabledContentColor = Color.White)) {
        if (loading) CircularProgressIndicator(Modifier.size(22.dp).semantics { contentDescription = "Carregando" }, color = Color.White, strokeWidth = 2.5.dp)
        else { icon?.let { Icon(it, null, Modifier.size(24.dp)); Spacer(Modifier.width(12.dp)) }; Text(text, textAlign = TextAlign.Center) }
    }
}
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, color: Color = Purple) {
    OutlinedButton(onClick, modifier.fillMaxWidth().heightIn(min = 50.dp), enabled = enabled, shape = ButtonShape, border = BorderStroke(1.2.dp, color),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = color)) {
        icon?.let { Icon(it, null, Modifier.size(20.dp)); Spacer(Modifier.width(10.dp)) }; Text(text, textAlign = TextAlign.Center)
    }
}

@Composable
fun Field(
    value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, type: KeyboardType = KeyboardType.Text, minLines: Int = 1,
    password: Boolean = false, max: Int = 200, action: ImeAction = if (minLines > 1) ImeAction.Default else ImeAction.Next, hint: String? = null,
    prefix: String? = null, error: String? = null, onDone: (() -> Unit)? = null,
) {
    var visible by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value, { if (it.length <= max) onChange(it) }, modifier.fillMaxWidth(), label = { Text(label) }, shape = ButtonShape, singleLine = minLines == 1, minLines = minLines,
        maxLines = if (minLines == 1) 1 else 8, prefix = prefix?.let { { Text(it) } }, isError = error != null,
        supportingText = (error ?: hint)?.let { { Text(it) } },
        visualTransformation = if (password && !visible) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (password) { { IconButton({ visible = !visible }) { Icon(if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (visible) "Ocultar senha" else "Mostrar senha") } } } else null,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else type, imeAction = action,
            capitalization = if (type == KeyboardType.Text && !password) KeyboardCapitalization.Sentences else KeyboardCapitalization.None),
        keyboardActions = if (onDone != null) KeyboardActions(onAny = { onDone() }) else KeyboardActions.Default,
        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Color.White, focusedContainerColor = Color.White, errorContainerColor = Color.White, unfocusedBorderColor = Color(0xFFD5D3E2)),
    )
}

@Composable
fun AppCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, padding: Dp = 14.dp, content: @Composable ColumnScope.() -> Unit) {
    val m = modifier.fillMaxWidth().shadow(1.5.dp, CardShape, ambientColor = Color(0x22202050), spotColor = Color(0x22202050)).clip(CardShape).background(Color.White).border(1.dp, Line, CardShape)
    Column((if (onClick != null) m.clickable(onClick = onClick) else m).padding(padding), content = content)
}

@Composable
fun Screen(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}, bottom: @Composable () -> Unit = {}, snackbar: SnackbarHostState? = null, content: @Composable (PaddingValues) -> Unit) {
    Scaffold(
        topBar = { Header(title, onBack, actions) }, bottomBar = bottom, containerColor = Canvas, snackbarHost = { snackbar?.let { SnackbarHost(it) } },
        contentWindowInsets = WindowInsets.safeDrawing, content = content,
    )
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Header(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}) = CenterAlignedTopAppBar(
    title = { Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() }) },
    navigationIcon = { onBack?.let { IconButton(it) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Voltar") } } }, actions = actions,
    colors = TopAppBarDefaults.topAppBarColors(containerColor = Canvas, scrolledContainerColor = Canvas),
)
/** Barra fixa no rodapé, acima do teclado e da navegação do sistema. */
@Composable
fun BottomBar(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().background(Canvas).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp), content = content)

/** Conteúdo rolável de formulários. */
@Composable
fun FormColumn(padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp), content = content)

@Composable fun SectionTitle(text: String, modifier: Modifier = Modifier) = Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
@Composable fun ErrorText(text: String?) { if (text != null) Notice(text, Icons.Outlined.ErrorOutline, Danger, DangerSoft) }
@Composable
fun Notice(text: String, icon: ImageVector = Icons.Outlined.Info, color: Color = Purple, background: Color = PurpleSoft, modifier: Modifier = Modifier) =
    Row(modifier.fillMaxWidth().clip(ButtonShape).background(background).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = color); Text(text, color = color, style = MaterialTheme.typography.bodyMedium)
    }
@Composable
fun Tag(text: String, color: Color = Purple, background: Color = PurpleSoft, icon: ImageVector? = null) =
    Row(Modifier.clip(RoundedCornerShape(8.dp)).background(background).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        icon?.let { Icon(it, null, Modifier.size(16.dp), tint = color) }; Text(text, color = color, fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    }

@Composable
fun Avatar(url: String?, name: String, size: Dp, shape: androidx.compose.ui.graphics.Shape = CircleShape) {
    val initials = name.split(" ").filter { it.isNotBlank() }.let { p -> listOfNotNull(p.firstOrNull(), p.drop(1).lastOrNull()).joinToString("") { it.take(1) } }.uppercase()
    Box(Modifier.size(size).clip(shape).background(PurpleSoft), contentAlignment = Alignment.Center) {
        Text(initials, color = Purple, fontWeight = FontWeight.Bold, fontSize = (size.value * .34f).sp)
        if (url != null) AsyncImage(url, "Foto de $name", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}
@Composable
fun Rating(avg: Double, count: Int, big: Boolean = false) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Filled.Star, null, Modifier.size(if (big) 21.dp else 19.dp), tint = Star); Spacer(Modifier.width(4.dp))
    if (count == 0) Text("Novo na plataforma", style = MaterialTheme.typography.bodyMedium, color = Muted)
    else { Text(rating(avg), fontWeight = FontWeight.Bold, fontSize = if (big) 17.sp else 15.sp); Text(" (${reviewsCount(count)})", style = MaterialTheme.typography.bodyMedium, color = Muted) }
}
@Composable
fun Stars(value: Int, size: Dp = 18.dp, onPick: ((Int) -> Unit)? = null) = Row(Modifier.semantics { if (onPick == null) contentDescription = "Nota $value de 5" }) {
    for (i in 1..5) {
        val icon = if (i <= value) Icons.Filled.Star else Icons.Outlined.StarOutline
        val tint = if (i <= value) Star else Color(0xFFB9B7C8)
        if (onPick == null) Icon(icon, null, Modifier.size(size), tint = tint)
        else IconButton({ onPick(i) }, Modifier.size(size + 12.dp)) { Icon(icon, if (i == 1) "1 estrela" else "$i estrelas", Modifier.size(size), tint = tint) }
    }
}
@Composable
fun DistanceLine(km: Double?, suffix: String = "", fallback: String = "") {
    val text = distance(km)?.plus(suffix) ?: fallback.ifBlank { return }
    Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.LocationOn, null, Modifier.size(17.dp), tint = Muted); Spacer(Modifier.width(4.dp)); Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}
/** Cartão de profissional das listas do mockup. */
@Composable
fun ProfessionalCard(p: Professional, modifier: Modifier = Modifier, onClick: () -> Unit) = AppCard(modifier, onClick, 12.dp) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Avatar(p.avatarUrl, p.name, 72.dp); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, Modifier.weight(1f, false), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (p.verified) { Spacer(Modifier.width(5.dp)); Icon(Icons.Filled.CheckCircle, "Profissional verificado", Modifier.size(16.dp), tint = Green) }
            }
            Text(p.categories.orEmpty().joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Rating(p.ratingAvg, p.ratingCount)
            DistanceLine(p.distanceKm, fallback = "${p.city}, ${p.state}")
            if (!p.available) Text("Indisponível no momento", color = Amber, fontSize = 13.sp)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
    }
}

// ---- Estados de tela ----
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val data: T) : Load<T>
    data class Err(val message: String) : Load<Nothing>
}
@Composable fun LoadingBox(modifier: Modifier = Modifier) = Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.semantics { contentDescription = "Carregando" }) }
@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) = Column(
    modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Box(Modifier.size(72.dp).clip(CircleShape).background(PurpleSoft), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(34.dp), tint = Purple) }
    Spacer(Modifier.height(4.dp)); Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    Text(text, color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    if (action != null) { Spacer(Modifier.height(8.dp)); SecondaryButton(action, onAction) }
}
@Composable
fun <T> LoadContent(state: Load<T>, onRetry: () -> Unit, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) = when (state) {
    Load.Loading -> LoadingBox(modifier)
    is Load.Err -> EmptyState(Icons.Outlined.CloudOff, "Não foi possível carregar", state.message, modifier, "Tentar novamente", onRetry)
    is Load.Ok -> content(state.data)
}
@Composable
fun Confirm(title: String, text: String, ok: String, onDismiss: () -> Unit, danger: Boolean = false, onOk: () -> Unit) = AlertDialog(
    onDismiss, { TextButton({ onDismiss(); onOk() }) { Text(ok, color = if (danger) Danger else Purple) } }, dismissButton = { TextButton(onDismiss) { Text("Voltar") } },
    title = { Text(title, style = MaterialTheme.typography.titleLarge) }, text = { Text(text) })

// ---- Fotos ----
@Composable
fun PhotoStrip(urls: List<String>, size: Dp = 96.dp) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(urls) { AsyncImage(it, "Abrir foto", Modifier.size(size).clip(ButtonShape).background(PurpleSoft).clickable { open = it }, contentScale = ContentScale.Crop) }
    }
    open?.let { PhotoViewer(it) { open = null } }
}
@Composable
fun PhotoViewer(url: String, onClose: () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        SubcomposeAsyncImage(url, "Foto ampliada", Modifier.fillMaxSize(), contentScale = ContentScale.Fit, loading = { LoadingBox() },
            error = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Não foi possível abrir a foto.", color = Color.White) } })
        IconButton(onClose, Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(8.dp).background(Color(0x88000000), CircleShape)) { Icon(Icons.Outlined.Close, "Fechar", tint = Color.White) }
    }
}
@Composable
fun rememberUris(): SnapshotUris = rememberSaveable(saver = listSaver(save = { it.list.map(Uri::toString) }, restore = { SnapshotUris(it.map(Uri::parse)) })) { SnapshotUris(emptyList()) }
class SnapshotUris(initial: List<Uri>) { var list by mutableStateOf(initial) }

/** Seleção de várias fotos pelo seletor do sistema, que não exige permissão de galeria. */
@Composable
fun PhotoPicker(photos: SnapshotUris, label: String, max: Int = 8) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(maxOf(2, max))) { photos.list = (photos.list + it).distinct().take(max) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (photos.list.size < max) item { AddPhotoTile(label) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
            items(photos.list) { u -> RemovablePhoto(u) { photos.list = photos.list - u } }
        }
    }
}
@Composable
fun AddPhotoTile(label: String, onClick: () -> Unit) = Column(Modifier.size(104.dp).clip(ButtonShape).background(Color.White).border(1.2.dp, Purple.copy(alpha = .5f), ButtonShape).clickable(onClick = onClick).padding(8.dp),
    Arrangement.Center, Alignment.CenterHorizontally) { Icon(Icons.Outlined.AddAPhoto, null, tint = Purple); Spacer(Modifier.height(6.dp)); Text(label, color = Purple, fontSize = 13.sp, lineHeight = 16.sp, textAlign = TextAlign.Center) }
@Composable
fun RemovablePhoto(model: Any, onRemove: () -> Unit) = Box(Modifier.size(104.dp)) {
    AsyncImage(model, "Foto selecionada", Modifier.fillMaxSize().clip(ButtonShape).background(PurpleSoft), contentScale = ContentScale.Crop)
    Box(Modifier.align(Alignment.TopEnd).size(48.dp).clickable(onClick = onRemove), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Close, "Remover foto", Modifier.size(28.dp).background(Color(0xAA000000), CircleShape).padding(5.dp), tint = Color.White)
    }
}
