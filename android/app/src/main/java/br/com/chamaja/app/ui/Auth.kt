package br.com.chamaja.app.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.chamaja.app.BuildConfig
import br.com.chamaja.app.R
import br.com.chamaja.app.data.*
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class AuthVm @Inject constructor(private val repo: AuthRepository, private val session: Session) : BaseVm() {
    var info by mutableStateOf<String?>(null)
    var codeSent by mutableStateOf(false)
    val server get() = session.server

    fun login(email: String, password: String) = run {
        if (email.isBlank() || password.isBlank()) throw AppError("Informe seu e-mail e sua senha.")
        repo.login(email.trim(), password)
    }
    fun register(name: String, email: String, phone: String, password: String, confirm: String, terms: Boolean) = run {
        checkPassword(password, confirm); checkTerms(terms)
        repo.register(RegisterBody(name.trim(), email.trim(), phone, password, true))
    }
    fun google(context: Context) = run {
        val token = try {
            val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).build()
            val c = CredentialManager.create(context).getCredential(context, GetCredentialRequest(listOf(option))).credential
            if (c !is CustomCredential || c.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) throw AppError("Conta Google não reconhecida.")
            GoogleIdTokenCredential.createFrom(c.data).idToken
        } catch (_: GetCredentialCancellationException) { return@run
        } catch (_: GetCredentialException) { throw AppError("Não foi possível entrar com o Google neste aparelho.") }
        repo.google(token)
    }
    fun sendCode(email: String) = run {
        if (email.isBlank()) throw AppError("Informe seu e-mail.")
        info = repo.forgot(email.trim()); codeSent = true
    }
    fun reset(email: String, code: String, password: String, confirm: String, done: () -> Unit) = run {
        checkPassword(password, confirm)
        repo.reset(email.trim(), code.trim(), password); done()
    }
    fun setServer(url: String, done: () -> Unit) = run {
        val u = url.trim().let { if ("://" in it) it else "http://$it" }.trimEnd('/') + "/"
        runCatching { java.net.URI(u).toURL().host.ifBlank { null } }.getOrNull() ?: throw AppError("Endereço inválido.")
        session.setServer(u); done()
    }
}
fun checkPassword(password: String, confirm: String) {
    if (password.length < 8 || password.none { it.isLetter() } || password.none { it.isDigit() }) throw AppError("A senha precisa ter pelo menos 8 caracteres, com letras e números.")
    if (password != confirm) throw AppError("As senhas não são iguais.")
}
private fun checkTerms(ok: Boolean) { if (!ok) throw AppError("Aceite os termos e a política de privacidade para continuar.") }

/** Abre uma página pública (termos ou privacidade) no navegador do aparelho. */
fun openPage(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
        .onFailure { android.widget.Toast.makeText(context, "Nenhum navegador encontrado.", android.widget.Toast.LENGTH_LONG).show() }
}

