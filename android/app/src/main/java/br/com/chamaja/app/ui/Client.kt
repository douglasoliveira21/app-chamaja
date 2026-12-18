package br.com.chamaja.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import br.com.chamaja.app.data.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import javax.inject.Inject

/** Repete [block] enquanto a tela está visível. */
@Composable
fun Poll(everyMs: Long, block: suspend () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val current by rememberUpdatedState(block)
    LaunchedEffect(owner) { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { current(); delay(everyMs) } } }
}

// ---- Início ----
@HiltViewModel
class HomeVm @Inject constructor(private val catalog: CatalogRepository, private val location: LocationRepository, private val notifications: NotificationRepository) : BaseVm() {
    val place = location.place
    val categories = catalog.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    var pros by mutableStateOf<List<Professional>?>(null); private set
    var offline by mutableStateOf<String?>(null); private set
    var unread by mutableIntStateOf(0); private set
    private var job: Job? = null
    private var region: Region? = null

    init {
        viewModelScope.launch { catalog.nearby.collect { if (pros == null && it != null) pros = it } }
        viewModelScope.launch { refreshCategories() }
        if (location.place.value == null && location.hasPermission()) locate()
    }
    private suspend fun refreshCategories() = try { catalog.refreshCategories() } catch (_: AppError) { }
    val needsPlace get() = place.value == null
    fun hasPermission() = location.hasPermission()
    fun locate(done: () -> Unit = {}) = run { location.set(location.current()); done() }
    fun find(text: String, done: () -> Unit) = run {
        if (text.trim().length < 3) throw AppError("Digite sua cidade ou endereço.")
        location.set(location.find(text.trim())); done()
    }
    fun show(r: Region) {
        region = r
        job?.cancel()
        job = viewModelScope.launch {
            try {
                // Ao afastar ou mover o mapa, a busca cobre a área visível (mínimo de 5 km para preencher a lista).
                val found = catalog.around(r.lat, r.lng, maxOf(r.radiusKm, 5.0))
                pros = found; offline = null; catalog.saveNearby(found)
            } catch (e: AppError) { offline = e.message }
        }
    }
    fun retry() { region?.let(::show); viewModelScope.launch { refreshCategories() } }
    suspend fun poll() { try { unread = notifications.unread() } catch (_: AppError) { } }
}

