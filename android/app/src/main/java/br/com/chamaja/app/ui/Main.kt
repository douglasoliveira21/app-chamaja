package br.com.chamaja.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import br.com.chamaja.app.OpenTarget
import br.com.chamaja.app.data.AppError
import br.com.chamaja.app.data.Session
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Base dos ViewModels: uma operação por vez, com carregamento e erro observáveis. */
abstract class BaseVm : ViewModel() {
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true; error = null
        viewModelScope.launch {
            try { block() } catch (e: AppError) { error = e.message } finally { busy = false }
        }
    }
    protected suspend fun <T> load(block: suspend () -> T): Load<T> = try { Load.Ok(block()) } catch (e: AppError) { Load.Err(e.message!!) }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)
private val clientTabs = listOf(Tab("home", "Início", Icons.Filled.Home), Tab("search", "Buscar", Icons.Outlined.Search),
    Tab("requests", "Contratações", Icons.Outlined.Assignment), Tab("profile", "Perfil", Icons.Outlined.PersonOutline))
private val proTabs = listOf(Tab("home", "Início", Icons.Filled.Home), Tab("requests", "Solicitações", Icons.Outlined.Assignment),
    Tab("services", "Serviços", Icons.Outlined.HomeRepairService), Tab("profile", "Perfil", Icons.Outlined.PersonOutline))

@Composable
fun AppRoot(session: Session, opened: MutableStateFlow<OpenTarget?>) {
    val ready by session.ready.collectAsStateWithLifecycle()
    val user by session.user.collectAsStateWithLifecycle()
    if (!ready) return
    // Cada perfil tem seu próprio grafo: ao entrar ou sair, a pilha anterior é descartada.
    // Entrar e sair esmaecem de uma área para a outra, em vez de trocar de uma vez.
    AnimatedContent(user?.let { it.id to it.isPro }, transitionSpec = { fadeIn(tween(350, delayMillis = 100)) togetherWith fadeOut(tween(150)) }, label = "conta") { account ->
        val nav = rememberNavController()
        if (account == null) AuthNav(nav) else MainNav(nav, account.second, opened)
    }
}

@Composable
private fun AuthNav(nav: NavHostController) = NavMotion().let { m -> NavHost(nav, "welcome", enterTransition = m.enter, exitTransition = m.exit, popEnterTransition = m.popEnter, popExitTransition = m.popExit) {
    composable("welcome") { WelcomeScreen({ nav.navigate("register") }, { nav.navigate("register-pro") }, { nav.navigate("login") }) }
    composable("login") { LoginScreen({ nav.back() }, { nav.navigate("forgot") }, { nav.navigate("register") { popUpTo("welcome") } }) }
    composable("register") { RegisterScreen({ nav.back() }, { nav.navigate("login") { popUpTo("welcome") } }) }
    composable("register-pro") { RegisterProScreen({ nav.back() }) }
    composable("forgot") { ForgotScreen({ nav.back() }) }
} }

