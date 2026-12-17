package br.com.chamaja.app.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.location.Address
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import retrofit2.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** Erro com mensagem pronta para exibir. */
class AppError(message: String, val code: String = "error") : Exception(message) {
    val offline get() = code == "offline"
}

@Singleton
class Gateway @Inject constructor(val api: Api, private val json: Json) {
    /** Executa uma chamada e traduz falhas de rede e de servidor para [AppError]. */
    suspend fun <T> call(block: suspend Api.() -> T): T = try {
        val r = api.block()
        if (r is Response<*> && !r.isSuccessful) throw HttpException(r)
        r
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        val m = runCatching { json.decodeFromString<Message0>(e.response()!!.errorBody()!!.string()) }.getOrNull()
        throw AppError(m?.message?.ifBlank { null } ?: "O servidor não respondeu como esperado. Tente novamente.", m?.error ?: "http")
    } catch (_: IOException) {
        throw AppError("Sem conexão com o servidor. Verifique sua internet e tente de novo.", "offline")
    } catch (_: kotlinx.serialization.SerializationException) {
        throw AppError("Recebemos uma resposta inesperada. Atualize o aplicativo.", "format")
    }
}

@Singleton
class AuthRepository @Inject constructor(private val net: Gateway, private val session: Session, private val db: AppDatabase) {
    val user = session.user

    private suspend fun start(r: AuthResult) {
        if (r.user.role == "admin") throw AppError("Use o painel administrativo para entrar com esta conta.")
        withContext(Dispatchers.IO) { db.clearAllTables() }
        session.start(r)
    }
    suspend fun login(email: String, password: String) = start(net.call { login(LoginBody(email, password)) })
    suspend fun register(b: RegisterBody) = start(net.call { register(b) })
    suspend fun registerPro(b: RegisterProBody) = start(net.call { registerPro(b) })
    suspend fun google(idToken: String) = start(net.call { google(GoogleBody(idToken, true)) })
    suspend fun forgot(email: String) = net.call { forgot(EmailBody(email)) }.message
    suspend fun reset(email: String, code: String, password: String) = net.call { reset(ResetBody(email, code, password)) }.message

    suspend fun refreshMe() = session.setUser(net.call { me() })
    suspend fun updateAccount(name: String, phone: String) = session.setUser(net.call { updateMe(AccountBody(name, phone)) })
    suspend fun setAvatar(fileId: String) = session.setUser(net.call { setAvatar(FileBody(fileId)) })
    suspend fun changePassword(current: String, new: String) {
        net.call { changePassword(PasswordBody(current, new)) }
        session.user.value?.let { session.setUser(it.copy(hasPassword = true)) }
    }
    suspend fun export() = net.call { export() }.toString()
    suspend fun logout() {
        runCatching { withTimeoutOrNull(5000) { net.call { logout() } } }
        endLocally()
    }
    suspend fun delete(password: String) { net.call { deleteMe(DeleteBody(password)) }; endLocally() }
    private suspend fun endLocally() { session.clear(); withContext(Dispatchers.IO) { db.clearAllTables() } }
}

/** Guarda listas no Room para que continuem visíveis sem conexão. */
@Singleton
class Cache @Inject constructor(private val dao: CacheDao, private val json: Json) {
    fun <T> observe(key: String, item: KSerializer<T>): Flow<List<T>?> =
        dao.observe(key).map { s -> s?.let { runCatching { json.decodeFromString(ListSerializer(item), it) }.getOrNull() } }
    suspend fun <T> put(key: String, item: KSerializer<T>, list: List<T>) = dao.put(CacheEntry(key, json.encodeToString(ListSerializer(item), list)))
}

data class SearchFilter(
    val query: String = "", val categoryId: Int? = null, val sort: String = "distance", val radiusKm: Double? = null,
    val minRating: Double? = null, val maxPriceCents: Int? = null, val availableOnly: Boolean = false,
) { val extraCount get() = listOf(radiusKm, minRating, maxPriceCents, availableOnly.takeIf { it }).count { it != null } }

@Singleton
class CatalogRepository @Inject constructor(private val net: Gateway, private val cache: Cache, private val session: Session) {
    val categories: Flow<List<Category>> = cache.observe("categories", Category.serializer()).map { it.orEmpty() }
    val nearby: Flow<List<Professional>?> = cache.observe("nearby", Professional.serializer())

    suspend fun refreshCategories() = cache.put("categories", Category.serializer(), net.call { categories() }.items)