@Composable
fun HomeScreen(onPro: (String) -> Unit, onNotifications: () -> Unit, onSearch: () -> Unit, onCategory: (Int) -> Unit, vm: HomeVm = hiltViewModel()) {
    val place by vm.place.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var dismissed by rememberSaveable { mutableStateOf(false) }
    var recenter by rememberSaveable { mutableIntStateOf(0) }
    var placeSheet by rememberSaveable { mutableStateOf(false) }
    var allCategories by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (it.values.any { ok -> ok }) vm.locate() else if (it.isNotEmpty()) placeSheet = true }
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!asked && vm.needsPlace && !vm.hasPermission()) { asked = true; ask.launch(LOCATION_PERMISSIONS) } }
    Poll(30_000) { vm.poll() }
    val pros = vm.pros.orEmpty()
    // Como no mockup, o profissional mais próximo já aparece destacado.
    val active = pros.firstOrNull { it.id == selected } ?: if (dismissed) null else pros.firstOrNull()

    Column(Modifier.fillMaxSize().background(Canvas).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(ButtonShape).clickable(onClickLabel = "Mudar localização") { placeSheet = true }.padding(vertical = 6.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.LocationOn, null, tint = Purple); Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f, false)) {
                    Text("Minha localização", fontSize = 14.sp, lineHeight = 18.sp)
                    Text(place?.label ?: if (vm.busy) "Procurando..." else "Escolher localização", fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(10.dp)); Icon(Icons.Outlined.KeyboardArrowDown, null)
            }
            BellButton(vm.unread, onNotifications)
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().height(50.dp).clip(ButtonShape).background(Color(0xFFF3F3F9)).border(1.dp, Color(0xFFD5D3E2), ButtonShape).clickable(onClick = onSearch).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.Search, null, tint = Ink); Spacer(Modifier.width(12.dp)); Text("Buscar profissional ou serviço", color = Muted, maxLines = 1) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 10.dp)) {
            categories.take(4).forEach { c -> CategoryButton(c.name, categoryStyle(c.icon), Modifier.weight(1f)) { onCategory(c.id) } }
            if (categories.isNotEmpty()) CategoryButton("Mais", CategoryStyle(Icons.Outlined.GridView, Ink, Color(0xFFF1F0F8)), Modifier.weight(1f)) { allCategories = true }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            ProMap(place, pros, active?.id, recenter, { selected = it; dismissed = it == null }, vm::show, Modifier.fillMaxSize())
            active?.let { p -> MapCallout(p, Modifier.align(Alignment.TopCenter).padding(12.dp)) { onPro(p.id) } }
            SmallFloatingActionButton({ if (place == null) { if (vm.hasPermission()) vm.locate() else ask.launch(LOCATION_PERMISSIONS) } else recenter++ }, Modifier.align(Alignment.BottomEnd).padding(14.dp).size(48.dp),
                shape = CircleShape, containerColor = Color.White, contentColor = Ink) { Icon(Icons.Outlined.NearMe, "Centralizar na minha localização") }
        }
        Column(Modifier.padding(top = 12.dp, bottom = 10.dp)) {
            SectionTitle("Profissionais mais próximos", Modifier.padding(horizontal = 16.dp)); Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().heightIn(min = 112.dp), contentAlignment = Alignment.Center) { when {
                vm.offline != null && pros.isEmpty() -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(vm.offline!!, Modifier.padding(horizontal = 16.dp), color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium); TextButton(vm::retry) { Text("Tentar novamente") }
                }
                vm.pros == null -> CircularProgressIndicator()
                pros.isEmpty() -> Text("Nenhum profissional nesta área. Afaste ou mova o mapa.", Modifier.padding(horizontal = 24.dp), color = Muted, textAlign = TextAlign.Center)
                else -> LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(pros, { it.id }) { p -> ProfessionalCard(p, Modifier.fillParentMaxWidth(if (pros.size > 1) .93f else 1f)) { onPro(p.id) } }
                }
            } }
            if (vm.offline != null && pros.isNotEmpty()) Text("Sem conexão. Mostrando a última busca.", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = Amber, fontSize = 13.sp)
        }
    }
    if (placeSheet) PlaceSheet(vm) { placeSheet = false }
    if (allCategories) CategorySheet(categories, { allCategories = false }) { allCategories = false; onCategory(it) }
}

@Composable
fun BellButton(unread: Int, onClick: () -> Unit) = Box {
    IconButton(onClick, Modifier.size(48.dp)) { Icon(Icons.Outlined.Notifications, if (unread > 0) "Notificações, $unread não lidas" else "Notificações", Modifier.size(27.dp)) }
    if (unread > 0) Badge(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 3.dp), containerColor = Purple) { Text(if (unread > 99) "99+" else "$unread") }
}
@Composable
private fun CategoryButton(name: String, style: CategoryStyle, modifier: Modifier, onClick: () -> Unit) = Column(modifier.clip(ButtonShape).clickable(onClick = onClick).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(style.background), contentAlignment = Alignment.Center) { Icon(style.icon, null, Modifier.size(28.dp), tint = style.tint) }
    Spacer(Modifier.height(5.dp)); Text(name, fontSize = labelSize(13f), lineHeight = labelSize(16f), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
}
@Composable
private fun MapCallout(p: Professional, modifier: Modifier, onClick: () -> Unit) = Row(modifier.widthIn(max = 290.dp).shadow(5.dp, CardShape).clip(CardShape).background(Color.White).clickable(onClick = onClick).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
    Avatar(p.avatarUrl, p.name, 50.dp); Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f, false)) {
        Text(p.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(p.categories?.firstOrNull().orEmpty(), color = Muted, fontSize = 13.5.sp, lineHeight = 18.sp, maxLines = 1)
        DistanceLine(p.distanceKm)
    }
    Spacer(Modifier.width(14.dp)); Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Abrir perfil")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaceSheet(vm: HomeVm, onClose: () -> Unit) = ModalBottomSheet({ vm.error = null; onClose() }, sheetState = rememberModalBottomSheetState(true), containerColor = Canvas) {
    var text by rememberSaveable { mutableStateOf("") }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.locate(onClose) }
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionTitle("Onde você precisa do serviço?")
        SecondaryButton("Usar minha localização", { if (vm.hasPermission()) vm.locate(onClose) else ask.launch(LOCATION_PERMISSIONS) }, icon = Icons.Outlined.MyLocation, enabled = !vm.busy)
        Field(text, { text = it }, "Endereço, bairro ou cidade", action = ImeAction.Search, onDone = { vm.find(text, onClose) })
        ErrorText(vm.error)
        PrimaryButton("Buscar nesta região", { vm.find(text, onClose) }, loading = vm.busy)
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategorySheet(categories: List<Category>, onClose: () -> Unit, onPick: (Int) -> Unit) = ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(true), containerColor = Canvas) {
    SectionTitle("Todas as categorias", Modifier.padding(horizontal = 16.dp))
    LazyVerticalGrid(GridCells.Adaptive(96.dp), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(categories.size) { i -> CategoryButton(categories[i].name, categoryStyle(categories[i].icon), Modifier) { onPick(categories[i].id) } }
    }
}

