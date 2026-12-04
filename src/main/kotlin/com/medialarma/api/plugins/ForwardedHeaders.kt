package com.medialarma.api.plugins

import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders

/**
 * Detrás de Caddy, toda petición llega a la API desde la IP del proxy. XForwardedHeaders es el plugin de Ktor
 * que lee X-Forwarded-For y hace que call.request.origin.remoteAddress devuelva la IP real del cliente; sin él,
 * el límite de 10 peticiones por minuto de las rutas de autenticación sería uno solo ...
 * Debe instalarse antes de RateLimit, que es quien usa esa dirección como clave.
 *
 * Supuesto de confianza: el puerto de la API no se publica fuera de la red de Docker y Caddy es el único que le
 * habla. Caddy sobrescribe el X-Forwarded-For que mande un cliente que no sea un proxy de confianza (comportamiento
 * por defecto desde Caddy 2.5; no se debe configurar trusted_proxies), así que la API recibe un solo valor.
 *
 * useLastProxy toma el último valor de la lista, que es el que añadió el proxy más cercano (Caddy). El valor
 * por defecto de Ktor, useFirstProxy, toma el primero, que es justo el que un cliente podría falsear.
 */
fun Application.configureForwardedHeaders() {
    install(XForwardedHeaders) {
        useLastProxy()
    }
}
