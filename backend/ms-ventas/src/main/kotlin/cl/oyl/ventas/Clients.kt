package cl.oyl.ventas

import cl.oyl.common.client.InternalClientFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.body

/** ms-productos: valida, reserva y libera stock (cada operación es atómica en SU base). */
@Component
class ProductosClient(private val factory: InternalClientFactory, @Value("\${oyl.services.productos-url}") baseUrl: String) {
    private val client: RestClient by lazy { factory.create(baseUrl) }

    fun validate(lines: List<StockLine>): StockValidation = factory.call("de productos") {
        client.post().uri("/internal/stock/validate").body(StockRequest(lines)).retrieve().body<StockValidation>()!!
    }

    fun reserve(lines: List<StockLine>): List<PricedLine> = factory.call("de productos") {
        client.post().uri("/internal/stock/reserve").body(StockRequest(lines)).retrieve().body<List<PricedLine>>()!!
    }

    fun release(lines: List<StockLine>) {
        factory.call("de productos") { client.post().uri("/internal/stock/release").body(StockRequest(lines)).retrieve().toBodilessEntity() }
    }
}

/** ms-usuarios: nombre y dirección vigentes del cliente. */
@Component
class UsuariosClient(private val factory: InternalClientFactory, @Value("\${oyl.services.usuarios-url}") baseUrl: String) {
    private val client: RestClient by lazy { factory.create(baseUrl) }

    fun get(id: Long): UserInfo = factory.call("de usuarios") { client.get().uri("/internal/users/{id}", id).retrieve().body<UserInfo>()!! }
}