    /** Profissionais em torno de um ponto. A distância exibida é sempre até o local escolhido pelo cliente. */
    suspend fun around(lat: Double, lng: Double, radiusKm: Double): List<Professional> {
        val items = net.call { professionals(lat = lat, lng = lng, radiusKm = radiusKm, limit = 60) }.items
        val from = session.place.value
        return items.map { p -> p.copy(distanceKm = from?.let { distanceKm(it.lat, it.lng, p.lat, p.lng) }) }.sortedBy { it.distanceKm ?: 0.0 }
    }
    suspend fun saveNearby(list: List<Professional>) = cache.put("nearby", Professional.serializer(), list)

    suspend fun search(f: SearchFilter, offset: Int): Items<Professional> {
        val at = session.place.value
        return net.call {
            professionals(f.query.ifBlank { null }, f.categoryId, at?.lat, at?.lng, f.radiusKm.takeIf { at != null }, f.minRating, f.maxPriceCents,
                true.takeIf { f.availableOnly }, f.sort, 30, offset)
        }
    }
    suspend fun professional(id: String): Professional {
        val at = session.place.value
        return net.call { professional(id, at?.lat, at?.lng) }
    }
    suspend fun reviews(id: String, offset: Int) = net.call { reviews(id, offset) }
    suspend fun myReviews() = net.call { myReviews() }.items
    suspend fun report(userId: String, reason: String, details: String) = net.call { report(ReportBody(userId, reason, details)) }.message
}

@Singleton
class RequestRepository @Inject constructor(private val net: Gateway, private val cache: Cache, private val dao: CacheDao) {
    val requests: Flow<List<ServiceRequest>?> = cache.observe("requests", ServiceRequest.serializer())

    suspend fun refresh() = cache.put("requests", ServiceRequest.serializer(), net.call { requests() }.items)
    suspend fun get(id: String) = net.call { request(id) }
    suspend fun create(b: NewRequestBody) = net.call { createRequest(b) }
    suspend fun quote(id: String, b: QuoteBody) = net.call { quote(id, b) }
    suspend fun action(id: String, action: String, quoteId: String? = null, reason: String = "") = net.call { action(id, ActionBody(action, quoteId, reason)) }
    suspend fun review(id: String, b: ReviewBody) = net.call { review(id, b) }

    fun messages(id: String) = dao.messages(id)
    suspend fun syncMessages(id: String) = save(net.call { messages(id, dao.lastMessage(id)) }.items)
    /** Busca de novo antes de gravar, para não pular mensagens recebidas no mesmo instante. */
    suspend fun send(id: String, body: String, fileId: String?) {
        net.call { send(id, MessageBody(body, fileId)) }
        runCatching { syncMessages(id) }
    }
    private suspend fun save(l: List<ChatMessage>) = dao.putMessages(l.map { MessageEntity(it.id, it.requestId, it.senderId, it.body, it.imageUrl, it.createdAt) })
}

@Singleton
class ProRepository @Inject constructor(private val net: Gateway, private val cache: Cache, private val session: Session) {
    val services: Flow<List<Service>?> = cache.observe("services", Service.serializer())
    private suspend fun save(i: Items<Service>) = cache.put("services", Service.serializer(), i.items)

    suspend fun dashboard() = net.call { dashboard() }
    suspend fun update(f: ProForm) = session.setUser(net.call { updatePro(f) })
    suspend fun setAvailable(v: Boolean) = session.setUser(net.call { availability(AvailabilityBody(v)) })
    suspend fun addPortfolio(ids: List<String>) = session.setUser(net.call { addPortfolio(FilesBody(ids)) })
    suspend fun removePortfolio(id: String) = session.setUser(net.call { removePortfolio(id) })
    suspend fun refreshServices() = save(net.call { services() })
    suspend fun saveService(id: String?, b: ServiceBody) = save(net.call { if (id == null) createService(b) else updateService(id, b) })
    suspend fun deleteService(id: String) = save(net.call { deleteService(id) })
}

@Singleton
class NotificationRepository @Inject constructor(private val net: Gateway, private val cache: Cache) {
    val items: Flow<List<AppNotification>?> = cache.observe("notifications", AppNotification.serializer())
    suspend fun refresh() = cache.put("notifications", AppNotification.serializer(), net.call { notifications() }.items)
    suspend fun older(before: Long) = net.call { notifications(before) }.items
    suspend fun unread() = net.call { unread() }.count
    suspend fun readAll() { net.call { readAll() } }
}

