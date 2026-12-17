package br.com.chamaja.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import br.com.chamaja.app.data.*
import br.com.chamaja.app.push.OpenChat
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private data class StatusStyle(val label: String, val color: Color, val background: Color)
private fun style(r: ServiceRequest, isPro: Boolean) = when (r.status) {
    "pending" -> StatusStyle(when { !r.acknowledged -> if (isPro) "Nova solicitação" else "Aguardando resposta"; isPro -> "Envie o orçamento"; else -> "Preparando orçamento" }, Amber, AmberSoft)
    "quoted" -> StatusStyle(if (isPro) "Orçamento enviado" else "Orçamento recebido", Purple, PurpleSoft)
    "accepted" -> StatusStyle("Aceito", Purple, PurpleSoft)
    "in_progress" -> StatusStyle("Em andamento", Color(0xFF1D4ED8), Color(0xFFE4ECFE))
    "completed" -> StatusStyle("Concluído", Green, GreenSoft)
    "declined" -> StatusStyle("Recusado", Danger, DangerSoft)
    else -> StatusStyle("Cancelado", Danger, DangerSoft)
}

// ---- Lista ----
@HiltViewModel
class RequestsVm @Inject constructor(private val repo: RequestRepository) : BaseVm() {
    val list = repo.requests.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    var refreshing by mutableStateOf(false); private set
    suspend fun sync() { try { repo.refresh(); error = null } catch (e: AppError) { error = e.message } }
    fun refresh() { viewModelScope.launch { refreshing = true; sync(); refreshing = false } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RequestsScreen(isPro: Boolean, vm: RequestsVm = hiltViewModel(), onOpen: (String) -> Unit) {
    val list by vm.list.collectAsStateWithLifecycle()
    val groups = listOf(
        "Todas" to null, (if (isPro) "Recebidas" else "Enviadas") to setOf("pending"), (if (isPro) "Orçamentos enviados" else "Orçamentos recebidos") to setOf("quoted"),
        "Aceitos" to setOf("accepted"), "Em andamento" to setOf("in_progress"), "Concluídos" to setOf("completed"), "Cancelados" to setOf("cancelled", "declined"))
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Poll(20_000) { vm.sync() }
    Screen(if (isPro) "Solicitações" else "Contratações") { p ->
        Column(Modifier.padding(p).fillMaxSize()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                groups.forEachIndexed { i, (name, set) ->
                    val n = if (set == null) 0 else list.orEmpty().count { it.status in set }
                    Pill(if (n > 0) "$name ($n)" else name, null, tab == i) { tab = i }
                }
            }
            val items = list?.filter { groups[tab].second?.contains(it.status) ?: true }
            PullToRefreshBox(vm.refreshing, vm::refresh, Modifier.fillMaxSize()) {
                when {
                    items == null && vm.error == null -> LoadingBox()
                    items == null -> LoadContent(Load.Err(vm.error!!), vm::refresh) {}
                    else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        vm.error?.let { item { Notice("$it Mostrando dados salvos.", Icons.Outlined.CloudOff, Amber, AmberSoft) } }
                        if (items.isEmpty()) item { EmptyState(Icons.Outlined.Assignment, "Nada por aqui ainda", if (isPro) "Quando um cliente pedir um orçamento, ele aparece aqui." else "Encontre um profissional e peça seu primeiro orçamento.") }
                        items(items, { it.id }) { RequestCard(it, isPro) { onOpen(it.id) } }
                    }
                }
            }
        }
    }
}