// ---- Busca ----
@HiltViewModel
class SearchVm @Inject constructor(private val catalog: CatalogRepository, saved: SavedStateHandle) : BaseVm() {
    val categories = catalog.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    var filter by mutableStateOf(SearchFilter(categoryId = saved.get<Int>("category"))); private set
    var state by mutableStateOf<Load<List<Professional>>>(Load.Loading); private set
    var hasMore by mutableStateOf(false); private set
    private var loadingMore = false
    private var job: Job? = null

    init { update(filter, 0) }
    fun update(f: SearchFilter, wait: Long = if (f.query != filter.query) 350 else 0) {
        filter = f
        job?.cancel()
        job = viewModelScope.launch {
            delay(wait)
            state = Load.Loading
            state = load { catalog.search(f, 0).also { hasMore = it.hasMore }.items }
        }
    }
    fun more() {
        val now = (state as? Load.Ok)?.data ?: return
        if (!hasMore || loadingMore) return
        loadingMore = true
        val f = filter
        viewModelScope.launch {
            try { val r = catalog.search(f, now.size); if (f == filter) { hasMore = r.hasMore; state = Load.Ok((now + r.items).distinctBy { it.id }) } } catch (_: AppError) { } finally { loadingMore = false }
        }
    }
}

@Composable
fun SearchScreen(onBack: (() -> Unit)?, onPro: (String) -> Unit, vm: SearchVm = hiltViewModel()) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    var sheet by rememberSaveable { mutableStateOf(false) }
    val f = vm.filter
    val category = categories.firstOrNull { it.id == f.categoryId }
    Screen("Buscar profissional", onBack) { p ->
        Column(Modifier.padding(p).fillMaxSize()) {
            OutlinedTextField(f.query, { vm.update(f.copy(query = it.take(100))) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true, shape = ButtonShape,
                placeholder = { Text(category?.let { "Buscar em ${it.name}" } ?: "Nome, categoria ou serviço") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = if (f.query.isNotEmpty()) { { IconButton({ vm.update(f.copy(query = ""), 0) }) { Icon(Icons.Outlined.Close, "Limpar busca") } } } else null,
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Color(0xFFF3F3F9), focusedContainerColor = Color.White, unfocusedBorderColor = Color(0xFFD5D3E2)))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                category?.let { Pill(it.name, Icons.Outlined.Close, true) { vm.update(f.copy(categoryId = null)) } }
                Pill("Mais próximos", Icons.Outlined.LocationOn, f.sort == "distance") { vm.update(f.copy(sort = "distance")) }
                Pill("Melhor avaliados", Icons.Outlined.StarOutline, f.sort == "rating") { vm.update(f.copy(sort = "rating")) }
                Pill(if (f.extraCount > 0) "Mais filtros (${f.extraCount})" else "Mais filtros", Icons.Outlined.Tune, f.extraCount > 0 || f.sort in listOf("price", "reviews")) { sheet = true }
            }
            LoadContent(vm.state, { vm.update(f, 0) }) { list ->
                if (list.isEmpty()) EmptyState(Icons.Outlined.SearchOff, "Nenhum profissional encontrado", "Tente outro termo ou remova alguns filtros.", action = "Limpar filtros") { vm.update(SearchFilter(), 0) }
                else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(list, { it.id }) { pro -> ProfessionalCard(pro) { onPro(pro.id) } }
                    if (vm.hasMore) item { LaunchedEffect(list.size) { vm.more() }; Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                }
            }
        }
    }
    if (sheet) FilterSheet(f, categories, { sheet = false }) { sheet = false; vm.update(it, 0) }
}
@Composable
fun Pill(text: String, icon: ImageVector?, selected: Boolean, onClick: () -> Unit) = Row(
    Modifier.heightIn(min = 42.dp).clip(RoundedCornerShape(10.dp)).background(if (selected) PurpleSoft else Color.White).border(1.2.dp, if (selected) Purple else Line, RoundedCornerShape(10.dp))
        .selectableClick(selected, onClick).padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
    icon?.let { Icon(it, null, Modifier.size(19.dp), tint = if (selected) Purple else Ink) }
    Text(text, color = if (selected) Purple else Ink, fontSize = 14.5.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
}
private fun Modifier.selectableClick(selected: Boolean, onClick: () -> Unit) = this.clickable(onClick = onClick).semantics { this.selected = selected }
private var androidx.compose.ui.semantics.SemanticsPropertyReceiver.selected: Boolean
    get() = false
    set(v) { set(androidx.compose.ui.semantics.SemanticsProperties.Selected, v) }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(current: SearchFilter, categories: List<Category>, onClose: () -> Unit, onApply: (SearchFilter) -> Unit) = ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(true), containerColor = Canvas) {
    var f by remember { mutableStateOf(current) }
    var price by remember { mutableStateOf(current.maxPriceCents?.let { (it / 100).toString() }.orEmpty()) }
    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Ordenar por")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("distance" to "Mais próximos", "rating" to "Melhor avaliados", "reviews" to "Mais avaliações", "price" to "Menor preço").forEach { (k, t) -> Pill(t, null, f.sort == k) { f = f.copy(sort = k) } }
        }
        SectionTitle("Distância máxima")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(null to "Qualquer", 2.0 to "2 km", 5.0 to "5 km", 10.0 to "10 km", 30.0 to "30 km").forEach { (k, t) -> Pill(t, null, f.radiusKm == k) { f = f.copy(radiusKm = k) } }
        }
        SectionTitle("Avaliação mínima")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(null to "Qualquer", 3.0 to "3 ou mais", 4.0 to "4 ou mais", 4.5 to "4,5 ou mais").forEach { (k, t) -> Pill(t, null, f.minRating == k) { f = f.copy(minRating = k) } }
        }
        SectionTitle("Preço")
        Field(price, { price = it.filter(Char::isDigit) }, "Preço inicial máximo", type = KeyboardType.Number, prefix = "R$ ", max = 6, action = ImeAction.Done)
        Row(Modifier.fillMaxWidth().clip(ButtonShape).clickable { f = f.copy(availableOnly = !f.availableOnly) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Somente disponíveis agora", Modifier.weight(1f)); Switch(f.availableOnly, { f = f.copy(availableOnly = it) })
        }
        SectionTitle("Categoria")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Todas", null, f.categoryId == null) { f = f.copy(categoryId = null) }
            categories.forEach { c -> Pill(c.name, null, f.categoryId == c.id) { f = f.copy(categoryId = c.id) } }
        }
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).imePadding()) {
        PrimaryButton("Ver resultados", { onApply(f.copy(maxPriceCents = price.toIntOrNull()?.times(100))) })
        TextButton({ onApply(SearchFilter(query = f.query)) }, Modifier.align(Alignment.CenterHorizontally)) { Text("Limpar filtros") }
    }
}

