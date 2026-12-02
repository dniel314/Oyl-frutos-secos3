package cl.oyl.productos

import cl.oyl.common.client.NotificationType
import cl.oyl.common.client.NotificationsClient
import cl.oyl.common.error.BadRequestException
import cl.oyl.common.security.OylSecurity
import jakarta.validation.Valid
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.web.SecurityFilterChain
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionalEventListener
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

@Configuration
class WebConfig(@Value("\${oyl.uploads-dir}") private val uploadsDir: String) : WebMvcConfigurer {
    @Bean
    fun filterChain(http: HttpSecurity, oyl: OylSecurity): SecurityFilterChain = oyl.build(http) {
        it.requestMatchers(HttpMethod.GET, "/api/v1/products/**", "/api/v1/categories/**", "/api/v1/stores/**", "/uploads/**").permitAll()
        it.requestMatchers("/api/v1/products/**", "/api/v1/inventory/**").hasRole("ADMINISTRADOR")
    }

    /** Sirve las fotos subidas en /uploads/... */
    override fun addResourceHandlers(registry: ResourceHandlerRegistry) {
        registry.addResourceHandler("/uploads/**").addResourceLocations(Path.of(uploadsDir).toAbsolutePath().toUri().toString() + "/")
    }
}

/** Aviso de stock bajo a los administradores, solo después del commit. */
@Component
class LowStockNotifier(private val notifications: NotificationsClient) {
    @TransactionalEventListener
    fun on(e: LowStockEvent) {
        notifications.toAdmins(NotificationType.STOCK_BAJO, "Stock bajo", "${e.name}: quedan ${e.stock} unidades", "admin/inventory", e.productId)
    }
}

@RestController
@RequestMapping("/api/v1")
class CatalogController(private val products: ProductService, private val stores: StoreRepository) {
    @GetMapping("/products")
    fun list(@RequestParam(required = false) category: Long?, @RequestParam(required = false) q: String?, @RequestParam(required = false) active: Boolean?) =
        products.search(category, q, active).map { it.toDto() }

    @GetMapping("/products/{id}") fun get(@PathVariable id: Long) = products.get(id).toDto()

    @GetMapping("/products/by-qr/{code}") fun byQr(@PathVariable code: String) = products.byQr(code).toDto()

    @GetMapping("/categories") fun categories() = products.categories().map { it.toDto() }

    @GetMapping("/stores") fun stores() = stores.findAllByOrderById().map { it.toDto() }
}

@RestController
@RequestMapping("/api/v1/products")
class AdminProductController(private val products: ProductService, @Value("\${oyl.uploads-dir}") private val uploadsDir: String) {
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    fun create(@Valid @RequestBody r: ProductRequest) = products.create(r).toDto()

    @PutMapping("/{id}") fun update(@PathVariable id: Long, @Valid @RequestBody r: ProductRequest) = products.update(id, r).toDto()

    @PatchMapping("/{id}/active") fun active(@PathVariable id: Long, @RequestBody r: ActiveRequest) = products.setActive(id, r.active).toDto()

    @PostMapping("/{id}/image")
    fun image(@PathVariable id: Long, @RequestParam("file") file: MultipartFile): ProductDto {
        products.get(id)
        val type = file.contentType ?: ""
        if (!type.startsWith("image/")) throw BadRequestException("INVALID_IMAGE", "El archivo debe ser una imagen")
        val dir = Path.of(uploadsDir).toAbsolutePath().also { Files.createDirectories(it) }
        val name = "product-$id-${UUID.randomUUID()}.${if (type.endsWith("png")) "png" else "jpg"}"
        file.inputStream.use { Files.copy(it, dir.resolve(name), StandardCopyOption.REPLACE_EXISTING) }
        return products.setImage(id, "/uploads/$name").toDto()
    }
}

@RestController
@RequestMapping("/api/v1/inventory")
class InventoryController(private val products: ProductService, private val stock: StockService) {
    @GetMapping fun list(@RequestParam(defaultValue = "false") lowStock: Boolean) = products.search(null, null, null, lowStock).map { it.toDto() }

    @PostMapping("/movements")
    fun movement(@Valid @RequestBody r: MovementRequest): ResponseEntity<MovementResponse> {
        val (m, duplicated) = stock.movement(r)
        return ResponseEntity.status(if (duplicated) HttpStatus.OK else HttpStatus.CREATED)
            .body(MovementResponse(m.localId, m.productId, m.type, m.quantity, m.resultingStock, duplicated))
    }
}

/** Contrato interno con ms-ventas (X-Internal-Token). */
@RestController
@RequestMapping("/internal/stock")
class InternalStockController(private val stock: StockService) {
    @PostMapping("/validate") fun validate(@Valid @RequestBody r: StockRequest) = stock.validate(r.items)

    @PostMapping("/reserve") fun reserve(@Valid @RequestBody r: StockRequest) = stock.reserve(r.items)

    @PostMapping("/release") @ResponseStatus(HttpStatus.NO_CONTENT)
    fun release(@Valid @RequestBody r: StockRequest) = stock.release(r.items)
}