@Composable
fun RequestCard(r: ServiceRequest, isPro: Boolean, onClick: () -> Unit) = AppCard(onClick = onClick) {
    val s = style(r, isPro)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Avatar(r.otherAvatarUrl, r.otherName, 50.dp); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(r.otherName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(r.categoryName, moment(r.updatedAt)).joinToString(", "), color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (r.unreadMessages > 0) Badge(containerColor = Purple) { Text("${r.unreadMessages}", Modifier.padding(2.dp)) }
    }
    Text(r.description, Modifier.padding(vertical = 10.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Tag(s.label, s.color, s.background)
        r.quote?.takeIf { it.status != "rejected" }?.let { Text(money(it.amountCents), fontWeight = FontWeight.Bold) }
    }
}

// ---- Detalhes ----
@HiltViewModel
class RequestVm @Inject constructor(private val repo: RequestRepository, private val catalog: CatalogRepository, session: Session, saved: SavedStateHandle) : BaseVm() {
    private val id: String = saved["id"]!!
    val myId = session.user.value?.id
    var state by mutableStateOf<Load<ServiceRequest>>(Load.Loading); private set
    fun refresh() { viewModelScope.launch { sync() } }
    suspend fun sync() { val r = load { repo.get(id) }; if (!(busy || r is Load.Err && state is Load.Ok)) state = r }
    private suspend fun update(r: ServiceRequest) { state = Load.Ok(r); try { repo.refresh() } catch (_: AppError) { } }
    private suspend fun attempt(block: suspend () -> ServiceRequest) = try { update(block()) } catch (e: AppError) {
        // Se a outra pessoa mudou a solicitação nesse meio tempo, mostra a situação atual junto com o aviso.
        if (e.code == "invalid_state") state = load { repo.get(id) }
        throw e
    }
    fun act(action: String, quoteId: String? = null, reason: String = "") = run { attempt { repo.action(id, action, quoteId, reason) } }
    fun quote(amount: String, description: String, duration: String, done: () -> Unit) = run {
        val cents = parseMoney(amount)?.takeIf { it > 0 } ?: throw AppError("Informe o valor do orçamento, como 150,00.")
        if (description.trim().length < 3) throw AppError("Descreva o que está incluído.")
        attempt { repo.quote(id, QuoteBody(cents, description.trim(), duration.trim())) }; done()
    }
    fun report(userId: String, reason: String, details: String, done: (String) -> Unit) = run { done(catalog.report(userId, reason, details)) }
}

@Composable
fun RequestScreen(onBack: () -> Unit, onChat: () -> Unit, onReview: () -> Unit, onProfile: (String) -> Unit, vm: RequestVm = hiltViewModel()) {
    val context = LocalContext.current
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    Poll(15_000) { vm.sync() }
    val r = (vm.state as? Load.Ok)?.data
    val isPro = r != null && r.professionalId == vm.myId
    Screen("Solicitação", onBack, actions = { if (r != null && !r.otherDeleted) IconButton({ dialog = "report" }) { Icon(Icons.Outlined.Flag, "Denunciar") } },
        bottom = { if (r != null) RequestActions(r, isPro, vm, onReview) { dialog = it } }) { p ->
        LoadContent(vm.state, vm::refresh, Modifier.padding(p)) { d ->
            val s = style(d, isPro)
            Column(Modifier.padding(p).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.clip(ButtonShape).clickable(enabled = !isPro && !d.otherDeleted) { onProfile(d.professionalId) }, verticalAlignment = Alignment.CenterVertically) {
                    Avatar(d.otherAvatarUrl, d.otherName, 60.dp); Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) { Text(d.otherName, style = MaterialTheme.typography.titleLarge); Tag(s.label, s.color, s.background) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton(if (d.unreadMessages > 0) "Chat (${d.unreadMessages})" else "Chat", onChat, Modifier.weight(1f), Icons.AutoMirrored.Outlined.Chat)
                    if (d.otherPhone != null) SecondaryButton("WhatsApp", { openWhatsApp(context, d.otherPhone, "Olá, ${d.otherName}! Falo pelo ChamaJá sobre: ${d.description.take(80)}") }, Modifier.weight(1f), WhatsApp, color = Green)
                }
                if (d.status in listOf("cancelled", "declined") && !d.closeReason.isNullOrBlank()) Notice("Motivo: ${d.closeReason}", Icons.Outlined.Info, Danger, DangerSoft)
                d.quote?.let { QuoteCard(it) }
                AppCard {
                    SectionTitle("Serviço pedido"); Text(d.description, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                    if (d.photos.isNotEmpty()) { PhotoStrip(d.photos.map { it.url }); Spacer(Modifier.height(8.dp)) }
                    d.categoryName?.let { InfoLine(Icons.Outlined.HomeRepairService, it) }
                    InfoLine(Icons.Outlined.LocationOn, d.address)
                    InfoLine(Icons.Outlined.CalendarMonth, d.desiredDate?.let { "Data desejada: ${day(it)}" } ?: "Sem data definida")
                    InfoLine(Icons.Outlined.Schedule, "Pedido feito: ${moment(d.createdAt).replaceFirstChar { it.lowercase() }}")
                }
                Timeline(d)
                if (dialog == null) ErrorText(vm.error)
            }
        }
    }
    if (r == null) return
    val close = { dialog = null; vm.error = null }
    when (dialog) {
        "report" -> ReportDialog(vm.busy, vm.error, close) { a, b -> vm.report(r.otherId, a, b) { m -> close(); android.widget.Toast.makeText(context, m, android.widget.Toast.LENGTH_LONG).show() } }
        "quote" -> QuoteSheet(vm, close)
        "cancel" -> ReasonDialog("Cancelar serviço?", "A outra pessoa será avisada. Esta ação não pode ser desfeita.", "Cancelar serviço", close) { vm.act("cancel", reason = it) }
        "decline" -> ReasonDialog("Recusar solicitação?", "O cliente será avisado e poderá procurar outro profissional.", "Recusar", close) { vm.act("decline", reason = it) }
        "reject" -> Confirm("Recusar orçamento?", "O profissional poderá enviar outro valor.", "Recusar", close) { vm.act("reject_quote", r.quote?.id) }
        "accept" -> r.quote?.let { q -> Confirm("Aceitar ${money(q.amountCents)}?", "O profissional receberá seu telefone para combinar os detalhes. O pagamento é feito diretamente a ele.", "Aceitar orçamento", close) { vm.act("accept_quote", q.id) } }
        "complete" -> Confirm("Concluir serviço?", "Confirme somente se o serviço terminou.", "Concluir", close) { vm.act("complete") }
    }
}

@Composable
private fun RequestActions(r: ServiceRequest, isPro: Boolean, vm: RequestVm, onReview: () -> Unit, open: (String) -> Unit) {
    val busy = vm.busy
    val cancel = @Composable { TextButton({ open("cancel") }, Modifier.fillMaxWidth(), enabled = !busy) { Text("Cancelar", color = Danger) } }
    when {
        isPro && r.status in listOf("pending", "quoted") -> BottomBar {
            PrimaryButton(if (r.status == "quoted") "Enviar novo orçamento" else "Enviar orçamento", { open("quote") }, loading = busy)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!r.acknowledged) SecondaryButton("Aceitar", { vm.act("acknowledge") }, Modifier.weight(1f), enabled = !busy)
                SecondaryButton("Recusar", { open("decline") }, Modifier.weight(1f), enabled = !busy, color = Danger)
            }
        }
        isPro && r.status == "accepted" -> BottomBar { PrimaryButton("Iniciar serviço", { vm.act("start") }, loading = busy); cancel() }
        r.status == "in_progress" -> BottomBar { PrimaryButton("Concluir serviço", { open("complete") }, loading = busy); cancel() }
        !isPro && r.status == "quoted" -> BottomBar {
            PrimaryButton("Aceitar orçamento", { open("accept") }, loading = busy)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { SecondaryButton("Recusar", { open("reject") }, Modifier.weight(1f), enabled = !busy); SecondaryButton("Cancelar pedido", { open("cancel") }, Modifier.weight(1f), enabled = !busy, color = Danger) }
        }
        !isPro && r.status in listOf("pending", "accepted") -> BottomBar { SecondaryButton("Cancelar solicitação", { open("cancel") }, enabled = !busy, color = Danger) }
        !isPro && r.status == "completed" && !r.reviewed && !r.otherDeleted -> BottomBar { PrimaryButton("Avaliar serviço", onReview, icon = Icons.Outlined.StarOutline) }
    }
}

