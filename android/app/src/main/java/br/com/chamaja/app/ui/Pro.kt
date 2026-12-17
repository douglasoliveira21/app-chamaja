package br.com.chamaja.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import br.com.chamaja.app.data.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

// ---- Início do profissional ----
@HiltViewModel
class DashboardVm @Inject constructor(private val pro: ProRepository, private val requests: RequestRepository, private val auth: AuthRepository, private val notifications: NotificationRepository) : BaseVm() {
    val user = auth.user
    val list = requests.requests.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    var data by mutableStateOf<Dashboard?>(null); private set
    var unread by mutableIntStateOf(0); private set
    var offline by mutableStateOf<String?>(null); private set
    var refreshing by mutableStateOf(false); private set
    suspend fun sync() = try {
        data = pro.dashboard(); requests.refresh(); auth.refreshMe(); unread = notifications.unread(); offline = null
    } catch (e: AppError) { offline = e.message }
    fun refresh() { viewModelScope.launch { refreshing = true; sync(); refreshing = false } }
    fun setAvailable(v: Boolean) = run { pro.setAvailable(v) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(onNotifications: () -> Unit, onRequest: (String) -> Unit, onEdit: () -> Unit, onPortfolio: () -> Unit, vm: DashboardVm = hiltViewModel()) {
    val user by vm.user.collectAsStateWithLifecycle()
    val list by vm.list.collectAsStateWithLifecycle()
    Poll(20_000) { vm.sync() }
    val p = user?.professional ?: return
    val d = vm.data ?: Dashboard(ratingAvg = p.ratingAvg, ratingCount = p.ratingCount)
    // Sem resposta do servidor não há número a mostrar; zero seria uma informação errada.
    val n = { v: Int -> if (vm.data == null) "–" else "$v" }
    val open = list.orEmpty().filter { it.status in listOf("pending", "quoted", "accepted", "in_progress") }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(user!!.avatarUrl, user!!.name, 48.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text("Olá, ${user!!.name.substringBefore(' ')}", style = MaterialTheme.typography.titleLarge); if (p.verified) Text("Profissional verificado", color = Green, fontSize = 14.sp) }
            BellButton(vm.unread, onNotifications)
        }
        PullToRefreshBox(vm.refreshing, vm::refresh, Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                (vm.error ?: vm.offline)?.let { item { ErrorText(it) } }
                when (p.approval) {
                    "pending" -> item { Notice("Seu cadastro está em análise. Quando for aprovado, seu perfil aparecerá para os clientes.", Icons.Outlined.HourglassTop, Amber, AmberSoft) }
                    "rejected" -> item { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Notice("Seu cadastro não foi aprovado. ${p.rejectionReason.orEmpty()}", Icons.Outlined.ErrorOutline, Danger, DangerSoft); SecondaryButton("Corrigir cadastro", onEdit) } }
                }
                item { AppCard { Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(if (p.available) "Recebendo solicitações" else "Solicitações pausadas", fontWeight = FontWeight.SemiBold); Text(if (p.available) "Clientes podem pedir orçamentos a você." else "Seu perfil aparece como indisponível.", color = Muted, fontSize = 14.sp, lineHeight = 19.sp) }
                    Switch(p.available, vm::setAvailable, enabled = !vm.busy)
                } } }
                item { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(
                        Metric("Solicitações recebidas", n(d.received), Icons.Outlined.Inbox) to Metric("Aguardando seu orçamento", n(d.awaitingQuote), Icons.Outlined.RequestQuote),
                        Metric("Orçamentos pendentes", n(d.pendingQuotes), Icons.Outlined.HourglassEmpty) to Metric("Serviços contratados", n(d.hired), Icons.Outlined.Handshake),
                        Metric("Serviços concluídos", n(d.completed), Icons.Outlined.TaskAlt) to Metric("Visualizações do perfil", n(d.profileViews), Icons.Outlined.Visibility),
                    ).forEach { (a, b) -> Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) { MetricCard(a, Modifier.weight(1f)); MetricCard(b, Modifier.weight(1f)) } }
                    AppCard { Row(verticalAlignment = Alignment.CenterVertically) { Text("Avaliação média", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Rating(d.ratingAvg, d.ratingCount, true) } }
                } }
                if (p.portfolio.isEmpty()) item { Notice("Perfis com fotos de trabalhos passam mais confiança. Toque para adicionar.", Icons.Outlined.AddAPhoto, modifier = Modifier.clip(ButtonShape).clickable(onClick = onPortfolio)) }
                item { SectionTitle("Em aberto") }
                if (open.isEmpty()) item { Text("Nenhuma solicitação em aberto.", color = Muted) }
                items(open, { it.id }) { r -> RequestCard(r, true) { onRequest(r.id) } }
            }
        }
    }
}
private data class Metric(val label: String, val value: String, val icon: ImageVector)
@Composable
private fun MetricCard(m: Metric, modifier: Modifier) = AppCard(modifier.fillMaxHeight()) {
    Icon(m.icon, null, tint = Purple); Text(m.value, fontSize = 26.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold); Text(m.label, color = Muted, fontSize = 14.sp, lineHeight = 18.sp)
}

