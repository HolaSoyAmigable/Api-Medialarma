package com.medialarma.api.plugins

/**
 * Excepción que solo sirve para el log: su mensaje es el nombre del tipo original, nunca el mensaje original.
 *
 * Los mensajes de las excepciones pueden traer datos del usuario. Por ejemplo, PostgreSQL escribe en el suyo
 * «Key (email)=(oscar@example.com) already exists», y un error al guardar un medicamento podría arrastrar su nombre
 * o sus notas. Esos son datos de salud y no deben llegar a los logs.
 */
class RedactedException(typeName: String, cause: Throwable?) : RuntimeException(typeName, cause)

/**
 * Copia la cadena de causas conservando para cada una el tipo y la traza (las líneas «at ...»), pero sin el
 * mensaje. Sirve para registrar un error 500 con toda la información técnica y sin datos del usuario.
 * La cadena se limita a [maxDepth] eslabones, por si una excepción se tiene a sí misma como causa.
 */
fun Throwable.withoutMessages(maxDepth: Int = 10): Throwable {
    val chain = generateSequence(this) { current -> current.cause?.takeIf { it !== current } }
        .take(maxDepth)
        .toList()
    var redacted: Throwable? = null
    for (original in chain.asReversed()) {
        redacted = RedactedException(original.javaClass.name, redacted).also { it.stackTrace = original.stackTrace }
    }
    return checkNotNull(redacted)
}