// ---- Perfil do profissional ----
@HiltViewModel
class ProfessionalVm @Inject constructor(private val catalog: CatalogRepository, saved: SavedStateHandle) : BaseVm() {
    private val id: String = saved["id"]!!
    var state by mutableStateOf<Load<Professional>>(Load.Loading); private set
    var reviews by mutableStateOf<Load<List<Review>>>(Load.Loading); private set
    var moreReviews by mutableStateOf(false); private set
    fun refresh() { viewModelScope.launch { if (state !is Load.Ok) state = Load.Loading; state = load { catalog.professional(id) } } }
    fun loadReviews() { viewModelScope.launch { reviews = load { catalog.reviews(id, 0).also { moreReviews = it.hasMore }.items } } }
    fun nextReviews() = run { val now = (reviews as? Load.Ok)?.data ?: return@run; val r = catalog.reviews(id, now.size); moreReviews = r.hasMore; reviews = Load.Ok((now + r.items).distinctBy { it.id }) }
    fun report(reason: String, details: String, done: (String) -> Unit) = run { done(catalog.report(id, reason, details)) }
}

/** Link oficial do WhatsApp: abre o WhatsApp ou o WhatsApp Business e, sem nenhum dos dois, o navegador. */
fun whatsAppLink(phone: String, text: String): String {
    val digits = phone.filter(Char::isDigit).let { if (it.length in 10..11) "55$it" else it }
    val message = if (text.isBlank()) "" else "?text=" + java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")
    return "https://wa.me/$digits$message"
}