// ---- Serviços ----
@HiltViewModel
class ServicesVm @Inject constructor(private val pro: ProRepository) : BaseVm() {
    val list = pro.services.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    fun refresh() = run { pro.refreshServices() }
}
@Composable
fun ServicesScreen(vm: ServicesVm = hiltViewModel(), onEdit: (String?) -> Unit) {
    val list by vm.list.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refresh() }
    Screen("Meus serviços", bottom = { Box(Modifier.padding(16.dp)) { PrimaryButton("Novo serviço", { onEdit(null) }, icon = Icons.Outlined.Add) } }) { p ->
        val l = list
        when {
            l == null && vm.error != null -> LoadContent(Load.Err(vm.error!!), vm::refresh, Modifier.padding(p)) {}
            l == null -> LoadingBox(Modifier.padding(p))
            else -> LazyColumn(Modifier.padding(p).fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                vm.error?.let { item { ErrorText(it) } }
                if (l.isEmpty()) item { EmptyState(Icons.Outlined.HomeRepairService, "Cadastre seus serviços", "Informe o que você faz e, se quiser, o preço inicial.") }
                items(l, { it.id }) { s -> AppCard(onClick = { onEdit(s.id) }) { Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(s.name, style = MaterialTheme.typography.titleMedium)
                        Text(s.priceCents?.let { "A partir de ${money(it)}" } ?: "Preço sob consulta", color = Muted, style = MaterialTheme.typography.bodyMedium)
                        if (!s.active) Tag("Pausado", Amber, AmberSoft)
                    }
                    Icon(Icons.Outlined.Edit, "Editar", tint = Purple)
                } } }
            }
        }
    }
}

