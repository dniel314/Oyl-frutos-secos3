package cl.oyl.notificaciones

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication(scanBasePackages = ["cl.oyl.notificaciones", "cl.oyl.common"])
class NotificacionesApplication

fun main(args: Array<String>) {
    runApplication<NotificacionesApplication>(*args)
}
