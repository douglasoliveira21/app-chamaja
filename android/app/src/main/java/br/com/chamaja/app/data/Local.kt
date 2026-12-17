package br.com.chamaja.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import br.com.chamaja.app.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

// ---- Cache local (Room) ----
/** Listas já carregadas, guardadas como JSON para consulta sem internet. */
@Entity(tableName = "cache") data class CacheEntry(@PrimaryKey val key: String, val json: String)
@Entity(tableName = "messages") data class MessageEntity(
    @PrimaryKey val id: Long, @ColumnInfo(index = true) val requestId: String, val senderId: String, val body: String, val imageUrl: String?, val createdAt: String,
)

@Dao interface CacheDao {
    @Query("SELECT json FROM cache WHERE `key` = :key") fun observe(key: String): Flow<String?>
    @Query("SELECT json FROM cache WHERE `key` = :key") suspend fun get(key: String): String?
    @Upsert suspend fun put(entry: CacheEntry)
    @Query("SELECT * FROM messages WHERE requestId = :requestId ORDER BY id") fun messages(requestId: String): Flow<List<MessageEntity>>
    @Query("SELECT coalesce(max(id), 0) FROM messages WHERE requestId = :requestId") suspend fun lastMessage(requestId: String): Long
    @Upsert suspend fun putMessages(items: List<MessageEntity>)
}
@Database(entities = [CacheEntry::class, MessageEntity::class], version = 1)
abstract class AppDatabase : RoomDatabase() { abstract fun cache(): CacheDao }

// ---- Preferências e sessão (DataStore) ----
private val Context.store by preferencesDataStore("chamaja")

/** Cifra os tokens com uma chave AES guardada no Android Keystore. */
private object Vault {
    private const val ALIAS = "chamaja_session"
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun encrypt(text: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }
    fun decrypt(text: String): String {
        val raw = Base64.decode(text, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12)) }
        return String(c.doFinal(raw, 12, raw.size - 12))
    }
}

@Serializable data class Place(val lat: Double, val lng: Double, val label: String)

@Singleton
class Session @Inject constructor(@ApplicationContext private val context: Context, private val json: Json) {
    private val tokensKey = stringPreferencesKey("tokens")
    private val userKey = stringPreferencesKey("user")
    private val placeKey = stringPreferencesKey("place")
    private val serverKey = stringPreferencesKey("server")
    private val mutex = Mutex()
    private val _user = MutableStateFlow<User?>(null)
    private val _ready = MutableStateFlow(false)
    private val _place = MutableStateFlow<Place?>(null)

    val user: StateFlow<User?> = _user
    val ready: StateFlow<Boolean> = _ready
    val place: StateFlow<Place?> = _place
    @Volatile var tokens: Tokens? = null; private set
    @Volatile var server: String = BuildConfig.API_URL; private set

    /** Carrega a sessão salva. É seguro chamar mais de uma vez. */
    suspend fun load() = mutex.withLock {
        if (_ready.value) return@withLock
        val p = context.store.data.first()
        if (BuildConfig.DEBUG) p[serverKey]?.let { server = it }
        // Se a chave do Keystore se perder, o usuário apenas entra novamente.
        tokens = runCatching { p[tokensKey]?.let { json.decodeFromString<Tokens>(Vault.decrypt(it)) } }.getOrNull()
        _user.value = if (tokens == null) null else runCatching { p[userKey]?.let { json.decodeFromString<User>(it) } }.getOrNull()
        if (_user.value == null) tokens = null
        _place.value = runCatching { p[placeKey]?.let { json.decodeFromString<Place>(it) } }.getOrNull()
        _ready.value = true
    }
    suspend fun start(r: AuthResult) { saveTokens(Tokens(r.accessToken, r.refreshToken)); setUser(r.user) }
    suspend fun saveTokens(t: Tokens) {
        tokens = t
        context.store.edit { it[tokensKey] = Vault.encrypt(json.encodeToString(t)) }
    }
    suspend fun setUser(u: User) {
        if (tokens == null) return
        _user.value = u
        context.store.edit { it[userKey] = json.encodeToString(u) }
    }
    suspend fun setPlace(p: Place) { _place.value = p; context.store.edit { it[placeKey] = json.encodeToString(p) } }
    suspend fun clear() {
        tokens = null
        context.store.edit { it.remove(tokensKey); it.remove(userKey); it.remove(placeKey) }
        _place.value = null
        _user.value = null
    }
    /** Só existe no APK de testes. */
    suspend fun setServer(url: String) {
        if (!BuildConfig.DEBUG) return
        server = url
        context.store.edit { it[serverKey] = url }
    }
    fun absolute(path: String) = server.trimEnd('/') + path
}
