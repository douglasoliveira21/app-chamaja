package br.com.chamaja.app.push

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import br.com.chamaja.app.*
import br.com.chamaja.app.data.DeviceBody
import br.com.chamaja.app.data.Gateway
import br.com.chamaja.app.data.Session
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/** Inicializa o Firebase com os dados de local.properties e associa o aparelho à conta. */
@Singleton
class PushRegistrar @Inject constructor(@ApplicationContext private val context: Context, private val net: Gateway) {
    private val enabled = BuildConfig.FIREBASE_APP_ID.isNotEmpty() && BuildConfig.FIREBASE_API_KEY.isNotEmpty()

    fun initialize() {
        if (!enabled || FirebaseApp.getApps(context).isNotEmpty()) return
        FirebaseApp.initializeApp(context, FirebaseOptions.Builder().setApplicationId(BuildConfig.FIREBASE_APP_ID)
            .setApiKey(BuildConfig.FIREBASE_API_KEY).setProjectId(BuildConfig.FIREBASE_PROJECT_ID).setGcmSenderId(BuildConfig.FIREBASE_SENDER_ID).build())
        FirebaseMessaging.getInstance().isAutoInitEnabled = true
    }
    suspend fun register(token: String? = null) {
        if (!enabled) return
        runCatching {
            val t = token ?: FirebaseMessaging.getInstance().token.await()
            net.call { device(DeviceBody(t)) }
        }
    }
}

/** Conversa aberta na tela: suas mensagens não geram aviso. */
object OpenChat { @Volatile var requestId: String? = null }

@AndroidEntryPoint
class PushService : FirebaseMessagingService() {
    @Inject lateinit var registrar: PushRegistrar
    @Inject lateinit var session: Session
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        scope.launch { session.load(); if (session.user.value != null) registrar.register(token) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val d = message.data
        val requestId = d["requestId"].orEmpty()
        val type = d["type"].orEmpty()
        if (type == "new_message" && OpenChat.requestId == requestId) return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        // Mensagens da mesma conversa substituem o aviso anterior.
        val id = if (type == "new_message") requestId.hashCode() else (d["id"] ?: message.messageId).hashCode()
        val open = PendingIntent.getActivity(this, id, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_REQUEST, requestId).putExtra(EXTRA_TYPE, type), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        NotificationManagerCompat.from(this).notify(id, NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification).setColor(0xFF6040C8.toInt())
            .setContentTitle(d["title"]).setContentText(d["body"]).setStyle(NotificationCompat.BigTextStyle().bigText(d["body"]))
            .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).setContentIntent(open).build())
    }
}
