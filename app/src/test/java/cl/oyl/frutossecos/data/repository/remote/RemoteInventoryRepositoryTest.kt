package cl.oyl.frutossecos.data.repository.remote

import cl.oyl.frutossecos.data.remote.ApiException
import cl.oyl.frutossecos.data.remote.RemoteTestBase
import cl.oyl.frutossecos.data.repository.StockException
import cl.oyl.frutossecos.domain.model.MovementType
import cl.oyl.frutossecos.domain.model.SyncStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RemoteInventoryRepositoryTest : RemoteTestBase() {
    private fun repo() = RemoteInventoryRepository(db, api)
    private suspend fun stock(id: Long) = db.productDao().getById(id)!!.stock
    private fun movement(stock: Int, dup: Boolean = false) =
        enqueue(201, """{"localId":"x","productId":1,"type":"ENTRADA","quantity":1,"resultingStock":$stock,"duplicated":$dup}""")

    @Test fun movimiento_aceptado_queda_sincronizado_con_el_stock_oficial() = runTest {
        seed()
        val before = stock(1)
        movement(stock = 100)
        assertEquals(100, repo().adjust(1, MovementType.ENTRADA, 5))
        val body = take().bodyText
        assertTrue(body.contains("\"type\":\"ENTRADA\"") && body.contains("\"quantity\":5") && body.contains("\"localId\""))
        assertEquals(100, stock(1))
        assertTrue(before != 100)
        assertEquals(0, repo().observePendingMovements().first())
    }

    @Test fun sin_red_queda_en_cola_y_flush_lo_reenvia_con_el_mismo_localId() = runTest {
        seed()
        val before = stock(1)
        val r = repo()
        goOffline()
        assertEquals(before - 2, r.adjust(1, MovementType.SALIDA, 2))
        assertEquals(1, r.observePendingMovements().first())
        assertEquals(0, r.flush())

        startServerAgain()
        val queued = db.pendingStockMovementDao().getPending().single()
        val r2 = repo()
        movement(stock = before - 2, dup = true)
        assertEquals(1, r2.flush())
        assertTrue(take().bodyText.contains(queued.localId))
        assertEquals(SyncStatus.SINCRONIZADO, db.pendingStockMovementDao().observeAll().first().single().syncStatus)
    }

    @Test fun rechazo_del_servidor_revierte_el_stock_y_marca_error() = runTest {
        seed()
        val before = stock(1)
        error(409, "STOCK_INSUFICIENTE", "No hay stock suficiente")
        try { repo().adjust(1, MovementType.SALIDA, 1); fail() } catch (e: ApiException) { assertEquals(409, e.httpCode) }
        assertEquals(before, stock(1))
        assertEquals(SyncStatus.ERROR, db.pendingStockMovementDao().observeAll().first().single().syncStatus)
        assertEquals(0, repo().flush()) // los ERROR no se reintentan solos
    }

    @Test fun validaciones_locales() = runTest {
        seed()
        try { repo().adjust(1, MovementType.SALIDA, 100_000); fail() } catch (_: StockException) {}
        try { repo().adjust(1, MovementType.ENTRADA, 0); fail() } catch (_: IllegalArgumentException) {}
        try { repo().adjust(999, MovementType.ENTRADA, 1); fail() } catch (_: IllegalArgumentException) {}
        assertEquals(0, server.requestCount)
    }
}
