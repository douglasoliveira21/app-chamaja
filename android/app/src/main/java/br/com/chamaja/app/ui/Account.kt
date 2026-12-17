package br.com.chamaja.app.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import br.com.chamaja.app.BuildConfig
import br.com.chamaja.app.data.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject

@HiltViewModel
class AccountVm @Inject constructor(private val auth: AuthRepository, private val uploader: PhotoUploader, private val session: Session, private val catalog: CatalogRepository) : BaseVm() {
    val user = session.user
    val server get() = session.server
    var reviews by mutableStateOf<Load<List<Review>>>(Load.Loading); private set

    fun refresh() { viewModelScope.launch { try { auth.refreshMe() } catch (_: AppError) { } } }
    fun setAvatar(uri: Uri) = run { auth.setAvatar(uploader.upload(uri, "avatar")) }
    fun save(name: String, phone: String, done: () -> Unit) = run { auth.updateAccount(name.trim(), phone); done() }
    fun password(current: String, new: String, confirm: String, done: () -> Unit) = run { checkPassword(new, confirm); auth.changePassword(current, new); done() }
    // Sair e excluir continuam até o fim mesmo que a tela feche no meio.
    fun logout() = run { withContext(NonCancellable) { auth.logout() } }
    fun delete(password: String) = run { withContext(NonCancellable) { auth.delete(password) } }
    fun export(context: Context, target: Uri, done: () -> Unit) = run {
        val text = auth.export()
        withContext(Dispatchers.IO) {
            try { context.contentResolver.openOutputStream(target, "wt")!!.use { it.write(text.toByteArray()) } } catch (_: IOException) { throw AppError("Não foi possível salvar o arquivo.") }
        }
        done()
    }
    fun loadReviews() { viewModelScope.launch { reviews = load { catalog.myReviews() } } }
}

@Composable
fun ProfileScreen(isPro: Boolean, vm: AccountVm = hiltViewModel(), go: (String) -> Unit) {
    val user by vm.user.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var leaving by rememberSaveable { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(vm::setAvatar) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { vm.export(context.applicationContext, it) { Toast.makeText(context, "Cópia dos seus dados salva.", Toast.LENGTH_LONG).show() } }
    }
    LaunchedEffect(Unit) { vm.refresh() }
    val u = user ?: return
    Screen("Perfil") { p -> Column(Modifier.padding(p).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(84.dp).clip(CircleShape).clickable(enabled = !vm.busy, onClickLabel = "Trocar foto") { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Avatar(u.avatarUrl, u.name, 84.dp)
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x99000000)).padding(3.dp), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.PhotoCamera, "Trocar foto", Modifier.size(16.dp), tint = Color.White) }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) { Text(u.name, style = MaterialTheme.typography.titleLarge); Text(u.email, color = Muted, style = MaterialTheme.typography.bodyMedium); u.professional?.let { Rating(it.ratingAvg, it.ratingCount) } }
        }
        if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        ErrorText(vm.error)
        AppCard(padding = 4.dp) {
            MenuRow(Icons.Outlined.Person, "Dados da conta") { go("account") }
            if (isPro) { MenuRow(Icons.Outlined.Badge, "Perfil profissional") { go("edit-pro") }; MenuRow(Icons.Outlined.PhotoLibrary, "Galeria de trabalhos") { go("portfolio") } }
            else MenuRow(Icons.Outlined.StarOutline, "Minhas avaliações") { go("my-reviews") }
            MenuRow(Icons.Outlined.Notifications, "Notificações") { go("notifications") }
            MenuRow(Icons.Outlined.Lock, if (u.hasPassword) "Alterar senha" else "Criar senha") { go("password") }
        }
        AppCard(padding = 4.dp) {
            MenuRow(Icons.Outlined.PrivacyTip, "Política de privacidade") { openPage(context, vm.server.trimEnd('/') + "/privacidade") }
            MenuRow(Icons.Outlined.Description, "Termos de uso") { openPage(context, vm.server.trimEnd('/') + "/termos") }
            MenuRow(Icons.Outlined.Download, "Baixar meus dados") { export.launch("chamaja-meus-dados.json") }
            MenuRow(Icons.Outlined.DeleteForever, "Excluir minha conta", Danger) { go("delete") }
        }
        SecondaryButton("Sair da conta", { leaving = true }, icon = Icons.AutoMirrored.Outlined.Logout, enabled = !vm.busy)
        Text("Versão ${BuildConfig.VERSION_NAME}", Modifier.align(Alignment.CenterHorizontally), color = Muted, fontSize = 13.sp)
    } }
    if (leaving) Confirm("Sair da conta?", "Você precisará entrar novamente para ver suas solicitações.", "Sair", { leaving = false }) { vm.logout() }
}
@Composable
private fun MenuRow(icon: ImageVector, text: String, color: Color = Ink, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clip(ButtonShape).clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, tint = if (color == Ink) Purple else color); Spacer(Modifier.width(14.dp)); Text(text, Modifier.weight(1f), color = color); Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Muted)
}