// ---- Apresentação ----
@Composable
fun WelcomeScreen(onStart: () -> Unit, onPro: () -> Unit, onLogin: () -> Unit, vm: AuthVm = hiltViewModel()) {
    val pager = rememberPagerState { 3 }
    var serverDialog by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Canvas).safeDrawingPadding().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { page ->
            Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f, false).heightIn(max = 270.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    when (page) {
                        0 -> Image(painterResource(R.drawable.hero), "Três profissionais de serviços sorrindo", Modifier.fillMaxWidth(), contentScale = ContentScale.Fit)
                        1 -> Illustration(Icons.Outlined.RequestQuote, listOf(Icons.Filled.PhotoCamera, Icons.Filled.CalendarMonth, Icons.Filled.Chat))
                        else -> Illustration(Icons.Outlined.VerifiedUser, listOf(Icons.Filled.Star, Icons.Filled.ThumbUp, Icons.Filled.Shield))
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text(listOf("Encontre o profissional ideal perto de você", "Peça orçamentos sem sair de casa", "Contrate com mais confiança")[page],
                    style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                Text(listOf("Serviços rápidos, confiáveis e na sua região.", "Descreva o serviço, envie fotos e converse pelo chat.", "Veja avaliações de clientes e perfis verificados.")[page],
                    Modifier.padding(horizontal = 24.dp), fontSize = 18.sp, lineHeight = 25.sp, color = Muted, textAlign = TextAlign.Center)
            }
        }
        Row(Modifier.padding(vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            repeat(3) { Box(Modifier.size(9.dp).clip(CircleShape).background(if (it == pager.currentPage) Purple else Color(0xFFBDBBC9))) }
        }
        PrimaryButton("Começar", onStart); Spacer(Modifier.height(14.dp))
        SecondaryButton("Cadastrar-me como profissional", onPro); Spacer(Modifier.height(4.dp))
        TextButton(onLogin, Modifier.heightIn(min = 48.dp)) { Text("Já tenho conta") }
        if (BuildConfig.DEBUG) TextButton({ serverDialog = true }) { Text("Versão de testes: ${vm.server}", color = Muted, fontSize = 12.sp) }
        Spacer(Modifier.height(6.dp))
    }
    if (serverDialog) {
        var url by rememberSaveable { mutableStateOf(vm.server) }
        AlertDialog({ serverDialog = false }, { TextButton({ vm.setServer(url) { serverDialog = false } }) { Text("Salvar") } },
            title = { Text("Servidor de testes") }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Text("Em um celular, use o IP do computador na mesma rede Wi-Fi."); Field(url, { url = it }, "Endereço da API", type = KeyboardType.Uri); ErrorText(vm.error) } },
            dismissButton = { TextButton({ serverDialog = false }) { Text("Voltar") } })
    }
}
@Composable
private fun Illustration(main: ImageVector, around: List<ImageVector>) = Box(Modifier.size(250.dp), contentAlignment = Alignment.Center) {
    Box(Modifier.size(210.dp).clip(CircleShape).background(PurpleSoft))
    Icon(main, null, Modifier.size(112.dp), tint = Purple)
    listOf(Alignment.TopEnd, Alignment.CenterStart, Alignment.BottomEnd).forEachIndexed { i, a ->
        Box(Modifier.align(a).padding(12.dp).size(54.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) { Icon(around[i], null, tint = if (i == 0) Star else Purple) }
    }
}

// ---- Entrar e criar conta ----
@Composable
fun LoginScreen(onBack: () -> Unit, onForgot: () -> Unit, onRegister: () -> Unit, vm: AuthVm = hiltViewModel()) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    Screen("Entrar", onBack) { p -> FormColumn(p) {
        Text("Que bom ter você de volta.", color = Muted)
        Field(email, { email = it }, "E-mail", type = KeyboardType.Email)
        Field(password, { password = it }, "Senha", password = true, action = ImeAction.Done, onDone = { vm.login(email, password) })
        ErrorText(vm.error)
        PrimaryButton("Entrar", { vm.login(email, password) }, loading = vm.busy)
        TextButton(onForgot, Modifier.align(Alignment.CenterHorizontally)) { Text("Esqueci minha senha") }
        GoogleButton(vm, context)
        TextButton(onRegister, Modifier.align(Alignment.CenterHorizontally)) { Text("Criar uma conta") }
    } }
}
@Composable
private fun GoogleButton(vm: AuthVm, context: Context) {
    if (BuildConfig.GOOGLE_WEB_CLIENT_ID.isEmpty()) return
    SecondaryButton("Continuar com o Google", { vm.google(context) }, enabled = !vm.busy)
    Text("Ao continuar com o Google, você aceita os termos de uso e a política de privacidade.", color = Muted, fontSize = 13.sp, lineHeight = 18.sp)
}

@Composable
fun RegisterScreen(onBack: () -> Unit, onLogin: () -> Unit, vm: AuthVm = hiltViewModel()) {
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    var terms by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    Screen("Criar conta", onBack) { p -> FormColumn(p) {
        Text("Crie sua conta para pedir orçamentos.", color = Muted)
        Field(name, { name = it }, "Nome completo", max = 120)
        Field(email, { email = it }, "E-mail", type = KeyboardType.Email)
        Field(phone, { phone = it }, "Telefone com DDD", type = KeyboardType.Phone, max = 20)
        Field(password, { password = it }, "Senha", password = true, hint = "Pelo menos 8 caracteres, com letras e números")
        Field(confirm, { confirm = it }, "Confirme a senha", password = true, action = ImeAction.Done)
        Terms(terms, vm.server) { terms = it }
        ErrorText(vm.error)
        PrimaryButton("Criar conta", { vm.register(name, email, phone, password, confirm, terms) }, loading = vm.busy)
        GoogleButton(vm, context)
        TextButton(onLogin, Modifier.align(Alignment.CenterHorizontally)) { Text("Já tenho conta") }
    } }
}
@Composable
private fun Terms(checked: Boolean, server: String, onChange: (Boolean) -> Unit) = Column {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null); Spacer(Modifier.width(12.dp)); Text("Li e aceito os termos de uso e a política de privacidade.", style = MaterialTheme.typography.bodyMedium)
    }
    Row {
        TextButton({ openPage(context, server.trimEnd('/') + "/termos") }) { Text("Ver termos", fontSize = 14.sp) }
        TextButton({ openPage(context, server.trimEnd('/') + "/privacidade") }) { Text("Ver política", fontSize = 14.sp) }
    }
}

