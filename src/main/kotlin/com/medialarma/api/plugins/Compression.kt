package com.medialarma.api.plugins

import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.compression.*

fun Application.configureCompression() {
    // gzip solo para respuestas de más de 1 KB (Caddy no vuelve a comprimir).
    install(Compression) {
        gzip {
            minimumSize(1024)
        }
    }
}