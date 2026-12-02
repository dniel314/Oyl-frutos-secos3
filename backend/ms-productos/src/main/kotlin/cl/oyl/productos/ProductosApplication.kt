package cl.oyl.productos

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication(scanBasePackages = ["cl.oyl.productos", "cl.oyl.common"])
class ProductosApplication

fun main(args: Array<String>) {
    runApplication<ProductosApplication>(*args)
}