@Composable
fun ForgotScreen(onBack: () -> Unit, vm: AuthVm = hiltViewModel()) {
    var email by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    Screen("Recuperar senha", onBack) { p -> FormColumn(p) {
        if (!vm.codeSent) {
            Text("Enviaremos um código de 6 números para o seu e-mail.", color = Muted)
            Field(email, { email = it }, "E-mail", type = KeyboardType.Email, action = ImeAction.Done)
            ErrorText(vm.error)
            PrimaryButton("Enviar código", { vm.sendCode(email) }, loading = vm.busy)
        } else {
            vm.info?.let { Notice(it, Icons.Outlined.MarkEmailRead) }
            Field(code, { code = it.filter(Char::isDigit) }, "Código recebido", type = KeyboardType.Number, max = 6)
            Field(password, { password = it }, "Nova senha", password = true)
            Field(confirm, { confirm = it }, "Confirme a nova senha", password = true, action = ImeAction.Done)
            ErrorText(vm.error)
            PrimaryButton("Alterar senha", { vm.reset(email, code, password, confirm) {
                android.widget.Toast.makeText(context, "Senha alterada. Entre com a nova senha.", android.widget.Toast.LENGTH_LONG).show(); onBack()
            } }, loading = vm.busy)
            TextButton({ vm.codeSent = false; vm.error = null }, Modifier.align(Alignment.CenterHorizontally)) { Text("Enviar outro código") }
        }
    } }
}

// ---- Cadastro do profissional ----
/** Campos do perfil profissional, usados no cadastro e na edição. */
class ProFields(d: ProData? = null) {
    var address by mutableStateOf(d?.address.orEmpty())
    var city by mutableStateOf(d?.city.orEmpty())
    var state by mutableStateOf(d?.state.orEmpty())
    var description by mutableStateOf(d?.description.orEmpty())
    var experience by mutableStateOf(d?.experience.orEmpty())
    var hours by mutableStateOf(d?.hours.orEmpty())
    var regions by mutableStateOf(d?.regions.orEmpty())
    var radius by mutableStateOf((d?.radiusKm ?: 20).toString())
    var categories by mutableStateOf(d?.categoryIds?.toSet() ?: emptySet())
    private var point: Triple<Double, Double, String>? = d?.let { Triple(it.lat, it.lng, key()) }
    /** Cidade em que o GPS foi usado; vazia quando o aparelho não identificou a cidade. */
    private var gpsCity: String? = null
    private fun key() = "$address|$city|$state"

    fun checkAddress() {
        if (address.trim().length < 5) throw AppError("Informe seu endereço.")
        if (city.trim().length < 2) throw AppError("Informe a cidade.")
        if (state !in STATES) throw AppError("Escolha o estado.")
    }
    fun checkWork() {
        if (categories.isEmpty()) throw AppError("Escolha pelo menos uma categoria.")
        if (description.trim().length < 10) throw AppError("Conte um pouco sobre seu trabalho (mínimo de 10 caracteres).")
        if ((radius.toIntOrNull() ?: 0) !in 1..500) throw AppError("Informe um raio de atendimento de 1 a 500 km.")
    }
    suspend fun useCurrent(location: LocationRepository) {
        val here = location.current()
        location.reverse(here.lat, here.lng)?.let { a ->
            listOfNotNull(a.thoroughfare, a.subThoroughfare).joinToString(", ").ifBlank { null }?.let { address = it }
            (a.locality ?: a.subAdminArea)?.let { city = it }
            stateCode(a.adminArea)?.let { state = it }
        }
        point = Triple(here.lat, here.lng, key())
        gpsCity = "$city|$state"
    }
    /** Converte o endereço em coordenadas, exceto se ele não mudou desde a última vez. */
    suspend fun form(location: LocationRepository): ProForm {
        checkAddress(); checkWork()
        val p = point?.takeIf { it.third == key() || gpsCity == "|" || gpsCity == "$city|$state" } ?: try {
            location.find("$address, $city, $state").let { Triple(it.lat, it.lng, key()) }
        } catch (_: AppError) { throw AppError("Não encontramos este endereço no mapa. Confira os dados ou toque em Usar minha localização.") }
        point = p
        return ProForm(address.trim(), city.trim(), state, p.first, p.second, description.trim(), experience.trim(), hours.trim(), regions.trim(), radius.toInt(), categories.toList())
    }
}