@Composable
private fun MainNav(nav: NavHostController, isPro: Boolean, opened: MutableStateFlow<OpenTarget?>) {
    val tabs = if (isPro) proTabs else clientTabs
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    // Só quando faz sentido: para o profissional ao entrar e para o cliente ao acompanhar uma solicitação.
    if (isPro || current == "requests" || current == "request/{id}") AskNotifications()
    val target by opened.collectAsStateWithLifecycle()
    LaunchedEffect(target, entry != null) {
        val t = target ?: return@LaunchedEffect
        if (entry == null) return@LaunchedEffect
        opened.value = null
        nav.navigate("request/${t.requestId}") { launchSingleTop = true }
        if (t.chat) nav.navigate("chat/${t.requestId}") { launchSingleTop = true }
    }
    Scaffold(
        containerColor = Canvas, contentWindowInsets = WindowInsets(0),
        bottomBar = {
            // Deslize em vez de expandir: não recalcula o layout da tela a cada quadro.
            AnimatedVisibility(tabs.any { it.route == current }, enter = slideInVertically(tween(250, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(250)),
                exit = slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(150))) { Column {
                HorizontalDivider(color = Line)
                NavigationBar(containerColor = Canvas) {
                    tabs.forEach { t ->
                        val selected = t.route == current
                        NavigationBarItem(
                            selected, {
                                if (!selected) nav.navigate(t.route) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }
                            },
                            icon = { Icon(t.icon, null) }, label = { Text(t.label, fontSize = labelSize(12f), letterSpacing = 0.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(selectedIconColor = Purple, selectedTextColor = Purple, indicatorColor = Color.Transparent, unselectedIconColor = Ink, unselectedTextColor = Ink),
                        )
                    }
                }
            } }
        },
    ) { p ->
        val motion = remember(tabs) { NavMotion(tabs.map { it.route }.toSet(), still = if (isPro) emptySet() else setOf("home")) }
        NavHost(nav, "home", Modifier.padding(p).consumeWindowInsets(p), enterTransition = motion.enter, exitTransition = motion.exit,
            popEnterTransition = motion.popEnter, popExitTransition = motion.popExit) {
            if (isPro) proGraph(nav) else clientGraph(nav)
            commonGraph(nav, isPro)
        }
    }
}

private val idArg = listOf(navArgument("id") { type = NavType.StringType })

private fun NavGraphBuilder.clientGraph(nav: NavHostController) {
    val open: (String) -> Unit = { nav.navigate("pro/$it") }
    composable("home") {
        HomeScreen(open, { nav.navigate("notifications") },
            { nav.navigate("search") { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true } }, { nav.navigate("results/$it") })
    }
    composable("search") { SearchScreen(null, open) }
    composable("results/{category}", listOf(navArgument("category") { type = NavType.IntType })) { SearchScreen({ nav.back() }, open) }
    composable("pro/{id}", idArg) { e ->
        val id = e.arguments!!.getString("id")!!
        ProfessionalScreen({ nav.back() }, { nav.navigate("ask/$id") }, { nav.navigate("pro-reviews/$id") })
    }
    composable("pro-reviews/{id}", idArg) { ReviewsScreen({ nav.back() }) }
    composable("ask/{id}", idArg) { NewRequestScreen({ nav.back() }) { nav.navigate("request/$it") { popUpTo("pro/{id}") } } }
    composable("review/{id}", idArg) { WriteReviewScreen({ nav.back() }) }
    composable("my-reviews") { MyReviewsScreen({ nav.back() }) }
}

private fun NavGraphBuilder.proGraph(nav: NavHostController) {
    composable("home") { DashboardScreen({ nav.navigate("notifications") }, { nav.navigate("request/$it") }, { nav.navigate("edit-pro") }, { nav.navigate("portfolio") }) }
    composable("services") { ServicesScreen { nav.navigate("service?id=${it.orEmpty()}") } }
    composable("service?id={id}", listOf(navArgument("id") { type = NavType.StringType; defaultValue = "" })) { EditServiceScreen({ nav.back() }) }
    composable("edit-pro") { EditProScreen({ nav.back() }) }
    composable("portfolio") { PortfolioScreen({ nav.back() }) }
}

private fun NavGraphBuilder.commonGraph(nav: NavHostController, isPro: Boolean) {
    composable("requests") { RequestsScreen(isPro) { nav.navigate("request/$it") } }
    composable("request/{id}", idArg) { e ->
        val id = e.arguments!!.getString("id")!!
        RequestScreen({ nav.back() }, { nav.navigate("chat/$id") }, { nav.navigate("review/$id") }, { if (!isPro) nav.navigate("pro/$it") })
    }
    composable("chat/{id}", idArg) { ChatScreen({ nav.back() }) }
    composable("profile") { ProfileScreen(isPro) { nav.navigate(it) } }
    composable("account") { EditAccountScreen({ nav.back() }) }
    composable("password") { PasswordScreen({ nav.back() }) }
    composable("delete") { DeleteAccountScreen({ nav.back() }) }
    composable("notifications") { NotificationsScreen({ nav.back() }) { n ->
        n.requestId?.let { nav.navigate(if (n.type == "new_message") "chat/$it" else "request/$it") }
    } }
}

/** Pede a permissão de notificações uma vez, já com a conta aberta. */
@Composable
private fun AskNotifications() {
    if (Build.VERSION.SDK_INT < 33) return
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
        if (!asked && !prefs.getBoolean("asked_notifications", false)) {
            asked = true
            prefs.edit().putBoolean("asked_notifications", true).apply()
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

/** Volta uma tela, mas nunca esvazia a pilha (toques repetidos em Voltar). */
private fun NavHostController.back() { if (previousBackStackEntry != null) popBackStack() }
