package cl.oyl.frutossecos.data.repository.remote

import androidx.room.withTransaction
import cl.oyl.frutossecos.data.local.OylDatabase
import cl.oyl.frutossecos.data.local.entity.CategoryEntity
import cl.oyl.frutossecos.data.local.mapper.toDomain
import cl.oyl.frutossecos.data.remote.ApiException
import cl.oyl.frutossecos.data.remote.api.OylApi
import cl.oyl.frutossecos.data.remote.apiCall
import cl.oyl.frutossecos.data.remote.dto.ActiveRequestDto
import cl.oyl.frutossecos.data.remote.dto.ProductDto
import cl.oyl.frutossecos.data.remote.dto.ProductRequestDto
import cl.oyl.frutossecos.data.repository.ProductDraft
import cl.oyl.frutossecos.data.repository.ProductRepository
import cl.oyl.frutossecos.data.repository.StoreRepository
import cl.oyl.frutossecos.domain.logic.QrParser
import cl.oyl.frutossecos.domain.model.Category
import cl.oyl.frutossecos.domain.model.Product
import cl.oyl.frutossecos.domain.model.Store
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody

/**
 * Catálogo: ms-productos es la fuente oficial; Room es la caché que observan las pantallas.
 * - [refresh] reemplaza la caché con lo que tiene el servidor (categorías + productos).
 * - Altas, ediciones y activación (admin) requieren el backend; si falla se lanza [ApiException]
 *   y la UI muestra el mensaje real. La caché solo cambia con la respuesta del servidor.
 */
@Singleton
class RemoteProductRepository @Inject constructor(
    private val db: OylDatabase,
    private val api: OylApi,
) : ProductRepository {
    private val dao = db.productDao()
    private val mutex = Mutex()

    override fun observeCatalog(query: String, categoryId: Long?, onlyActive: Boolean): Flow<List<Product>> =
        dao.observe(query.trim(), categoryId, onlyActive).map { l -> l.map { it.toDomain() } }

    override fun observeAll(): Flow<List<Product>> = dao.observeAll().map { l -> l.map { it.toDomain() } }
    override fun observeCategories(): Flow<List<Category>> = db.categoryDao().observeAll().map { l -> l.map { it.toDomain() } }
    override fun observeProduct(id: Long): Flow<Product?> = dao.observeById(id).map { it?.toDomain() }
    override fun observeLowStock(): Flow<List<Product>> = dao.observeLowStock().map { l -> l.map { it.toDomain() } }

    /** Busca por QR en el servidor (stock/precio al día); si falla usa la caché. 404 = no existe. */
    override suspend fun findByQr(raw: String): Product? {
        val code = QrParser.normalize(raw) ?: return null
        try {
            cache(listOf(apiCall { api.productByQr(code) }))
        } catch (e: ApiException) {
            if (e.httpCode == 404) return null
            // Sin red u otro fallo: se responde con la caché local (el escáner sigue funcionando).
        }
        return dao.findByQr(code)?.toDomain()
    }

    override suspend fun save(draft: ProductDraft): Long {
        val body = ProductRequestDto(
            name = draft.name.trim(), categoryId = draft.categoryId, description = draft.description.trim(),
            price = draft.price, presentation = draft.presentation.trim(), weightGrams = draft.weightGrams,
            origin = draft.origin.trim(), stock = draft.stock, minStock = draft.minStock, active = draft.active,
        )
        var saved = if (draft.id != null && draft.id > 0) apiCall { api.updateProduct(draft.id, body) }
        else apiCall { api.createProduct(body) }
        draft.imagePath?.let { path -> File(path).takeIf { it.exists() } }?.let { file ->
            val part = MultipartBody.Part.createFormData("file", file.name, file.asRequestBody("image/jpeg".toMediaType()))
            saved = apiCall { api.uploadProductImage(saved.id, part) }
        }
        cache(listOf(saved))
        return saved.id
    }

    override suspend fun setActive(id: Long, active: Boolean) {
        cache(listOf(apiCall { api.setProductActive(id, ActiveRequestDto(active)) }))
    }

    override suspend fun refresh() = mutex.withLock {
        val categories = apiCall { api.categories() }
        val products = apiCall { api.products() }
        db.withTransaction {
            db.categoryDao().upsertAll(categories.map { CategoryEntity(it.id, it.name) })
            dao.deleteNotIn(products.map { it.id })
            cacheInTx(products)
            db.categoryDao().deleteUnusedNotIn(categories.map { it.id })
        }
    }

    /** Actualiza/inserta productos en la caché (crea la categoría si aún no existe localmente). */
    internal suspend fun cache(items: List<ProductDto>) = db.withTransaction { cacheInTx(items) }

    private suspend fun cacheInTx(items: List<ProductDto>) {
        val now = System.currentTimeMillis()
        items.distinctBy { it.categoryId }.forEach { p ->
            if (db.categoryDao().getById(p.categoryId) == null) {
                db.categoryDao().upsertAll(listOf(CategoryEntity(p.categoryId, p.category ?: "Categoría ${p.categoryId}")))
            }
        }
        dao.upsertAll(items.map { it.toEntity(dao.getById(it.id), now) })
    }
}

/** Tiendas y puntos de retiro (ms-productos /stores). */
@Singleton
class RemoteStoreRepository @Inject constructor(
    private val db: OylDatabase,
    private val api: OylApi,
) : StoreRepository {
    override fun observeStores(): Flow<List<Store>> = db.storeDao().observeAll().map { l -> l.map { it.toDomain() } }

    override suspend fun refresh() {
        val stores = apiCall { api.stores() }
        db.withTransaction {
            db.storeDao().deleteNotIn(stores.map { it.id })
            db.storeDao().upsertAll(stores.map { it.toEntity() })
        }
    }
}
