package cl.oyl.notificaciones

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import java.util.concurrent.atomic.AtomicInteger
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.ContextConfiguration

/**
 * PostgreSQL 16 real embebido (sin Docker): una instancia por JVM y una base nueva por contexto Spring,
 * así Flyway aplica las mismas migraciones que en producción.
 */
object EmbeddedPg {
    private val counter = AtomicInteger()
    private val pg: EmbeddedPostgres by lazy {
        EmbeddedPostgres.builder().start().also { p -> Runtime.getRuntime().addShutdownHook(Thread { runCatching { p.close() } })}
    }

    fun freshDatabase(): String {
        val name = "oyl_test_${counter.incrementAndGet()}"
        pg.postgresDatabase.connection.use { c -> c.createStatement().use { it.execute("CREATE DATABASE \"$name\"") } }
        return "jdbc:postgresql://localhost:${pg.port}/$name"
    }
}

class EmbeddedPgInitializer : ApplicationContextInitializer<ConfigurableApplicationContext> {
    override fun initialize(context: ConfigurableApplicationContext) {
        val props = context.environment.systemProperties
        props["spring.datasource.url"] = EmbeddedPg.freshDatabase()
        props["spring.datasource.username"] = "postgres"
        props["spring.datasource.password"] = "postgres"
    }
}

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ContextConfiguration(initializers = [EmbeddedPgInitializer::class])
annotation class PostgresTest