@Composable
fun EditAccountScreen(onBack: () -> Unit, vm: AccountVm = hiltViewModel()) {
    val user by vm.user.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf(user?.name.orEmpty()) }
    var phone by rememberSaveable { mutableStateOf(user?.phone.orEmpty()) }
    Screen("Dados da conta", onBack, bottom = { BottomBar { PrimaryButton("Salvar", { vm.save(name, phone, onBack) }, loading = vm.busy) } }) { p -> FormColumn(p) {
        Field(name, { name = it }, "Nome completo", max = 120)
        Field(phone, { phone = it }, "Telefone com DDD", type = KeyboardType.Phone, max = 20, action = ImeAction.Done)
        InfoLine(Icons.Outlined.Email, user?.email.orEmpty())
        user?.professional?.document?.let { InfoLine(Icons.Outlined.Badge, "Documento: $it") }
        ErrorText(vm.error)
    } }
}
@Composable
fun PasswordScreen(onBack: () -> Unit, vm: AccountVm = hiltViewModel()) {
    val user by vm.user.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var current by rememberSaveable { mutableStateOf("") }
    var new by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    Screen("Senha", onBack, bottom = { BottomBar { PrimaryButton("Salvar senha", { vm.password(current, new, confirm) { Toast.makeText(context, "Senha alterada.", Toast.LENGTH_SHORT).show(); onBack() } }, loading = vm.busy) } }) { p -> FormColumn(p) {
        if (user?.hasPassword == true) Field(current, { current = it }, "Senha atual", password = true)
        Field(new, { new = it }, "Nova senha", password = true, hint = "Pelo menos 8 caracteres, com letras e números")
        Field(confirm, { confirm = it }, "Confirme a nova senha", password = true, action = ImeAction.Done)
        Text("Os outros aparelhos conectados à sua conta serão desconectados.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        ErrorText(vm.error)
    } }
}
@Composable
fun DeleteAccountScreen(onBack: () -> Unit, vm: AccountVm = hiltViewModel()) {
    val user by vm.user.collectAsStateWithLifecycle()
    var password by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf(false) }
    Screen("Excluir conta", onBack) { p -> FormColumn(p) {
        Notice("Seus dados pessoais, fotos e mensagens serão apagados. Solicitações abertas serão canceladas. Não é possível desfazer.", Icons.Outlined.WarningAmber, Danger, DangerSoft)
        if (user?.hasPassword == true) Field(password, { password = it }, "Digite sua senha para confirmar", password = true, action = ImeAction.Done)
        ErrorText(vm.error)
        SecondaryButton(if (vm.busy) "Excluindo..." else "Excluir minha conta", { confirm = true }, enabled = !vm.busy, color = Danger)
    } }
    if (confirm) Confirm("Excluir definitivamente?", "Sua conta e seus dados serão apagados agora.", "Excluir conta", { confirm = false }, true) { vm.delete(password) }
}
@Composable
fun MyReviewsScreen(onBack: () -> Unit, vm: AccountVm = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.loadReviews() }
    Screen("Minhas avaliações", onBack) { p -> LoadContent(vm.reviews, vm::loadReviews, Modifier.padding(p)) { l ->
        if (l.isEmpty()) EmptyState(Icons.Outlined.StarOutline, "Nenhuma avaliação ainda", "Depois de um serviço concluído, conte como foi.", Modifier.padding(p))
        else LazyColumn(Modifier.padding(p).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { items(l, { it.id }) { ReviewCard(it) } }
    } }
}

// ---- Notificações ----
@HiltViewModel
class NotificationsVm @Inject constructor(private val repo: NotificationRepository) : BaseVm() {
    val list = repo.items.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    var older by mutableStateOf<List<AppNotification>>(emptyList()); private set
    var end by mutableStateOf(false); private set
    init { refresh() }
    /** A lista mostra o que era novo; no servidor tudo passa a constar como lido. */
    fun refresh() = run { repo.refresh(); repo.readAll() }
    fun more(last: Long) = run { val r = repo.older(last); older = older + r; end = r.size < 50 }
}
@Composable
fun NotificationsScreen(onBack: () -> Unit, vm: NotificationsVm = hiltViewModel(), onOpen: (AppNotification) -> Unit) {
    val first by vm.list.collectAsStateWithLifecycle()
    Screen("Notificações", onBack) { p ->
        val f = first
        when {
            f == null && vm.error != null -> LoadContent(Load.Err(vm.error!!), vm::refresh, Modifier.padding(p)) {}
            f == null -> LoadingBox(Modifier.padding(p))
            f.isEmpty() -> EmptyState(Icons.Outlined.NotificationsNone, "Nenhuma notificação", "Avisos sobre orçamentos, mensagens e serviços aparecem aqui.", Modifier.padding(p))
            else -> LazyColumn(Modifier.padding(p).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                vm.error?.let { item { ErrorText(it) } }
                val all = (f + vm.older).distinctBy { it.id }
                items(all, { it.id }) { n -> AppCard(onClick = if (n.requestId != null) ({ onOpen(n) }) else null) { Row {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(PurpleSoft), contentAlignment = Alignment.Center) { Icon(icon(n.type), null, Modifier.size(22.dp), tint = Purple) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(n.title, fontWeight = if (n.read) FontWeight.Medium else FontWeight.Bold); Text(n.body, style = MaterialTheme.typography.bodyMedium); Text(moment(n.createdAt), color = Muted, fontSize = 13.sp)
                    }
                    if (!n.read) Box(Modifier.padding(top = 6.dp).size(9.dp).clip(CircleShape).background(Purple))
                } } }
                if (f.size >= 50 && !vm.end) item { SecondaryButton("Carregar mais", { vm.more(all.last().id) }, enabled = !vm.busy) }
            }
        }
    }
}
private fun icon(type: String) = when (type) {
    "new_message" -> Icons.AutoMirrored.Outlined.Chat
    "new_quote", "quote_accepted", "quote_rejected" -> Icons.Outlined.RequestQuote
    "new_review" -> Icons.Outlined.StarOutline
    "service_completed" -> Icons.Outlined.TaskAlt
    "request_cancelled", "request_declined" -> Icons.Outlined.Cancel
    "account" -> Icons.Outlined.ManageAccounts
    else -> Icons.Outlined.Assignment
}
