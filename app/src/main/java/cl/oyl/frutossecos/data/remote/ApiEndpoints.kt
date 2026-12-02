package cl.oyl.frutossecos.data.remote

import cl.oyl.frutossecos.BuildConfig

/** Un microservicio visto desde la app (todos se consumen a través del gateway). */
data class ServiceEndpoint(val name: String, val baseUrl: String)

/**
 * Dirección del backend, en un solo lugar.
 *
 * La app habla SOLO con el API Gateway (puerto 8080), que enruta a cada microservicio
 * registrado en Eureka. El host se configura sin tocar código:
 *  - Emulador: `10.0.2.2` (valor por defecto).
 *  - Teléfono físico por USB: `oylDevHost=localhost` en local.properties + `adb reverse tcp:8080 tcp:8080`.
 *  - Teléfono por WiFi: `oylDevHost=192.168.x.x` (IP LAN del computador con Docker).
 */
object ApiEndpoints {
    /** Base de Retrofit, por ejemplo `http://10.0.2.2:8080/api/v1/`. */
    val baseUrl: String get() = BuildConfig.API_BASE_URL

    /** Raíz del gateway (sin /api/v1/), usada para imágenes y diagnóstico. */
    val gatewayRoot: String get() = baseUrl.substringBefore("api/v1/")

    val gateway: ServiceEndpoint get() = ServiceEndpoint("api-gateway", gatewayRoot)

    /**
     * Convierte la ruta relativa de una imagen subida (`/uploads/x.jpg`) en URL absoluta del gateway.
     * Las URL absolutas o nulas se devuelven sin cambios.
     */
    fun absoluteImageUrl(url: String?): String? = when {
        url.isNullOrBlank() -> null
        url.startsWith("http://") || url.startsWith("https://") -> url
        else -> gatewayRoot.trimEnd('/') + "/" + url.trimStart('/')
    }
}
