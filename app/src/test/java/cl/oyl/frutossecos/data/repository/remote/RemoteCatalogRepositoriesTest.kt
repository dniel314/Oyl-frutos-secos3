package cl.oyl.frutossecos.data.repository.remote

import cl.oyl.frutossecos.data.local.entity.CartItemEntity
import cl.oyl.frutossecos.data.remote.ApiException
import cl.oyl.frutossecos.data.remote.ApiEndpoints
import cl.oyl.frutossecos.data.remote.Fixtures
import cl.oyl.frutossecos.data.remote.RemoteTestBase
import cl.oyl.frutossecos.data.repository.ProductDraft
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RemoteCatalogRepositoriesTest : RemoteTestBase() {
    private fun repo() = RemoteProductRepository(db, api)
    private val draft = ProductDraft(null, " Maní ", 1, "Tostado", 1990, "500 g", 500, "Chile", null, 20, 5)

    @Test fun refresh_reemplaza_la_cache_con_el_catalogo_del_servidor() = runTest {
        seed() // 11 productos y 3 categorías locales de ejemplo
        enqueue(200, """[{"id":1,"name":"Frutos secos"},{"id":9,"name":"Nueva"}]""")
        enqueue(200, "[${Fixtures.product(1, image = "/uploads/p1.jpg")},${Fixtures.product(50, categoryId = 9)},${Fixtures.product(51, categoryId = 12)}]")
        val r = repo()
        r.refresh()
        assertEquals("/api/v1/categories", take().path)
        assertEquals("/api/v1/products", take().path)
        val all = r.observeAll().first()
        assertEquals(listOf(1L, 50L, 51L), all.map { it.id }.sorted())
        assertEquals(ApiEndpoints.gatewayRoot + "uploads/p1.jpg", all.first { it.id == 1L }.imageUrl)
        assertEquals(setOf(1L, 9L, 12L), r.observeCategories().first().map { it.id }.toSet())
        assertEquals("Cat 12", db.categoryDao().getById(12)?.name)
        assertEquals(3, r.observeCatalog("producto", null, true).first().size)
        assertNotNull(r.observeProduct(50).first())
        assertTrue(r.observeLowStock().first().isEmpty())
    }

    @Test fun refresh_sin_red_conserva_la_cache_y_lanza_error_de_conexion() = runTest {
        seed()
        goOffline()
        try { repo().refresh(); fail() } catch (e: ApiException) { assertTrue(e.isConnectivity) }
        assertEquals(11, db.productDao().count())
    }

    @Test fun qr_consulta_al_servidor_y_usa_cache_si_falla() = runTest {
        seed()
        val r = repo()
        assertNull(r.findByQr("basura"))
        enqueue(200, Fixtures.product(1, stock = 77))
        assertEquals(77, r.findByQr("OYL-P-0001")?.stock)
        assertEquals("/api/v1/products/by-qr/OYL-P-0001", take().path)
        error(404, "NOT_FOUND", "Producto no encontrado")
        assertNull(r.findByQr("OYL-P-0002"))
        error(500, "INTERNAL_ERROR", "x")
        assertEquals(77, r.findByQr("OYL-P-0001")?.stock)
        goOffline()
        assertEquals(77, r.findByQr("OYL-P-0001")?.stock)
    }

    @Test fun crear_editar_subir_foto_y_activar_van_al_backend() = runTest {
        seed()
        val r = repo()
        enqueue(201, Fixtures.product(60))
        assertEquals(60L, r.save(draft))
        val create = take()
        assertEquals("POST", create.method)
        assertTrue(create.bodyText.contains("\"name\":\"Maní\""))

        val photo = File.createTempFile("foto", ".jpg").apply { writeText("img") }
        enqueue(200, Fixtures.product(60))
        enqueue(200, Fixtures.product(60, image = "/uploads/p60.jpg"))
        r.save(draft.copy(id = 60, imagePath = photo.absolutePath))
        assertEquals("PUT", take().method)
        val upload = take()
        assertEquals("/api/v1/products/60/image", upload.path)
        assertTrue(upload.headers["Content-Type"]!!.startsWith("multipart/form-data"))
        assertTrue(db.productDao().getById(60)!!.imageUrl!!.endsWith("/uploads/p60.jpg"))

        enqueue(200, Fixtures.product(60, active = false))
        r.setActive(60, false)
        assertTrue(take().bodyText.contains("\"active\":false"))
        assertEquals(false, db.productDao().getById(60)!!.active)
    }

    @Test fun guardar_con_error_del_servidor_no_toca_la_cache() = runTest {
        seed()
        error(400, "VALIDATION_ERROR", "Datos inválidos", """{"price":"El precio debe ser mayor que 0"}""")
        try { repo().save(draft.copy(id = 1, price = 0)); fail() } catch (e: ApiException) {
            assertEquals("El precio debe ser mayor que 0", e.userMessage)
        }
        assertEquals(11, db.productDao().count())
    }

    @Test fun productos_eliminados_del_servidor_salen_del_carrito() = runTest {
        seed()
        val client = newClient("ana")
        db.cartDao().upsert(CartItemEntity(client, 2, 1))
        enqueue(200, """[{"id":1,"name":"Frutos secos"}]""")
        enqueue(200, "[${Fixtures.product(1)}]")
        repo().refresh()
        assertTrue(db.cartDao().getLines(client).isEmpty())
    }

    @Test fun tiendas_se_sincronizan() = runTest {
        seed()
        val stores = RemoteStoreRepository(db, api)
        enqueue(200, """[{"id":7,"name":"Centro","address":"Av 1","lat":-33.4,"lng":-70.6,"hours":"9-18","type":"RETIRO"},
            {"id":8,"name":"Rara","address":"Av 2","lat":0,"lng":0,"hours":"-","type":"DESCONOCIDO"}]""")
        stores.refresh()
        val list = stores.observeStores().first()
        assertEquals(listOf(7L, 8L), list.map { it.id })
        assertEquals("RETIRO", list[0].type.name)
        assertEquals("TIENDA", list[1].type.name)
    }
}
