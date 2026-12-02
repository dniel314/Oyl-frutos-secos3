package cl.oyl.productos

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.LockModeType
import jakarta.persistence.ManyToOne
import java.time.Instant
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

enum class MovementType { ENTRADA, SALIDA }
enum class StoreType { TIENDA, RETIRO }

@Entity
class Category(var name: String, @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null)

@Entity
class Product(
    var name: String,
    @ManyToOne(fetch = FetchType.EAGER) @JoinColumn(name = "category_id") var category: Category,
    @Column(length = 1000) var description: String,
    var price: Long,
    var presentation: String,
    @Column(name = "weight_grams") var weightGrams: Int,
    var origin: String,
    @Column(name = "image_url") var imageUrl: String? = null,
    var stock: Int,
    @Column(name = "min_stock") var minStock: Int,
    var active: Boolean = true,
    @Column(name = "qr_code", unique = true) var qrCode: String? = null,
    @Column(name = "updated_at") var updatedAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
)

/** Movimiento de inventario. `localId` (UUID generado en la app) garantiza idempotencia ante reintentos. */
@Entity
class StockMovement(
    @Column(name = "local_id", unique = true, nullable = false) var localId: String,
    @Column(name = "product_id") var productId: Long,
    @Enumerated(EnumType.STRING) var type: MovementType,
    var quantity: Int,
    @Column(name = "resulting_stock") var resultingStock: Int,
    @Column(name = "created_at") var createdAt: Instant = Instant.now(),
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
)

@Entity
class Store(
    var name: String,
    var address: String,
    var lat: Double,
    var lng: Double,
    var hours: String,
    @Enumerated(EnumType.STRING) var type: StoreType,
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
)

interface CategoryRepository : JpaRepository<Category, Long> {
    fun findAllByOrderById(): List<Category>
}

interface ProductRepository : JpaRepository<Product, Long> {
    fun findByQrCodeIgnoreCase(code: String): Product?

    /** SELECT ... FOR UPDATE en orden de id: evita sobreventa e interbloqueos. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Product p where p.id in :ids order by p.id")
    fun lockAll(@Param("ids") ids: Collection<Long>): List<Product>
}

interface StockMovementRepository : JpaRepository<StockMovement, Long> {
    fun findByLocalId(localId: String): StockMovement?
}

interface StoreRepository : JpaRepository<Store, Long> {
    fun findAllByOrderById(): List<Store>
}
