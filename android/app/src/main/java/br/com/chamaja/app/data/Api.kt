package br.com.chamaja.app.data

import kotlinx.serialization.json.JsonElement
import okhttp3.MultipartBody
import retrofit2.Response
import retrofit2.http.*

interface Api {
    @POST("v1/auth/login") suspend fun login(@Body b: LoginBody): AuthResult
    @POST("v1/auth/register") suspend fun register(@Body b: RegisterBody): AuthResult
    @POST("v1/auth/register/professional") suspend fun registerPro(@Body b: RegisterProBody): AuthResult
    @POST("v1/auth/google") suspend fun google(@Body b: GoogleBody): AuthResult
    @POST("v1/auth/forgot-password") suspend fun forgot(@Body b: EmailBody): Message0
    @POST("v1/auth/reset-password") suspend fun reset(@Body b: ResetBody): Message0
    @POST("v1/auth/logout") suspend fun logout(): Response<Unit>

    @GET("v1/me") suspend fun me(): User
    @PATCH("v1/me") suspend fun updateMe(@Body b: AccountBody): User
    @PUT("v1/me/avatar") suspend fun setAvatar(@Body b: FileBody): User
    @PUT("v1/me/password") suspend fun changePassword(@Body b: PasswordBody): Response<Unit>
    @GET("v1/me/export") suspend fun export(): JsonElement
    @HTTP(method = "DELETE", path = "v1/me", hasBody = true) suspend fun deleteMe(@Body b: DeleteBody): Response<Unit>
    @PUT("v1/me/device") suspend fun device(@Body b: DeviceBody): Response<Unit>
    @GET("v1/me/reviews") suspend fun myReviews(): Items<Review>

    @GET("v1/notifications") suspend fun notifications(@Query("before") before: Long? = null): Items<AppNotification>
    @GET("v1/notifications/unread-count") suspend fun unread(): Count
    @POST("v1/notifications/read") suspend fun readAll(): Response<Unit>

    @PUT("v1/me/professional") suspend fun updatePro(@Body b: ProForm): User
    @PUT("v1/me/professional/availability") suspend fun availability(@Body b: AvailabilityBody): User
    @GET("v1/me/professional/dashboard") suspend fun dashboard(): Dashboard
    @POST("v1/me/professional/portfolio") suspend fun addPortfolio(@Body b: FilesBody): User
    @DELETE("v1/me/professional/portfolio/{id}") suspend fun removePortfolio(@Path("id") id: String): User
    @GET("v1/me/services") suspend fun services(): Items<Service>
    @POST("v1/me/services") suspend fun createService(@Body b: ServiceBody): Items<Service>
    @PUT("v1/me/services/{id}") suspend fun updateService(@Path("id") id: String, @Body b: ServiceBody): Items<Service>
    @DELETE("v1/me/services/{id}") suspend fun deleteService(@Path("id") id: String): Items<Service>

    @GET("v1/categories") suspend fun categories(): Items<Category>
    @GET("v1/professionals") suspend fun professionals(
        @Query("q") q: String? = null, @Query("categoryId") categoryId: Int? = null, @Query("lat") lat: Double? = null, @Query("lng") lng: Double? = null,
        @Query("radiusKm") radiusKm: Double? = null, @Query("minRating") minRating: Double? = null, @Query("maxPriceCents") maxPriceCents: Int? = null,
        @Query("available") available: Boolean? = null, @Query("sort") sort: String = "distance", @Query("limit") limit: Int = 30, @Query("offset") offset: Int = 0,
    ): Items<Professional>
    @GET("v1/professionals/{id}") suspend fun professional(@Path("id") id: String, @Query("lat") lat: Double?, @Query("lng") lng: Double?): Professional
    @GET("v1/professionals/{id}/reviews") suspend fun reviews(@Path("id") id: String, @Query("offset") offset: Int): Items<Review>
    @POST("v1/reports") suspend fun report(@Body b: ReportBody): Message0

    @GET("v1/requests") suspend fun requests(): Items<ServiceRequest>
    @GET("v1/requests/{id}") suspend fun request(@Path("id") id: String): ServiceRequest
    @POST("v1/requests") suspend fun createRequest(@Body b: NewRequestBody): ServiceRequest
    @POST("v1/requests/{id}/quotes") suspend fun quote(@Path("id") id: String, @Body b: QuoteBody): ServiceRequest
    @POST("v1/requests/{id}/actions") suspend fun action(@Path("id") id: String, @Body b: ActionBody): ServiceRequest
    @POST("v1/requests/{id}/review") suspend fun review(@Path("id") id: String, @Body b: ReviewBody): ServiceRequest
    @GET("v1/requests/{id}/messages") suspend fun messages(@Path("id") id: String, @Query("after") after: Long): Items<ChatMessage>
    @POST("v1/requests/{id}/messages") suspend fun send(@Path("id") id: String, @Body b: MessageBody): ChatMessage

    @Multipart @POST("files") suspend fun upload(@Query("kind") kind: String, @Part file: MultipartBody.Part): Photo
}
