package cl.oyl.frutossecos.data.remote.interceptor

import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.Interceptor
import okhttp3.Response

/** Guarda en memoria el JWT de la sesión activa (lo actualiza el repositorio de autenticación). */
@Singleton
class TokenHolder @Inject constructor() {
    @Volatile var token: String? = null
}

/**
 * Agrega `Authorization: Bearer <jwt>` a cada petición Retrofit cuando hay sesión.
 * No lo envía a /auth/ (endpoints públicos: un token vencido haría fallar el login)
 * ni cuando el token es de una sesión solo local.
 */
class AuthInterceptor @Inject constructor(private val tokenHolder: TokenHolder) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val token = tokenHolder.token
        val isPublic = request.url.encodedPath.contains("/auth/")
        if (token.isNullOrBlank() || token.startsWith(LOCAL_PREFIX) || isPublic) return chain.proceed(request)
        return chain.proceed(request.newBuilder().header("Authorization", "Bearer $token").build())
    }

    companion object { const val LOCAL_PREFIX = "local-" }
}
