package cl.oyl.frutossecos.data.repository.remote

import androidx.room.withTransaction
import cl.oyl.frutossecos.core.util.PasswordHasher
import cl.oyl.frutossecos.data.local.OylDatabase
import cl.oyl.frutossecos.data.local.entity.SessionEntity
import cl.oyl.frutossecos.data.local.mapper.toDomain
import cl.oyl.frutossecos.data.remote.ApiException
import cl.oyl.frutossecos.data.remote.api.OylApi
import cl.oyl.frutossecos.data.remote.apiCall
import cl.oyl.frutossecos.data.remote.dto.AuthResponseDto
import cl.oyl.frutossecos.data.remote.dto.LoginRequestDto
import cl.oyl.frutossecos.data.remote.dto.RegisterRequestDto
import cl.oyl.frutossecos.data.remote.interceptor.TokenHolder
import cl.oyl.frutossecos.data.repository.AuthError
import cl.oyl.frutossecos.data.repository.AuthException
import cl.oyl.frutossecos.data.repository.AuthRepository
import cl.oyl.frutossecos.domain.logic.RegisterForm
import cl.oyl.frutossecos.domain.model.Role
import cl.oyl.frutossecos.domain.model.Session
import cl.oyl.frutossecos.domain.model.User
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Autenticación contra ms-usuarios (POST /auth/register y /auth/login vía gateway).
 *
 * - Registro: SIEMPRE requiere el backend. Sin servidor no se crea una cuenta local.
 * - Login: se valida contra el backend; el JWT y el usuario se guardan en Room.
 * - Sin red (solo NETWORK/TIMEOUT): se permite entrar offline únicamente con una cuenta
 *   que ya inició sesión antes contra el servidor (`backendSynced = true`) y con la misma clave.
 * - Errores HTTP: se muestran con el mensaje real del servidor, nunca como "Sin conexión".
 */
@Singleton
class RemoteAuthRepository @Inject constructor(
    private val db: OylDatabase,
    private val api: OylApi,
    private val tokenHolder: TokenHolder,
) : AuthRepository {
    private val sessionDao = db.sessionDao()
    private val userDao = db.userDao()

    override val session: Flow<Session?> = sessionDao.observe().map { e ->
        tokenHolder.token = e?.token
        e?.let { Session(it.userId, it.role, it.token, it.loggedAt) }
    }

    override suspend fun currentSession(): Session? = sessionDao.get()?.let { s ->
        tokenHolder.token = s.token
        Session(s.userId, s.role, s.token, s.loggedAt)
    }

    override suspend fun register(form: RegisterForm, avatarId: Int?): User {
        val body = RegisterRequestDto(
            name = form.name.trim(), alias = form.alias.trim(), email = form.email.trim().lowercase(),
            password = form.password, phone = form.phone.trim(), address = form.address.trim().ifBlank { null },
            avatarId = avatarId,
        )
        val response = try {
            apiCall { api.register(body) }
        } catch (e: ApiException) {
            throw e.toAuthException()
        }
        return startSession(response, form.password)
    }

    override suspend fun login(login: String, password: String, role: Role): User {
        val response = try {
            apiCall { api.login(LoginRequestDto(login.trim(), password, role.name)) }
        } catch (e: ApiException) {
            if (e.isConnectivity) return offlineLogin(login, password, role)
            throw e.toAuthException()
        }
        if (response.user.role != role.name) throw AuthException(AuthError.INVALID_CREDENTIALS)
        return startSession(response, password)
    }

    override suspend fun logout() {
        tokenHolder.token = null
        sessionDao.clear()
    }

    private suspend fun startSession(response: AuthResponseDto, password: String): User {
        val hashed = withContext(Dispatchers.Default) { PasswordHasher.hash(password) }
        val entity = db.withTransaction {
            val user = db.cacheUser(response.user, hashed.hash to hashed.salt)
            sessionDao.save(SessionEntity(userId = user.id, role = user.role, token = response.token, loggedAt = System.currentTimeMillis()))
            user
        }
        tokenHolder.token = response.token
        return entity.toDomain()
    }

    /** Login sin red: solo cuentas ya validadas por el servidor y con la clave correcta. */
    private suspend fun offlineLogin(login: String, password: String, role: Role): User {
        val user = userDao.findForLogin(login.trim(), role)
        if (user == null || !user.backendSynced || user.passwordHash.isBlank()) throw AuthException(AuthError.CONNECTION)
        val ok = withContext(Dispatchers.Default) { PasswordHasher.verify(password, user.passwordHash, user.salt) }
        if (!ok) throw AuthException(AuthError.INVALID_CREDENTIALS)
        // Sesión sin JWT: se navega con la caché; al volver la red hay que entrar de nuevo para operar.
        sessionDao.save(SessionEntity(userId = user.id, role = user.role, token = null, loggedAt = System.currentTimeMillis()))
        tokenHolder.token = null
        return user.toDomain()
    }

    private fun ApiException.toAuthException(): AuthException = when {
        isConnectivity -> AuthException(AuthError.CONNECTION)
        code == "ALIAS_TAKEN" -> AuthException(AuthError.ALIAS_TAKEN, message)
        code == "EMAIL_TAKEN" -> AuthException(AuthError.EMAIL_TAKEN, message)
        code == "INVALID_CREDENTIALS" || httpCode == 401 -> AuthException(AuthError.INVALID_CREDENTIALS, message)
        httpCode == 400 -> AuthException(AuthError.VALIDATION, userMessage)
        else -> AuthException(AuthError.SERVER, userMessage)
    }
}
