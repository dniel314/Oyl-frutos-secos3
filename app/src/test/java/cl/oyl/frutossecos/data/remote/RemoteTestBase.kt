package cl.oyl.frutossecos.data.remote

import cl.oyl.frutossecos.core.di.NetworkModule
import cl.oyl.frutossecos.data.local.DbTestBase
import cl.oyl.frutossecos.data.remote.api.OylApi
import cl.oyl.frutossecos.data.remote.interceptor.AuthInterceptor
import cl.oyl.frutossecos.data.remote.interceptor.TokenHolder
import java.net.ConnectException
import java.util.concurrent.TimeUnit
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Before

/**
 * Base de pruebas de la capa remota: Retrofit + OkHttp REALES (los mismos que arma Hilt)
 * contra un MockWebServer que imita al API Gateway, y Room en memoria como caché.
 */
abstract class RemoteTestBase : DbTestBase() {
    protected val server = MockWebServer()
    protected val tokens = TokenHolder()
    protected lateinit var api: OylApi

    @Before
    fun startServer() {
        server.start()
        val client = NetworkModule.buildOkHttp(AuthInterceptor(tokens), debug = true).newBuilder()
            .addInterceptor { chain -> if (offline) throw ConnectException("sin red (simulado)") else chain.proceed(chain.request()) }
            .readTimeout(1, TimeUnit.SECONDS).build()
        api = NetworkModule.buildRetrofit(server.url("/api/v1/").toString(), client, ApiErrors.json).create(OylApi::class.java)
    }

    @After
    fun stopServer() = server.close()

    protected fun json(code: Int, body: String) = MockResponse.Builder()
        .code(code).addHeader("Content-Type", "application/json").body(body).build()

    protected fun enqueue(code: Int, body: String = "") = server.enqueue(json(code, body))

    protected fun error(code: Int, errorCode: String, message: String, details: String = "null") =
        enqueue(code, """{"code":"$errorCode","message":"$message","details":$details}""")

    @Volatile protected var offline = false

    /** Simula "sin red" (OkHttp lanza ConnectException, igual que sin WiFi o con el backend apagado). */
    protected fun goOffline() { offline = true }
    protected fun startServerAgain() { offline = false }

    protected fun take(): RecordedRequest = server.takeRequest(2, TimeUnit.SECONDS)!!

    protected val RecordedRequest.bodyText: String get() = body?.utf8().orEmpty()
    protected val RecordedRequest.path: String get() = url.encodedPath + (url.encodedQuery?.let { "?$it" } ?: "")
}

/** JSON de ejemplo con la forma exacta que entrega el backend. */
object Fixtures {
    fun user(id: Long = 10, alias: String = "ana", role: String = "CLIENTE", address: String? = null) =
        """{"id":$id,"name":"Ana Pérez","alias":"$alias","email":"$alias@correo.cl","phone":"+56 9 1111 2222",""" +
            """"address":${address?.let { "\"$it\"" } ?: "null"},"avatarId":2,"role":"$role"}"""

    fun auth(id: Long = 10, alias: String = "ana", role: String = "CLIENTE") =
        """{"token":"jwt-$id","user":${user(id, alias, role)}}"""

    fun product(id: Long, stock: Int = 10, categoryId: Long = 1, image: String? = null, active: Boolean = true) =
        """{"id":$id,"name":"Producto $id","categoryId":$categoryId,"category":"Cat $categoryId","description":"d","price":${1000 * id},""" +
            """"presentation":"250 g","weightGrams":250,"origin":"Chile","imageUrl":${image?.let { "\"$it\"" } ?: "null"},""" +
            """"stock":$stock,"minStock":3,"active":$active,"qrCode":"OYL-P-${"%04d".format(id)}","updatedAt":"2026-12-01T10:00:00Z"}"""

    fun order(id: Long = 1, userId: Long = 10, status: String = "PENDIENTE_VALIDACION", productId: Long = 1, qty: Int = 2) =
        """{"id":$id,"number":"OYL-${"%06d".format(id)}","userId":$userId,"customerName":"Ana Pérez","status":"$status",""" +
            """"subtotal":${1000 * qty},"shipping":2500,"total":${1000 * qty + 2500},"deliveryMode":"RETIRO","deliveryAddress":null,""" +
            """"createdAt":"2026-12-02T15:00:00Z","items":[{"productId":$productId,"name":"Producto $productId","unitPrice":1000,"quantity":$qty}]}"""

    fun notification(id: Long, read: Boolean = false) =
        """{"id":$id,"type":"CAMBIO_ESTADO","title":"Aviso $id","message":"m","createdAt":"2026-12-02T15:00:00Z","read":$read,"targetRoute":"orders","targetId":1}"""
}
