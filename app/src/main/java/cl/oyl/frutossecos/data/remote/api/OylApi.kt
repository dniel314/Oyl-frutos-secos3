package cl.oyl.frutossecos.data.remote.api

import cl.oyl.frutossecos.data.remote.dto.ActiveRequestDto
import cl.oyl.frutossecos.data.remote.dto.AuthResponseDto
import cl.oyl.frutossecos.data.remote.dto.CartValidateRequestDto
import cl.oyl.frutossecos.data.remote.dto.CartValidateResponseDto
import cl.oyl.frutossecos.data.remote.dto.CategoryDto
import cl.oyl.frutossecos.data.remote.dto.CreateOrderRequestDto
import cl.oyl.frutossecos.data.remote.dto.FcmTokenRequestDto
import cl.oyl.frutossecos.data.remote.dto.HealthDto
import cl.oyl.frutossecos.data.remote.dto.LoginRequestDto
import cl.oyl.frutossecos.data.remote.dto.MovementRequestDto
import cl.oyl.frutossecos.data.remote.dto.MovementResponseDto
import cl.oyl.frutossecos.data.remote.dto.NotificationDto
import cl.oyl.frutossecos.data.remote.dto.OrderDto
import cl.oyl.frutossecos.data.remote.dto.ProductDto
import cl.oyl.frutossecos.data.remote.dto.ProductRequestDto
import cl.oyl.frutossecos.data.remote.dto.RegisterRequestDto
import cl.oyl.frutossecos.data.remote.dto.StatusRequestDto
import cl.oyl.frutossecos.data.remote.dto.StoreDto
import cl.oyl.frutossecos.data.remote.dto.UpdateProfileRequestDto
import cl.oyl.frutossecos.data.remote.dto.UserDto
import okhttp3.MultipartBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Contrato Retrofit único de la app. Base URL: `http://<host>:8080/api/v1/` (API Gateway).
 * El gateway enruta cada prefijo a su microservicio:
 *  - auth/, users/              → ms-usuarios
 *  - products/, categories/, stores/, inventory/ → ms-productos
 *  - cart/, orders/             → ms-ventas
 *  - notifications/, devices/   → ms-notificaciones
 * Las rutas que empiezan con "/" (actuator) se resuelven contra la raíz del gateway.
 */
interface OylApi {
    // ---------- Autenticación y perfil (ms-usuarios) ----------
    @POST("auth/register")
    suspend fun register(@Body body: RegisterRequestDto): Response<AuthResponseDto>

    @POST("auth/login")
    suspend fun login(@Body body: LoginRequestDto): Response<AuthResponseDto>

    @GET("users/me")
    suspend fun me(): Response<UserDto>

    @PUT("users/me")
    suspend fun updateMe(@Body body: UpdateProfileRequestDto): Response<UserDto>

    // ---------- Catálogo e inventario (ms-productos) ----------
    @GET("products")
    suspend fun products(
        @Query("category") categoryId: Long? = null,
        @Query("q") query: String? = null,
        @Query("active") active: Boolean? = null,
    ): Response<List<ProductDto>>

    @GET("products/{id}")
    suspend fun product(@Path("id") id: Long): Response<ProductDto>

    @GET("products/by-qr/{code}")
    suspend fun productByQr(@Path("code") code: String): Response<ProductDto>

    @POST("products")
    suspend fun createProduct(@Body body: ProductRequestDto): Response<ProductDto>

    @PUT("products/{id}")
    suspend fun updateProduct(@Path("id") id: Long, @Body body: ProductRequestDto): Response<ProductDto>

    @PATCH("products/{id}/active")
    suspend fun setProductActive(@Path("id") id: Long, @Body body: ActiveRequestDto): Response<ProductDto>

    @Multipart
    @POST("products/{id}/image")
    suspend fun uploadProductImage(@Path("id") id: Long, @Part file: MultipartBody.Part): Response<ProductDto>

    @GET("categories")
    suspend fun categories(): Response<List<CategoryDto>>

    @GET("stores")
    suspend fun stores(): Response<List<StoreDto>>

    @GET("inventory")
    suspend fun inventory(@Query("lowStock") lowStock: Boolean = false): Response<List<ProductDto>>

    @POST("inventory/movements")
    suspend fun postMovement(@Body body: MovementRequestDto): Response<MovementResponseDto>

    // ---------- Carrito y pedidos (ms-ventas) ----------
    @POST("cart/validate")
    suspend fun validateCart(@Body body: CartValidateRequestDto): Response<CartValidateResponseDto>

    @POST("orders")
    suspend fun createOrder(@Body body: CreateOrderRequestDto): Response<OrderDto>

    @GET("orders")
    suspend fun orders(@Query("status") status: String? = null): Response<List<OrderDto>>

    @GET("orders/{id}")
    suspend fun order(@Path("id") id: Long): Response<OrderDto>

    @PATCH("orders/{id}/status")
    suspend fun updateOrderStatus(@Path("id") id: Long, @Body body: StatusRequestDto): Response<OrderDto>

    // ---------- Avisos (ms-notificaciones) ----------
    @GET("notifications")
    suspend fun notifications(): Response<List<NotificationDto>>

    @POST("notifications/{id}/read")
    suspend fun markNotificationRead(@Path("id") id: Long): Response<Unit>

    @POST("notifications/read-all")
    suspend fun markAllNotificationsRead(): Response<Unit>

    @POST("devices/fcm-token")
    suspend fun registerDevice(@Body body: FcmTokenRequestDto): Response<Unit>

    // ---------- Diagnóstico ----------
    /** Salud del gateway (raíz del host, fuera de /api/v1). */
    @GET("/actuator/health")
    suspend fun gatewayHealth(): Response<HealthDto>
}