fun openWhatsApp(context: Context, phone: String, text: String) {
    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(whatsAppLink(phone, text)))) }
    catch (_: ActivityNotFoundException) { Toast.makeText(context, "Não foi possível abrir o WhatsApp neste aparelho.", Toast.LENGTH_LONG).show() }
}

@Composable
fun ProfessionalScreen(onBack: () -> Unit, onRequest: () -> Unit, onReviews: () -> Unit, vm: ProfessionalVm = hiltViewModel()) {
    val context = LocalContext.current
    var report by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.refresh() }
    val pro = (vm.state as? Load.Ok)?.data
    Screen("Perfil do Profissional", onBack, actions = { if (pro != null) IconButton({ report = true }) { Icon(Icons.Outlined.Flag, "Denunciar") } }, bottom = {
        if (pro != null) BottomBar {
            if (!pro.available) Text("Este profissional não está recebendo solicitações agora.", color = Amber, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton("Solicitar orçamento", onRequest, Modifier.weight(1f), Icons.Outlined.RequestQuote, enabled = pro.available)
                if (pro.phone != null) OutlinedButton({ openWhatsApp(context, pro.phone, "Olá, ${pro.name}! Encontrei seu perfil no ChamaJá.") }, Modifier.size(52.dp), shape = ButtonShape,
                    border = BorderStroke(1.2.dp, Green), contentPadding = PaddingValues(0.dp)) { Icon(WhatsApp, "Conversar no WhatsApp", Modifier.size(27.dp), tint = Green) }
            }
        }
    }) { p -> LoadContent(vm.state, vm::refresh, Modifier.padding(p)) { d -> ProfileContent(d, p, onReviews) } }
    if (report) ReportDialog(vm.busy, vm.error, { report = false; vm.error = null }) { r, t -> vm.report(r, t) { m -> report = false; Toast.makeText(context, m, Toast.LENGTH_LONG).show() } }
}

