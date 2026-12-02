package cl.oyl.frutossecos.core.di

import cl.oyl.frutossecos.BuildConfig
import cl.oyl.frutossecos.data.remote.ApiEndpoints
import cl.oyl.frutossecos.data.remote.ApiErrors
import cl.oyl.frutossecos.data.remote.api.OylApi
import cl.oyl.frutossecos.data.remote.interceptor.AuthInterceptor
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/**
 * Red: OkHttp (JWT + logs) → Retrofit (kotlinx.serialization) → [OylApi].
 * Toda la comunicación con el backend pasa por este único cliente y por el API Gateway.
 */
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides @Singleton
    fun provideJson(): Json = ApiErrors.json

    @Provides @Singleton
    fun provideOkHttp(auth: AuthInterceptor): OkHttpClient = buildOkHttp(auth, BuildConfig.DEBUG)

    @Provides @Singleton
    fun provideRetrofit(client: OkHttpClient, json: Json): Retrofit = buildRetrofit(ApiEndpoints.baseUrl, client, json)

    @Provides @Singleton
    fun provideOylApi(retrofit: Retrofit): OylApi = retrofit.create(OylApi::class.java)

    /** Expuesto para pruebas (MockWebServer) sin Hilt. */
    fun buildOkHttp(auth: AuthInterceptor, debug: Boolean): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(auth)
        .addInterceptor(HttpLoggingInterceptor().apply {
            // Nunca se registran cuerpos (contienen contraseñas/JWT); solo línea de petición y código.
            level = if (debug) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
            redactHeader("Authorization")
        })
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    fun buildRetrofit(baseUrl: String, client: OkHttpClient, json: Json): Retrofit = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
}