@Composable
private fun QuoteCard(q: Quote) = AppCard {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionTitle("Orçamento", Modifier.weight(1f))
        when (q.status) { "accepted" -> Tag("Aceito", Green, GreenSoft); "rejected" -> Tag("Recusado", Danger, DangerSoft) }
    }
    Text(money(q.amountCents), Modifier.padding(vertical = 6.dp), fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, color = if (q.status == "rejected") Muted else Purple)
    Text(q.description, style = MaterialTheme.typography.bodyMedium)
    if (q.duration.isNotBlank()) InfoLine(Icons.Outlined.Timer, "Prazo: ${q.duration}")
}

@Composable
private fun Timeline(r: ServiceRequest) {
    val steps = listOf("Solicitação enviada", "Orçamento recebido", "Orçamento aceito", "Serviço em andamento", "Serviço concluído")
    val reached = when (r.status) { "pending" -> 0; "quoted" -> 1; "accepted" -> 2; "in_progress" -> 3; "completed" -> 4; else -> return }
    AppCard {
        SectionTitle("Andamento"); Spacer(Modifier.height(8.dp))
        steps.forEachIndexed { i, s -> Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (i <= reached) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, if (i <= reached) "Feito" else "Pendente", Modifier.size(21.dp), tint = if (i <= reached) Purple else Color(0xFFB9B7C8))
            Spacer(Modifier.width(10.dp)); Text(s, color = if (i <= reached) Ink else Muted, fontWeight = if (i == reached) FontWeight.SemiBold else FontWeight.Normal, style = MaterialTheme.typography.bodyMedium)
        } }
    }
}