@Singleton
class PhotoUploader @Inject constructor(@ApplicationContext private val context: Context, private val net: Gateway) {
    /** Reduz e recomprime a foto. Isso também remove metadados, como a localização de onde ela foi tirada. */
    suspend fun upload(uri: Uri, kind: String): String {
        val bytes = withContext(Dispatchers.IO) {
            try {
                val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val scale = 1600f / maxOf(info.size.width, info.size.height)
                    if (scale < 1) d.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                }
                ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it); bitmap.recycle() }.toByteArray()
            } catch (_: Exception) {
                throw AppError("Não foi possível abrir uma das fotos. Escolha outra imagem.")
            }
        }
        val part = MultipartBody.Part.createFormData("file", "foto.jpg", bytes.toRequestBody("image/jpeg".toMediaType()))
        return net.call { upload(kind, part) }.id
    }
    suspend fun uploadAll(uris: List<Uri>, kind: String) = uris.map { upload(it, kind) }
}

@Singleton
class LocationRepository @Inject constructor(@ApplicationContext private val context: Context, private val session: Session) {
    val place = session.place
    suspend fun set(p: Place) = session.setPlace(p)

    fun hasPermission() = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    @SuppressLint("MissingPermission")
    suspend fun current(): Place {
        if (!hasPermission()) throw AppError("Permita o acesso à localização ou digite seu endereço.")
        val client = LocationServices.getFusedLocationProviderClient(context)
        val cancel = CancellationTokenSource()
        val loc = try {
            withTimeoutOrNull(12_000) { client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancel.token).await() } ?: client.lastLocation.await()
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null } finally { cancel.cancel() }
        loc ?: throw AppError("Não encontramos sua localização. Ative o GPS ou digite seu endereço.")
        return Place(loc.latitude, loc.longitude, label(reverse(loc.latitude, loc.longitude)) ?: "Minha localização")
    }

    /** Converte um endereço digitado em coordenadas. */
    suspend fun find(text: String): Place {
        val a = geocode { l, g -> if (Build.VERSION.SDK_INT >= 33) g.getFromLocationName("$text, Brasil", 1, l) else l(@Suppress("DEPRECATION") g.getFromLocationName("$text, Brasil", 1)) }
            ?: throw AppError("Endereço não encontrado. Confira a rua, a cidade e o estado.")
        return Place(a.latitude, a.longitude, label(a) ?: text)
    }
    suspend fun reverse(lat: Double, lng: Double): Address? =
        geocode { l, g -> if (Build.VERSION.SDK_INT >= 33) g.getFromLocation(lat, lng, 1, l) else l(@Suppress("DEPRECATION") g.getFromLocation(lat, lng, 1)) }

    private suspend fun geocode(run: ((List<Address>?) -> Unit, Geocoder) -> Unit): Address? = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) return@withContext null
        withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine { c ->
                val once: (List<Address>?) -> Unit = { if (c.isActive) c.resume(it?.firstOrNull()) }
                try { run(once, Geocoder(context, Locale("pt", "BR"))) } catch (_: Exception) { once(null) }
            }
        }
    }
    private fun label(a: Address?): String? {
        val city = a?.locality ?: a?.subAdminArea ?: return null
        val uf = stateCode(a?.adminArea)
        return if (uf == null) city else "$city, $uf"
    }
}

val STATES = listOf("AC", "AL", "AP", "AM", "BA", "CE", "DF", "ES", "GO", "MA", "MT", "MS", "MG", "PA", "PB", "PR", "PE", "PI", "RJ", "RN", "RS", "RO", "RR", "SC", "SP", "SE", "TO")
private val STATE_NAMES = listOf("Acre", "Alagoas", "Amapá", "Amazonas", "Bahia", "Ceará", "Distrito Federal", "Espírito Santo", "Goiás", "Maranhão", "Mato Grosso",
    "Mato Grosso do Sul", "Minas Gerais", "Pará", "Paraíba", "Paraná", "Pernambuco", "Piauí", "Rio de Janeiro", "Rio Grande do Norte", "Rio Grande do Sul",
    "Rondônia", "Roraima", "Santa Catarina", "São Paulo", "Sergipe", "Tocantins")

private fun plain(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase()
fun stateCode(name: String?): String? {
    if (name == null) return null
    if (name.uppercase() in STATES) return name.uppercase()
    val n = plain(name).removePrefix("state of ")
    return STATE_NAMES.indexOfFirst { plain(it) == n }.takeIf { it >= 0 }?.let { STATES[it] }
}

fun distanceKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
    val a = Math.pow(Math.sin(Math.toRadians(lat2 - lat1) / 2), 2.0) +
        Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.pow(Math.sin(Math.toRadians(lng2 - lng1) / 2), 2.0)
    return 12742 * Math.asin(Math.sqrt(minOf(1.0, a)))
}
