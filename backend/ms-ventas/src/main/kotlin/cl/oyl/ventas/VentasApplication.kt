package cl.oyl.ventas

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication(scanBasePackages = ["cl.oyl.ventas", "cl.oyl.common"])
class VentasApplication

fun main(args: Array<String>) {
    runApplication<VentasApplication>(*args)
}
