package com.medialarma.api.common

import java.util.UUID

private val UUID_PATTERN =
    Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

/** UUID en su forma canónica (8-4-4-4-12), o null. UUID.fromString por sí solo acepta formas raras como "1-1-1-1-1". */
fun String.toUuidOrNull(): UUID? = if (UUID_PATTERN.matches(this)) UUID.fromString(this) else null