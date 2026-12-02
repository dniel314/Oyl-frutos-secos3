package cl.oyl.common.client

import cl.oyl.common.error.ApiException
import cl.oyl.common.error.ErrorResponse
import cl.oyl.common.error.ServiceUnavailableException
import cl.oyl.common.security.INTERNAL_HEADER
import cl.oyl.common.security.InternalProperties
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.cloud.client.loadbalancer.LoadBalanced
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import tools.jackson.databind.json.JsonMapper

/**
 * Con `oyl.services.load-balanced=true` (por defecto) las URLs internas son nombres de Eureka
 * (`http://ms-productos`) y Spring Cloud LoadBalancer resuelve la instancia.
 */
@Configuration
class LoadBalancedClientConfig {
    @Bean
    @LoadBalanced
    @ConditionalOnProperty("oyl.services.load-balanced", havingValue = "true", matchIfMissing = true)
    fun loadBalancedRestClientBuilder(): RestClient.Builder = RestClient.builder()
}

/** Crea RestClients internos con el token compartido y traduce errores remotos a [ApiException]. */
@Component
class InternalClientFactory(
    private val builders: ObjectProvider<RestClient.Builder>,
    private val internal: InternalProperties,
    private val mapper: JsonMapper,
) {
    fun create(baseUrl: String, builder: RestClient.Builder? = null): RestClient =
        (builder ?: builders.getObject()).clone()
            .baseUrl(baseUrl)
            .defaultHeader(INTERNAL_HEADER, internal.token)
            .defaultStatusHandler({ it.isError }) { _, res ->
                val status = HttpStatus.resolve(res.statusCode.value()) ?: HttpStatus.BAD_GATEWAY
                val err = runCatching { mapper.readValue(res.body.readAllBytes(), ErrorResponse::class.java) }.getOrNull()
                throw ApiException(status, err?.code ?: "REMOTE_ERROR", err?.message ?: "Error en servicio interno", err?.details)
            }
            .build()

    /** Ejecuta la llamada; si el servicio no responde → 503 SERVICE_UNAVAILABLE con mensaje claro. */
    fun <T> call(service: String, block: () -> T): T = try {
        block()
    } catch (e: ApiException) {
        throw e
    } catch (e: ResourceAccessException) {
        throw ServiceUnavailableException(service)
    } catch (e: IllegalStateException) {
        // LoadBalancer sin instancias registradas en Eureka.
        throw ServiceUnavailableException(service)
    }
}