@Composable
private fun ProfileContent(d: Professional, padding: PaddingValues, onReviews: () -> Unit) = Column(
    Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(d.avatarUrl, d.name, 138.dp, CardShape); Spacer(Modifier.width(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(d.name, style = MaterialTheme.typography.titleLarge, fontSize = 21.sp)
            Tag(d.categories.orEmpty().joinToString(", "))
            Rating(d.ratingAvg, d.ratingCount, true)
            DistanceLine(d.distanceKm, " de você", "${d.city}, ${d.state}")
            if (d.verified) Tag("Profissional verificado", Green, GreenSoft, Icons.Filled.CheckCircle)
        }
    }
    Block("Sobre") { Text(d.description, style = MaterialTheme.typography.bodyMedium); if (d.experience.isNotBlank()) Text("Experiência: ${d.experience}", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = Muted) }
    if (d.services.isNotEmpty()) Block("Serviços") {
        d.services.forEach { s -> Column(Modifier.padding(vertical = 3.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = Green); Spacer(Modifier.width(9.dp))
                Text(s.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                s.priceCents?.let { Text("a partir de ${money(it)}", color = Muted, fontSize = 13.5.sp, modifier = Modifier.padding(start = 8.dp)) }
            }
            if (s.description.isNotBlank()) Text(s.description, Modifier.padding(start = 29.dp), color = Muted, fontSize = 14.sp, lineHeight = 19.sp)
            if (s.photos.isNotEmpty()) Box(Modifier.padding(start = 29.dp, top = 6.dp)) { PhotoStrip(s.photos.map { it.url }, 72.dp) }
        } }
    }
    if (d.portfolio.isNotEmpty()) Block("Trabalhos realizados") { PhotoStrip(d.portfolio.map { it.url }, 112.dp) }
    Block("Atendimento") {
        if (d.hours.isNotBlank()) InfoLine(Icons.Outlined.Schedule, d.hours)
        InfoLine(Icons.Outlined.Map, (if (d.regions.isNotBlank()) "${d.regions}. " else "") + "Até ${d.radiusKm} km de ${d.city}, ${d.state}")
    }
    HorizontalDivider(color = Line)
    Row(verticalAlignment = Alignment.CenterVertically) { SectionTitle("Avaliações", Modifier.weight(1f)); if (d.ratingCount > 0) TextButton(onReviews) { Text("Ver todas (${d.ratingCount})", fontSize = 15.sp) } }
    if (d.reviews.isEmpty()) Text("Este profissional ainda não recebeu avaliações.", color = Muted, style = MaterialTheme.typography.bodyMedium)
    d.reviews.forEach { ReviewCard(it) }
}
@Composable private fun Block(title: String, content: @Composable ColumnScope.() -> Unit) { HorizontalDivider(color = Line); Column { SectionTitle(title); Spacer(Modifier.height(6.dp)); content() } }
@Composable fun InfoLine(icon: ImageVector, text: String) = Row(Modifier.padding(vertical = 4.dp)) { Icon(icon, null, Modifier.size(20.dp), tint = Purple); Spacer(Modifier.width(10.dp)); Text(text, style = MaterialTheme.typography.bodyMedium) }
@Composable
fun ReviewCard(r: Review) = AppCard {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Avatar(r.authorAvatarUrl, r.authorName, 42.dp); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { Text(r.authorName, fontWeight = FontWeight.SemiBold, fontSize = 15.sp); Row(verticalAlignment = Alignment.CenterVertically) { Stars(r.rating); Spacer(Modifier.width(6.dp)); Text(rating(r.rating.toDouble()), fontSize = 14.sp) } }
        Text(localDay(r.createdAt)?.let(::dayLabel).orEmpty(), color = Muted, fontSize = 13.sp)
    }
    if (r.comment.isNotBlank()) Text(r.comment, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
    if (r.photos.isNotEmpty()) Box(Modifier.padding(top = 10.dp)) { PhotoStrip(r.photos.map { it.url }, 76.dp) }
}
@Composable
fun ReportDialog(busy: Boolean, error: String?, onClose: () -> Unit, onSend: (String, String) -> Unit) {
    val reasons = listOf("Perfil falso", "Comportamento inadequado", "Golpe ou cobrança indevida", "Não compareceu", "Outro motivo")
    var reason by rememberSaveable { mutableStateOf(reasons[0]) }
    var details by rememberSaveable { mutableStateOf("") }
    AlertDialog(onClose, { TextButton({ onSend(reason, details) }, enabled = !busy) { Text("Enviar denúncia", color = Danger) } }, dismissButton = { TextButton(onClose) { Text("Voltar") } },
        title = { Text("Denunciar", style = MaterialTheme.typography.titleLarge) }, text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            reasons.forEach { r -> Row(Modifier.fillMaxWidth().clip(ButtonShape).clickable { reason = r }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { RadioButton(r == reason, null); Spacer(Modifier.width(10.dp)); Text(r) } }
            Field(details, { details = it }, "Conte o que aconteceu", minLines = 2, max = 2000); ErrorText(error)
        } })
}

@Composable
fun ReviewsScreen(onBack: () -> Unit, vm: ProfessionalVm = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.loadReviews() }
    Screen("Avaliações", onBack) { p -> LoadContent(vm.reviews, vm::loadReviews, Modifier.padding(p)) { l ->
        LazyColumn(Modifier.padding(p).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(l, { it.id }) { ReviewCard(it) }
            if (vm.moreReviews) item { SecondaryButton("Carregar mais", vm::nextReviews, enabled = !vm.busy) }
        }
    } }
}

