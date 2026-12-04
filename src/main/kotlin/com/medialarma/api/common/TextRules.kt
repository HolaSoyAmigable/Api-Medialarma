package com.medialarma.api.common

/** Mensaje estándar para un texto con el carácter nulo. */
const val NUL_CHAR_ISSUE = "No puede contener el carácter nulo (U+0000)"

/**
 * PostgreSQL no admite U+0000 en columnas de texto: al intentar guardarlo (o buscarlo) lanza una excepción
 * que terminaría en un 500. Se rechaza antes, en la validación, para responder 400.
 */
fun String.hasNulChar(): Boolean = indexOf('\u0000') >= 0
