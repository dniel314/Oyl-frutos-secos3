package cl.oyl.ventas

import cl.oyl.common.security.CurrentUser
import cl.oyl.common.security.OylSecurity
import jakarta.validation.Valid
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.web.SecurityFilterChain
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@Configuration
class SecurityConfig {
    @Bean
    fun filterChain(http: HttpSecurity, oyl: OylSecurity): SecurityFilterChain = oyl.build(http) {
        it.requestMatchers(HttpMethod.PATCH, "/api/v1/orders/*/status").hasRole("ADMINISTRADOR")
        it.requestMatchers(HttpMethod.POST, "/api/v1/orders").hasRole("CLIENTE")
    }
}

@RestController
@RequestMapping("/api/v1")
class OrderController(private val orders: OrderService) {
    @PostMapping("/cart/validate")
    fun validate(@Valid @RequestBody r: CartValidateRequest) = orders.validate(r.items)

    @PostMapping("/orders") @ResponseStatus(HttpStatus.CREATED)
    fun create(@Valid @RequestBody r: CreateOrderRequest) = orders.place(CurrentUser.get(), r.items, r.deliveryMode).toDto()

    @GetMapping("/orders")
    fun list(@RequestParam(required = false) status: OrderStatus?) = orders.list(CurrentUser.get(), status).map { it.toDto() }

    @GetMapping("/orders/{id}") fun get(@PathVariable id: Long) = orders.get(CurrentUser.get(), id).toDto()

    @PatchMapping("/orders/{id}/status")
    fun status(@PathVariable id: Long, @RequestBody r: StatusRequest) = orders.changeStatus(id, r.status).toDto()
}
