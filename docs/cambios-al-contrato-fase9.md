# Cambios propuestos al contrato (Fase 9)

Texto exacto para pegar en `documentación_técnica_api_rest_medialarma.md`. Cada cambio indica la sección.

## 6.8. Cabeceras de respuesta (reemplazar el párrafo)

Todas las respuestas incluyen `X-Request-Id`, `Cache-Control: no-store` (los datos son privados) y `X-Content-Type-Options: nosniff`. Las respuestas de `/auth/*` y de las rutas protegidas que el límite de peticiones deja pasar incluyen además `X-RateLimit-Limit`, `X-RateLimit-Remaining` y `X-RateLimit-Reset`; una respuesta `429 RATE_LIMITED` incluye `Retry-After` (segundos).

> Nota: verificar contra el comportamiento real antes de pegar; en la prueba manual de la Fase 8 solo se observaron las cabeceras `X-RateLimit-*` en `/auth/*`.

## 8. Seguridad (fila «Abuso», añadir al final)

El proxy rechaza con 413 los cuerpos mayores de 64 KB.

## 8. Seguridad (fila «Infraestructura», reemplazar «contenedor sin privilegios de administrador»)

contenedor de la API con usuario sin privilegios (uid 10001), sin capacidades de Linux adicionales y con `no-new-privileges`

## 10.2. Imagen de la API (reemplazar el Dockerfile)

```dockerfile
FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 --no-create-home --shell /usr/sbin/nologin app
WORKDIR /app
COPY --chown=app:app build/libs/*-all.jar app.jar
ENV JAVA_OPTS="-XX:+UseSerialGC -Xms96m -Xmx320m -XX:MaxMetaspaceSize=128m -XX:+ExitOnOutOfMemoryError"
USER app
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=5s --start-period=40s --start-interval=3s --retries=3 \
  CMD curl -fsS http://127.0.0.1:8080/api/v1/health || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
```

Añadir debajo: «Un archivo `.dockerignore` excluye todo salvo el JAR, de modo que el contexto de construcción nunca incluye `.env` ni respaldos.»

## 10.3. Orquestación (docker-compose.yml)

Reemplazar el ejemplo por el archivo `docker-compose.yml` de la raíz del proyecto. Diferencias respecto al ejemplo anterior:

- `api`: variable `APP_ENV: production`; `mem_limit: 640m` (antes 512m: con `-Xmx320m` más el metaspace y los hilos, 512 MB dejaba poco margen); `cap_drop: [ALL]`; `security_opt: no-new-privileges`.
- Los tres servicios: rotación de logs (`json-file`, `max-size: 10m`, `max-file: 3`) y `no-new-privileges`.
- `db`: el healthcheck indica la base (`pg_isready -U medialarma -d medialarma`).
- `caddy`: `depends_on` la API con `condition: service_healthy`; variable `DOMAIN`; volumen `caddy_config`.
- Las contraseñas y el secreto usan `${VARIABLE:?mensaje}`: Compose se niega a arrancar si faltan en el `.env`.

Ajustar también el texto de la sección 9.2 («Contenedores»): API 640 MB, base de datos 384 MB, proxy 64 MB.

## 10.4. Proxy inverso (Caddyfile) (reemplazar el ejemplo)

```caddy
{$DOMAIN} {
	request_body {
		max_size 64KB
	}
	reverse_proxy api:8080
}
```

Texto: «El dominio llega por la variable `DOMAIN` del `.env` (en la prueba local, `localhost`, con certificado interno de Caddy). `request_body` limita el cuerpo a 64 KB. Caddy no tiene `trusted_proxies` configurado, por lo que descarta cualquier `X-Forwarded-For` enviado por el cliente y añade el suyo con la IP real; la API toma el último valor de la lista (`useLastProxy`). La compresión la realiza la API, por lo que no se activa `encode`. Let's Encrypt valida el dominio por el puerto 80, que debe permanecer abierto.»

## 10.5. Variables de entorno (reemplazar la tabla)

| Variable | Descripción |
| :--- | :--- |
| **DOMAIN** | Dominio que apunta al servidor (lo lee Caddy). En la prueba local, `localhost`. |
| **DB_PASSWORD** | Contraseña de PostgreSQL: larga y aleatoria (mínimo 16 caracteres en producción). Se usa al crear el volumen; cambiarla después no modifica la contraseña de la base. |
| **JWT_SECRET** | Secreto de firma, mínimo 32 caracteres aleatorios. |
| **APP_ENV** | `production` o `development`. El Compose de producción lo fija en `production`: la API se niega a arrancar con los valores de desarrollo y rechaza cualquier otro valor. |
| **DB_URL, DB_USER, JWT_ISSUER, JWT_AUDIENCE** | Los fija `docker-compose.yml`; no van en el `.env`. |
| **JAVA_OPTS** | Opciones de la JVM (ya definidas en el Dockerfile). |

Los secretos viven en un `.env` junto al `docker-compose.yml`, con permisos 600, y nunca se suben al repositorio (`.gitignore`). Se recomienda generarlos en el propio servidor con `openssl rand -hex`.

## 10.6. Pasos de despliegue (ajustes)

- Paso 5: copiar también `.dockerignore` y la carpeta `scripts/`; el JAR debe ser el único `*-all.jar` de `build/libs`.
- Paso 6: el `.env` lleva `DOMAIN`, `DB_PASSWORD` y `JWT_SECRET`.
- Paso 8: comprobar además `curl -I http://dominio/...` (redirección a HTTPS).

## 10.7. Operación (reemplazar la viñeta «Respaldos»)

- **Respaldos:** `scripts/backup.sh` (cron diario) ejecuta `pg_dump`, verifica el archivo comprimido, conserva los últimos 7 días y, si se define `BACKUP_S3_BUCKET`, lo copia a S3. Los respaldos se crean con permisos 600. `scripts/restore-test.sh` restaura el respaldo más reciente en una base temporal y compara las tablas con la real; debe ejecutarse al menos una vez antes de la entrega.
- **Logs:** añadir «Cada contenedor conserva como máximo 3 archivos de 10 MB.»
