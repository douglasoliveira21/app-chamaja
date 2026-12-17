package br.com.chamaja.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import br.com.chamaja.app.data.Session
import br.com.chamaja.app.push.PushRegistrar
import br.com.chamaja.app.ui.AppRoot
import br.com.chamaja.app.ui.ChamaJaTheme
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.map.Mapper
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import javax.inject.Inject

const val CHANNEL = "updates"
const val EXTRA_REQUEST = "requestId"
const val EXTRA_TYPE = "type"

@HiltAndroidApp
class App : Application(), SingletonImageLoader.Factory {
    @Inject lateinit var session: Session
    @Inject lateinit var client: OkHttpClient
    @Inject lateinit var push: PushRegistrar
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Solicitações e mensagens", NotificationManager.IMPORTANCE_HIGH))
        push.initialize()
        scope.launch {
            session.load()
            session.user.distinctUntilChangedBy { it?.id }.collect { if (it != null) push.register() }
        }
    }

    /** As fotos usam o mesmo cliente HTTP: as privadas precisam do token da sessão. */
    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context)
        .components {
            add(Mapper<String, String> { data, _ -> if (data.startsWith("/files/")) session.absolute(data) else null })
            add(OkHttpNetworkFetcherFactory(callFactory = { client }))
        }
        .crossfade(true).build()
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var session: Session
    private val opened = MutableStateFlow<OpenTarget?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { !session.ready.value }
        val transparent = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(SystemBarStyle.light(transparent, transparent), SystemBarStyle.light(transparent, transparent))
        if (savedInstanceState == null) read(intent)
        setContent { ChamaJaTheme { AppRoot(session, opened) } }
    }
    /** O app é em português: datas e calendário seguem esse idioma em qualquer aparelho. */
    override fun attachBaseContext(base: android.content.Context) {
        val config = android.content.res.Configuration(base.resources.configuration).apply { setLocale(br.com.chamaja.app.ui.ptBR) }
        super.attachBaseContext(base.createConfigurationContext(config))
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); read(intent) }
    private fun read(i: Intent) {
        val id = i.getStringExtra(EXTRA_REQUEST)?.takeIf { v -> runCatching { java.util.UUID.fromString(v) }.isSuccess } ?: return
        opened.value = OpenTarget(id, i.getStringExtra(EXTRA_TYPE) == "new_message")
    }
}

/** Destino aberto a partir de uma notificação. */
data class OpenTarget(val requestId: String, val chat: Boolean)
