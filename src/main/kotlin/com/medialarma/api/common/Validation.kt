package com.medialarma.api.common

/** Acumula problemas de validación por campo para devolverlos todos juntos. */
class Validator {
    private val issues = mutableListOf<FieldIssue>()

    /** Registra un problema en [name] si [issue] no es nulo (nulo significa "campo válido"). */
    fun field(name: String, issue: String?) {
        if (issue != null) issues += FieldIssue(name, issue)
    }

    fun throwIfInvalid() {
        if (issues.isNotEmpty()) throw AppException.Validation(issues.toList())
    }
}

/** Ejecuta las comprobaciones de [block] y lanza VALIDATION_ERROR (400) si alguna falló. */
fun validateFields(block: Validator.() -> Unit) {
    val validator = Validator()
    validator.block()
    validator.throwIfInvalid()
}