// ---- Pedido de orçamento ----
@HiltViewModel
class NewRequestVm @Inject constructor(private val catalog: CatalogRepository, private val requests: RequestRepository, private val uploader: PhotoUploader, private val location: LocationRepository, saved: SavedStateHandle) : BaseVm() {
    private val id: String = saved["id"]!!
    var pro by mutableStateOf<Load<Professional>>(Load.Loading); private set
    val categories = catalog.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    init { refresh() }
    fun refresh() { viewModelScope.launch { pro = Load.Loading; pro = load { catalog.professional(id) } } }
    fun hasPermission() = location.hasPermission()
    fun currentAddress(done: (String) -> Unit) = run {
        val p = location.current()
        done(location.reverse(p.lat, p.lng)?.getAddressLine(0) ?: throw AppError("Não encontramos o endereço deste local. Digite-o no campo."))
    }
    fun send(categoryId: Int?, description: String, address: String, date: String?, photos: List<Uri>, done: (String) -> Unit) = run {
        if (description.trim().length < 10) throw AppError("Descreva o serviço com pelo menos 10 caracteres.")
        if (address.trim().length < 5) throw AppError("Informe o endereço do serviço.")
        val r = requests.create(NewRequestBody(id, categoryId, description.trim(), address.trim(), date, uploader.uploadAll(photos, "request")))
        done(r.id)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NewRequestScreen(onBack: () -> Unit, vm: NewRequestVm = hiltViewModel(), onSent: (String) -> Unit) {
    val all by vm.categories.collectAsStateWithLifecycle()
    var category by rememberSaveable { mutableStateOf<Int?>(null) }
    var description by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf<String?>(null) }
    var picker by rememberSaveable { mutableStateOf(false) }
    val photos = rememberUris()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.currentAddress { a -> address = a } }
    Screen("Solicitar orçamento", onBack, bottom = { if (vm.pro is Load.Ok) BottomBar { PrimaryButton("Enviar solicitação", { vm.send(category, description, address, date, photos.list, onSent) }, loading = vm.busy) } }) { p ->
        LoadContent(vm.pro, vm::refresh, Modifier.padding(p)) { pro ->
            val options = all.filter { it.name in pro.categories.orEmpty() }
            LaunchedEffect(options.size) { if (options.size == 1) category = options[0].id }
            FormColumn(p) {
                Row(verticalAlignment = Alignment.CenterVertically) { Avatar(pro.avatarUrl, pro.name, 52.dp); Spacer(Modifier.width(12.dp)); Column { Text(pro.name, style = MaterialTheme.typography.titleMedium); Text(pro.categories.orEmpty().joinToString(", "), color = Muted, style = MaterialTheme.typography.bodyMedium) } }
                if (options.size > 1) { SectionTitle("Tipo de serviço"); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { options.forEach { c -> Pill(c.name, null, category == c.id) { category = c.id } } } }
                Field(description, { description = it }, "O que você precisa?", minLines = 4, max = 3000, hint = "Quanto mais detalhes, mais preciso o orçamento")
                SectionTitle("Fotos (opcional)"); PhotoPicker(photos, "Adicionar fotos")
                Field(address, { address = it }, "Endereço do serviço", max = 300)
                TextButton({ if (vm.hasPermission()) vm.currentAddress { a -> address = a } else ask.launch(LOCATION_PERMISSIONS) }, enabled = !vm.busy) { Icon(Icons.Outlined.MyLocation, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Usar meu endereço atual", fontSize = 15.sp) }
                SecondaryButton(date?.let { "Data desejada: ${day(it)}" } ?: "Escolher data desejada", { picker = true }, icon = Icons.Outlined.CalendarMonth)
                if (date != null) TextButton({ date = null }) { Text("Remover data", fontSize = 15.sp) }
                ErrorText(vm.error)
            }
        }
    }
    if (picker) {
        val today = LocalDate.now().atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        val state = rememberDatePickerState(selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= today
            override fun isSelectableYear(year: Int) = year >= LocalDate.now().year
        })
        DatePickerDialog({ picker = false }, { TextButton({ state.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString() }; picker = false }) { Text("Escolher") } },
            dismissButton = { TextButton({ picker = false }) { Text("Voltar") } }) { DatePicker(state) }
    }
}
