package cl.oyl.usuarios

import cl.oyl.common.security.Role
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size

/** Mismas reglas que `Validators` de la app (alias, correo, clave con letra y número, teléfono de 9 dígitos). */
data class RegisterRequest(
    @field:NotBlank(message = "El nombre es obligatorio") @field:Size(min = 2, max = 60, message = "El nombre debe tener entre 2 y 60 caracteres")
    val name: String,
    @field:Pattern(regexp = ALIAS_REGEX, message = "El alias debe tener 3 a 20 caracteres: letras, números, punto, guion o guion bajo")
    val alias: String,
    @field:NotBlank(message = "El correo es obligatorio") @field:Email(message = "El correo no es válido")
    val email: String,
    @field:Size(min = 8, max = 64, message = "La contraseña debe tener entre 8 y 64 caracteres")
    @field:Pattern(regexp = PASSWORD_REGEX, message = "La contraseña debe incluir al menos una letra y un número")
    val password: String,
    @field:Pattern(regexp = PHONE_REGEX, message = "El teléfono debe tener 9 dígitos (ej: +56 9 1234 5678)")
    val phone: String,
    val address: String? = null,
    val avatarId: Int? = null,
)

data class LoginRequest(
    @field:NotBlank(message = "Ingresa tu alias o correo") val login: String,
    @field:NotBlank(message = "Ingresa tu contraseña") val password: String,
    val role: Role = Role.CLIENTE,
)

data class UpdateProfileRequest(
    @field:NotBlank(message = "El nombre es obligatorio") @field:Size(min = 2, max = 60) val name: String,
    @field:Pattern(regexp = PHONE_REGEX, message = "El teléfono debe tener 9 dígitos (ej: +56 9 1234 5678)") val phone: String,
    val address: String? = null,
    val avatarId: Int? = null,
)

data class UserDto(
    val id: Long, val name: String, val alias: String, val email: String, val phone: String,
    val address: String?, val avatarId: Int?, val role: Role,
)

data class AuthResponse(val token: String, val user: UserDto)

fun UserAccount.toDto() = UserDto(id!!, name, alias, email, phone, address, avatarId, role)

const val ALIAS_REGEX = "^[A-Za-z0-9._-]{3,20}$"
const val PASSWORD_REGEX = "^(?=.*[A-Za-zÁÉÍÓÚáéíóúÑñ])(?=.*\\d).*$"
/** Acepta 912345678, +56912345678, +56 9 1234 5678, 9-1234-5678... */
const val PHONE_REGEX = "^\\s*(\\+?56)?[\\s-]*9[\\s-]*\\d{4}[\\s-]*\\d{4}\\s*$"

/** Normaliza a "+56 9 XXXX XXXX". */
fun normalizePhone(raw: String): String {
    val d = raw.filter(Char::isDigit).removePrefix("56")
    return "+56 ${d[0]} ${d.substring(1, 5)} ${d.substring(5)}"
}
