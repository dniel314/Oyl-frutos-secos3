package cl.oyl.frutossecos.core.ui.components

import cl.oyl.frutossecos.R
import cl.oyl.frutossecos.data.remote.ApiException

/**
 * Traduce un fallo remoto a un mensaje de la UI:
 * solo NETWORK/TIMEOUT muestran "Sin conexión"; un error HTTP muestra el mensaje del servidor.
 */
fun ApiException.toUiMessage(): UiMessage =
    if (isConnectivity) UiMessage(R.string.error_no_connection) else UiMessage(R.string.msg_plain, userMessage)

/** Igual que [toUiMessage] para cualquier excepción (las desconocidas usan el texto genérico). */
fun Throwable.toUiMessage(): UiMessage = when (this) {
    is ApiException -> toUiMessage()
    else -> UiMessage(R.string.state_error_generic)
}