@HiltViewModel
class EditServiceVm @Inject constructor(private val pro: ProRepository, private val uploader: PhotoUploader, saved: SavedStateHandle) : BaseVm() {
    val id = saved.get<String>("id").orEmpty().ifEmpty { null }
    var name by mutableStateOf(""); var description by mutableStateOf(""); var price by mutableStateOf(""); var active by mutableStateOf(true)
    var photos by mutableStateOf<List<Photo>>(emptyList())
    init {
        if (id != null) viewModelScope.launch { pro.services.first()?.firstOrNull { it.id == id }?.let { s -> name = s.name; description = s.description; price = moneyInput(s.priceCents); active = s.active; photos = s.photos } }
    }
    fun save(new: SnapshotUris, done: () -> Unit) = run {
        if (name.trim().length < 2) throw AppError("Informe o nome do serviço.")
        val cents = parseMoney(price)
        if (price.isNotBlank() && cents == null) throw AppError("Preço inválido. Use um valor como 150,00.")
        pro.saveService(id, ServiceBody(name.trim(), description.trim(), cents, active, photos.map { it.id } + uploader.uploadAll(new.list, "service"))); done()
    }
    fun delete(done: () -> Unit) = run { pro.deleteService(id!!); done() }
}
@Composable
fun EditServiceScreen(onBack: () -> Unit, vm: EditServiceVm = hiltViewModel()) {
    val new = rememberUris()
    var confirm by rememberSaveable { mutableStateOf(false) }
    Screen(if (vm.id == null) "Novo serviço" else "Editar serviço", onBack, actions = { if (vm.id != null) IconButton({ confirm = true }, enabled = !vm.busy) { Icon(Icons.Outlined.Delete, "Excluir serviço", tint = Danger) } },
        bottom = { BottomBar { PrimaryButton("Salvar", { vm.save(new, onBack) }, loading = vm.busy) } }) { p -> FormColumn(p) {
        Field(vm.name, { vm.name = it }, "Nome do serviço", max = 100)
        Field(vm.description, { vm.description = it }, "Descrição (opcional)", minLines = 3, max = 1000)
        Field(vm.price, { vm.price = it }, "Preço a partir de (opcional)", type = KeyboardType.Decimal, prefix = "R$ ", max = 14, action = ImeAction.Done)
        Row(verticalAlignment = Alignment.CenterVertically) { Text("Mostrar no meu perfil", Modifier.weight(1f)); Switch(vm.active, { vm.active = it }) }
        SectionTitle("Fotos")
        if (vm.photos.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(vm.photos, { it.id }) { f -> RemovablePhoto(f.url) { vm.photos = vm.photos - f } } }
        PhotoPicker(new, "Adicionar fotos", (8 - vm.photos.size).coerceAtLeast(0))
        ErrorText(vm.error)
    } }
    if (confirm) Confirm("Excluir serviço?", "Ele sai do seu perfil e as fotos são apagadas. Solicitações já feitas não mudam.", "Excluir", { confirm = false }, true) { vm.delete(onBack) }
}

// ---- Perfil profissional e galeria ----
@HiltViewModel
class EditProVm @Inject constructor(private val pro: ProRepository, private val catalog: CatalogRepository, private val location: LocationRepository, session: Session) : BaseVm() {
    val categories = catalog.categories
    val fields = ProFields(session.user.value?.professional)
    init { refresh() }
    fun refresh() = run { catalog.refreshCategories() }
    fun hasPermission() = location.hasPermission()
    fun locate() = run { fields.useCurrent(location) }
    fun save(done: () -> Unit) = run { pro.update(fields.form(location)); done() }
}
@Composable
fun EditProScreen(onBack: () -> Unit, vm: EditProVm = hiltViewModel()) {
    val categories by vm.categories.collectAsStateWithLifecycle(emptyList())
    Screen("Perfil profissional", onBack, bottom = { BottomBar { ErrorText(vm.error); PrimaryButton("Salvar", { vm.save(onBack) }, loading = vm.busy) } }) { p -> FormColumn(p) {
        WorkFields(vm.fields, categories, vm::refresh)
        SectionTitle("Endereço"); AddressFields(vm.fields, vm.busy, vm::hasPermission, vm::locate)
    } }
}

@HiltViewModel
class PortfolioVm @Inject constructor(private val pro: ProRepository, private val uploader: PhotoUploader, session: Session) : BaseVm() {
    val user = session.user
    fun add(uris: List<Uri>) = run { if (uris.isNotEmpty()) pro.addPortfolio(uploader.uploadAll(uris, "portfolio")) }
    fun remove(id: String) = run { pro.removePortfolio(id) }
}
@Composable
fun PortfolioScreen(onBack: () -> Unit, vm: PortfolioVm = hiltViewModel()) {
    val user by vm.user.collectAsStateWithLifecycle()
    val photos = user?.professional?.portfolio.orEmpty()
    var remove by rememberSaveable { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10), vm::add)
    Screen("Galeria de trabalhos", onBack, bottom = { BottomBar { ErrorText(vm.error); PrimaryButton("Adicionar fotos", { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, icon = Icons.Outlined.AddAPhoto, loading = vm.busy) } }) { p ->
        LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.padding(p).fillMaxSize(), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (photos.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyState(Icons.Outlined.PhotoLibrary, "Mostre seu trabalho", "Adicione até 30 fotos de serviços que você já fez.") }
            items(photos, { it.id }) { f -> RemovablePhoto(f.url) { remove = f.id } }
        }
    }
    remove?.let { id -> Confirm("Remover foto?", "Ela será apagada da sua galeria.", "Remover", { remove = null }, true) { vm.remove(id) } }
}
