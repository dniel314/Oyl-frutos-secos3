package cl.oyl.eureka

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@SpringBootTest
@AutoConfigureMockMvc
class EurekaServerApplicationTest(@Autowired private val mvc: MockMvc) {
    @Test
    fun `arranca y responde health y el registro de apps`() {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk)
        mvc.perform(get("/")).andExpect(status().isOk)
    }
}