@Composable
private fun ReasonDialog(title: String, text: String, ok: String, onClose: () -> Unit, onOk: (String) -> Unit) {
    var reason by rememberSaveable { mutableStateOf("") }
    AlertDialog(onClose, { TextButton({ onClose(); onOk(reason.trim()) }) { Text(ok, color = Danger) } }, dismissButton = { TextButton(onClose) { Text("Voltar") } },
        title = { Text(title, style = MaterialTheme.typography.titleLarge) }, text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Text(text); Field(reason, { reason = it }, "Motivo (opcional)", minLines = 2, max = 500) } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuoteSheet(vm: RequestVm, onClose: () -> Unit) = ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(true), containerColor = Canvas) {
    var amount by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var duration by rememberSaveable { mutableStateOf("") }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("Seu orçamento")
        Field(amount, { amount = it }, "Valor total", type = KeyboardType.Decimal, prefix = "R$ ", max = 14)
        Field(description, { description = it }, "O que está incluído", minLines = 3, max = 2000)
        Field(duration, { duration = it }, "Prazo (opcional)", max = 100, hint = "Ex.: 2 horas ou 3 dias")
        ErrorText(vm.error)
        PrimaryButton("Enviar orçamento", { vm.quote(amount, description, duration, onClose) }, loading = vm.busy)
    }
}

