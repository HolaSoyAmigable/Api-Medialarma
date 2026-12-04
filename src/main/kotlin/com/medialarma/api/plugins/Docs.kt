package com.medialarma.api.plugins

import io.ktor.server.plugins.swagger.swaggerUI
import io.ktor.server.routing.Route

/**
 * Sirve la documentación interactiva (Swagger UI) en /docs, fuera de /api/v1 y sin autenticación.
 *
 * Swagger UI es una página web que lee un archivo OpenAPI (aquí, openapi/documentation.yaml en resources) y lo
 * muestra como una lista de endpoints que se pueden probar desde el navegador. Ktor entrega:
 *  - /docs                    la página (el HTML se genera en el servidor);
 *  - /docs/documentation.yaml el contrato tal cual está en el archivo.
 * Los archivos de la interfaz (JavaScript y CSS de Swagger UI) los descarga el navegador desde unpkg.com, así que
 * el servidor no carga con ellos; solo hace falta que quien lee la documentación tenga internet.
 */
fun Route.docsRoutes() {
    swaggerUI(path = "docs", swaggerFile = "openapi/documentation.yaml")
}
