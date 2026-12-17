package br.com.chamaja.app.di

import android.content.Context
import androidx.room.Room
import br.com.chamaja.app.BuildConfig
import br.com.chamaja.app.data.*
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.create
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object Modules {
    @Provides @Singleton
    fun json() = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }

    @Provides @Singleton
    fun database(@ApplicationContext c: Context) =
        Room.databaseBuilder(c, AppDatabase::class.java, "cache.db").fallbackToDestructiveMigration(true).build()

    @Provides fun cacheDao(db: AppDatabase) = db.cache()

    @Provides @Singleton
    fun client(session: Session, json: Json): OkHttpClient {
        val base = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
        return base.newBuilder()
            .addInterceptor(SessionInterceptor(session))
            .authenticator(RefreshAuthenticator(session, json, base))
            .build()
    }

    @Provides @Singleton
    fun api(client: OkHttpClient, json: Json): Api = Retrofit.Builder()
        .baseUrl(BuildConfig.API_URL).client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType())).build().create()
}

/** Aponta para o servidor configurado e envia o token somente para ele. */
private class SessionInterceptor(private val session: Session) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        if (!session.ready.value) runBlocking { session.load() }
        val server = session.server.toHttpUrl()
        val default = BuildConfig.API_URL.toHttpUrl()
        val original = chain.request().url
        val url = if (original.host == default.host && original.port == default.port)
            original.newBuilder().scheme(server.scheme).host(server.host).port(server.port).build() else original
        val builder = chain.request().newBuilder().url(url)
        if (url.host == server.host && url.port == server.port) session.tokens?.let { builder.header("Authorization", "Bearer ${it.accessToken}") }
        return chain.proceed(builder.build())
    }
}

/** Renova a sessão uma única vez quando o token expira, mesmo com várias chamadas simultâneas. */
private class RefreshAuthenticator(private val session: Session, private val json: Json, private val client: OkHttpClient) : Authenticator {
    @Synchronized
    override fun authenticate(route: Route?, response: Response): Request? {
        val sent = response.request.header("Authorization")?.removePrefix("Bearer ") ?: return null
        if (response.priorResponse != null) return null
        val current = session.tokens ?: return null
        if (current.accessToken != sent) return response.request.newBuilder().header("Authorization", "Bearer ${current.accessToken}").build()
        val body = json.encodeToString(RefreshBody(current.refreshToken)).toRequestBody("application/json".toMediaType())
        val renewed = try {
            client.newCall(Request.Builder().url(session.absolute("/v1/auth/refresh")).post(body).build()).execute().use { r ->
                when {
                    r.isSuccessful -> json.decodeFromString<Tokens>(r.body!!.string())
                    r.code == 401 -> { runBlocking { session.clear() }; null }
                    else -> null
                }
            }
        } catch (_: java.io.IOException) { null } ?: return null
        runBlocking { session.saveTokens(renewed) }
        return response.request.newBuilder().header("Authorization", "Bearer ${renewed.accessToken}").build()
    }
}