// ---- Chat ----
@HiltViewModel
class ChatVm @Inject constructor(private val repo: RequestRepository, private val uploader: PhotoUploader, session: Session, saved: SavedStateHandle) : BaseVm() {
    val id: String = saved["id"]!!
    val myId = session.user.value?.id
    val messages = repo.messages(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    var request by mutableStateOf<ServiceRequest?>(null); private set
    var offline by mutableStateOf(false); private set
    var synced by mutableStateOf(false); private set
    suspend fun sync() = try {
        if (request == null) request = repo.get(id)
        repo.syncMessages(id); offline = false; synced = true
    } catch (e: AppError) { if (e.offline) offline = true else error = e.message }
    fun send(text: String, done: () -> Unit) = run { repo.send(id, text.trim(), null); done() }
    fun sendPhoto(uri: Uri) = run { repo.send(id, "", uploader.upload(uri, "message")) }
}

@Composable
fun ChatScreen(onBack: () -> Unit, vm: ChatVm = hiltViewModel()) {
    val messages by vm.messages.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(vm::sendPhoto) }
    Poll(4000) { vm.sync() }
    DisposableEffect(vm.id) { OpenChat.requestId = vm.id; onDispose { if (OpenChat.requestId == vm.id) OpenChat.requestId = null } }
    // A lista é invertida: o índice 0 é a mensagem mais recente.
    LaunchedEffect(messages?.size) { if (list.firstVisibleItemIndex < 4) list.animateScrollToItem(0) }
    val other = vm.request
    Screen(other?.otherName ?: "Conversa", onBack, actions = {
        other?.otherPhone?.let { IconButton({ openWhatsApp(context, it, "") }) { Icon(WhatsApp, "Abrir no WhatsApp", tint = Green) } }
    }) { p ->
        Column(Modifier.padding(p).consumeWindowInsets(p).imePadding().fillMaxSize()) {
            if (vm.offline) Notice("Sem conexão. As mensagens podem estar desatualizadas.", Icons.Outlined.CloudOff, Amber, AmberSoft, Modifier.padding(horizontal = 16.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val m = messages.orEmpty().asReversed()
                if (m.isEmpty()) { if (vm.synced || vm.offline) EmptyState(Icons.AutoMirrored.Outlined.Chat, "Comece a conversa", "Combine detalhes do serviço por aqui. As mensagens ficam salvas.", Modifier.align(Alignment.Center)) else LoadingBox() }
                LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(16.dp, 10.dp), reverseLayout = true, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(m.size, { m[it].id }) { i ->
                        val d = localDay(m[i].createdAt)
                        Column(Modifier.fillMaxWidth()) {
                            if (d != null && (i == m.lastIndex || localDay(m[i + 1].createdAt) != d)) Text(dayLabel(d), Modifier.fillMaxWidth().padding(vertical = 10.dp), color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
                            Bubble(m[i], m[i].senderId == vm.myId) { photo = it }
                        }
                    }
                }
            }
            vm.error?.let { Box(Modifier.padding(horizontal = 16.dp)) { ErrorText(it) } }
            if (other?.otherDeleted == true) Text("Esta pessoa encerrou a conta.", Modifier.padding(16.dp), color = Muted)
            else Row(Modifier.padding(8.dp), verticalAlignment = Alignment.Bottom) {
                IconButton({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.padding(bottom = 4.dp), enabled = !vm.busy) { Icon(Icons.Outlined.AddPhotoAlternate, "Enviar foto", tint = Purple) }
                OutlinedTextField(text, { text = it.take(4000) }, Modifier.weight(1f), placeholder = { Text("Mensagem") }, maxLines = 5, shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Color.White, focusedContainerColor = Color.White, unfocusedBorderColor = Line))
                Spacer(Modifier.width(8.dp))
                FilledIconButton({ vm.send(text) { text = "" } }, Modifier.padding(bottom = 4.dp).size(48.dp), enabled = text.isNotBlank() && !vm.busy) {
                    if (vm.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.AutoMirrored.Filled.Send, "Enviar")
                }
            }
        }
    }
    photo?.let { PhotoViewer(it) { photo = null } }
}

@Composable
private fun Bubble(m: MessageEntity, mine: Boolean, onPhoto: (String) -> Unit) = Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
    Column(Modifier.padding(start = if (mine) 48.dp else 0.dp, end = if (mine) 0.dp else 48.dp).clip(RoundedCornerShape(16.dp, 16.dp, if (mine) 4.dp else 16.dp, if (mine) 16.dp else 4.dp))
        .background(if (mine) Purple else Color.White).padding(horizontal = 12.dp, vertical = 8.dp), horizontalAlignment = Alignment.End) {
        m.imageUrl?.let { AsyncImage(it, "Foto enviada", Modifier.size(210.dp).clip(ButtonShape).background(PurpleSoft).clickable { onPhoto(it) }, contentScale = ContentScale.Crop) }
        if (m.body.isNotEmpty()) Text(m.body, Modifier.align(Alignment.Start), color = if (mine) Color.White else Ink, fontSize = 16.sp, lineHeight = 22.sp)
        Text(hour(m.createdAt), color = if (mine) Color(0xFFDDD5FA) else Muted, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

// ---- Avaliar ----
@HiltViewModel
class WriteReviewVm @Inject constructor(private val repo: RequestRepository, private val uploader: PhotoUploader, saved: SavedStateHandle) : BaseVm() {
    private val id: String = saved["id"]!!
    fun send(stars: Int, comment: String, photos: List<Uri>, done: () -> Unit) = run {
        if (stars == 0) throw AppError("Escolha de 1 a 5 estrelas.")
        repo.review(id, ReviewBody(stars, comment.trim(), uploader.uploadAll(photos, "review"))); done()
    }
}
@Composable
fun WriteReviewScreen(onBack: () -> Unit, vm: WriteReviewVm = hiltViewModel()) {
    var stars by rememberSaveable { mutableIntStateOf(0) }
    var comment by rememberSaveable { mutableStateOf("") }
    val photos = rememberUris()
    Screen("Avaliar serviço", onBack, bottom = { BottomBar { PrimaryButton("Publicar avaliação", { vm.send(stars, comment, photos.list, onBack) }, loading = vm.busy) } }) { p -> FormColumn(p) {
        SectionTitle("Como foi o serviço?", Modifier.align(Alignment.CenterHorizontally))
        Box(Modifier.align(Alignment.CenterHorizontally)) { Stars(stars, 42.dp) { stars = it } }
        Text(listOf("Toque para dar sua nota", "Muito ruim", "Ruim", "Regular", "Bom", "Excelente")[stars], Modifier.align(Alignment.CenterHorizontally), color = Muted)
        Field(comment, { comment = it }, "Comentário", minLines = 4, max = 1000)
        SectionTitle("Fotos (opcional)"); PhotoPicker(photos, "Adicionar fotos")
        Text("Seu primeiro nome e sua foto aparecem junto com a avaliação.", color = Muted, fontSize = 14.sp)
        ErrorText(vm.error)
    } }
}