@HiltViewModel
class RegisterProVm @Inject constructor(
    private val auth: AuthRepository, private val pro: ProRepository, private val catalog: CatalogRepository,
    private val location: LocationRepository, private val uploader: PhotoUploader, session: Session,
) : BaseVm() {
    val categories = catalog.categories
    val server = session.server
    var step by mutableIntStateOf(0)
    var name by mutableStateOf(""); var document by mutableStateOf(""); var email by mutableStateOf(""); var phone by mutableStateOf("")
    var password by mutableStateOf(""); var confirm by mutableStateOf(""); var terms by mutableStateOf(false)
    val fields = ProFields()
    val services = mutableStateListOf<NewService>()

    init { refresh() }
    fun refresh() = run { catalog.refreshCategories() }
    fun hasPermission() = location.hasPermission()
    fun locate() = run { fields.useCurrent(location) }
    fun next() = run {
        when (step) {
            0 -> {
                if (name.trim().length < 3) throw AppError("Informe seu nome completo.")
                if (document.count { it.isLetterOrDigit() } !in listOf(11, 14)) throw AppError("Informe um CPF ou CNPJ completo.")
                if (phone.count { it.isDigit() } < 10) throw AppError("Informe um telefone com DDD.")
                if ('@' !in email) throw AppError("Informe um e-mail válido.")
                checkPassword(password, confirm)
            }
            1 -> fields.checkAddress()
            2 -> fields.checkWork()
        }
        step++
    }
    fun addService(n: String, price: String) = run {
        if (n.trim().length < 2) throw AppError("Informe o nome do serviço.")
        val cents = parseMoney(price)
        if (price.isNotBlank() && cents == null) throw AppError("Preço inválido. Use um valor como 150,00.")
        services += NewService(n.trim(), cents)
    }
    fun submit(context: Context, avatar: SnapshotUris, photos: SnapshotUris) = run {
        checkTerms(terms)
        val f = fields.form(location)
        // Depois que a conta existe, falhas nas fotos não podem desfazer o cadastro.
        withContext(NonCancellable) {
            auth.registerPro(RegisterProBody(name.trim(), email.trim(), phone, password, true, document, f.address, f.city, f.state, f.lat, f.lng,
                f.description, f.experience, f.hours, f.regions, f.radiusKm, f.categoryIds, services.toList()))
            try {
                avatar.list.firstOrNull()?.let { auth.setAvatar(uploader.upload(it, "avatar")) }
                if (photos.list.isNotEmpty()) pro.addPortfolio(uploader.uploadAll(photos.list, "portfolio"))
            } catch (_: AppError) {
                android.widget.Toast.makeText(context, "Conta criada, mas algumas fotos não foram enviadas. Adicione-as em Perfil.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
}

@Composable
fun RegisterProScreen(onBack: () -> Unit, vm: RegisterProVm = hiltViewModel()) {
    val context = LocalContext.current
    val categories by vm.categories.collectAsStateWithLifecycle(emptyList())
    val avatar = rememberUris(); val photos = rememberUris()
    val back = { if (vm.step == 0) onBack() else { vm.step--; vm.error = null } }
    BackHandler(vm.step > 0 && !vm.busy) { back() }
    Screen("Cadastro profissional", { if (!vm.busy) back() }, bottom = {
        BottomBar { if (vm.step < 3) PrimaryButton("Continuar", vm::next, loading = vm.busy) else PrimaryButton("Enviar cadastro", { vm.submit(context.applicationContext, avatar, photos) }, loading = vm.busy) }
    }) { p -> key(vm.step) { FormColumn(p) {
        Text("Etapa ${vm.step + 1} de 4: ${listOf("seus dados", "endereço", "seu trabalho", "serviços e fotos")[vm.step]}", color = Muted)
        LinearProgressIndicator({ (vm.step + 1) / 4f }, Modifier.fillMaxWidth(), drawStopIndicator = {})
        when (vm.step) {
            0 -> {
                Field(vm.name, { vm.name = it }, "Nome completo", max = 120)
                Field(vm.document, { vm.document = it }, "CPF ou CNPJ", max = 18, hint = "Usado só para verificação. Não aparece no perfil.")
                Field(vm.phone, { vm.phone = it }, "Telefone com DDD (WhatsApp)", type = KeyboardType.Phone, max = 20)
                Field(vm.email, { vm.email = it }, "E-mail", type = KeyboardType.Email)
                Field(vm.password, { vm.password = it }, "Senha", password = true, hint = "Pelo menos 8 caracteres, com letras e números")
                Field(vm.confirm, { vm.confirm = it }, "Confirme a senha", password = true, action = ImeAction.Done)
            }
            1 -> { Notice("Os clientes veem só sua localização aproximada, nunca o endereço."); AddressFields(vm.fields, vm.busy, vm::hasPermission, vm::locate) }
            2 -> WorkFields(vm.fields, categories, vm::refresh)
            else -> {
                SectionTitle("Foto de perfil"); PhotoPicker(avatar, "Escolher foto", 1)
                SectionTitle("Serviços oferecidos"); NewServices(vm)
                SectionTitle("Fotos de trabalhos"); PhotoPicker(photos, "Adicionar fotos", 10)
                Terms(vm.terms, vm.server) { vm.terms = it }
            }
        }
        ErrorText(vm.error)
    } } }
}
@Composable
private fun NewServices(vm: RegisterProVm) {
    var name by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    vm.services.forEachIndexed { i, s -> AppCard(padding = 10.dp) { Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(s.name, fontWeight = FontWeight.SemiBold); Text(s.priceCents?.let { "A partir de ${money(it)}" } ?: "Preço sob consulta", color = Muted, fontSize = 14.sp) }
        IconButton({ vm.services.removeAt(i) }) { Icon(Icons.Outlined.Delete, "Remover ${s.name}") }
    } } }
    Field(name, { name = it }, "Nome do serviço", max = 100)
    Field(price, { price = it }, "Preço a partir de (opcional)", type = KeyboardType.Decimal, prefix = "R$ ", max = 14, action = ImeAction.Done)
    SecondaryButton("Adicionar serviço", { val n = vm.services.size; vm.addService(name, price); if (vm.services.size > n) { name = ""; price = "" } }, icon = Icons.Outlined.Add)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddressFields(f: ProFields, busy: Boolean, hasPermission: () -> Boolean, locate: () -> Unit) {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { locate() }
    SecondaryButton("Usar minha localização", { if (hasPermission()) locate() else ask.launch(LOCATION_PERMISSIONS) }, icon = Icons.Outlined.MyLocation, enabled = !busy)
    Field(f.address, { f.address = it }, "Rua e número")
    Field(f.city, { f.city = it }, "Cidade", max = 80)
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(f.state, {}, Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable), readOnly = true, label = { Text("Estado") }, shape = ButtonShape,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) })
        ExposedDropdownMenu(open, { open = false }) { STATES.forEach { s -> DropdownMenuItem({ Text(s) }, { f.state = s; open = false }) } }
    }
}
val LOCATION_PERMISSIONS = arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkFields(f: ProFields, categories: List<Category>, retry: () -> Unit) {
    SectionTitle("Categorias de atuação")
    if (categories.isEmpty()) TextButton(retry) { Text("Carregar categorias") }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        categories.forEach { c -> FilterChip(c.id in f.categories, { f.categories = if (c.id in f.categories) f.categories - c.id else f.categories + c.id }, { Text(c.name) },
            leadingIcon = { Icon(categoryStyle(c.icon).icon, null, Modifier.size(18.dp)) }) }
    }
    Field(f.description, { f.description = it }, "Descrição profissional", minLines = 4, max = 2000, hint = "O que você faz e como trabalha")
    Field(f.experience, { f.experience = it }, "Experiência", minLines = 2, max = 1000)
    Field(f.hours, { f.hours = it }, "Horários de atendimento", max = 300, hint = "Ex.: segunda a sábado, 8h às 18h")
    Field(f.regions, { f.regions = it }, "Regiões atendidas", max = 500, hint = "Ex.: Centro, Mooca e Tatuapé")
    Field(f.radius, { f.radius = it.filter(Char::isDigit) }, "Raio de atendimento em km", type = KeyboardType.Number, max = 3, action = ImeAction.Done)
}
