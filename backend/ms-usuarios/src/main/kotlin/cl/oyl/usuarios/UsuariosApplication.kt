package cl.oyl.usuarios

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication(scanBasePackages = ["cl.oyl.usuarios", "cl.oyl.common"])
class UsuariosApplication

fun main(args: Array<String>) {
    runApplication<UsuariosApplication>(*args)
}
