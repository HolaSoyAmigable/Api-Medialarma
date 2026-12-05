# MediAlarma API

API REST de la app Android **MediAlarma**: respaldo y sincronización de medicamentos, horarios y tomas, vínculo
paciente-cuidador y avisos push a los cuidadores.

- **Stack:** Kotlin 2.4, Ktor 3.6 (Netty), Exposed 1.3, PostgreSQL 16, Flyway, Koin, JWT, Firebase Admin SDK 9.10.
- **Documentación interactiva:** `http://localhost:8080/docs` (Swagger UI, generado de `src/main/resources/openapi/documentation.yaml`).
- **Despliegue en AWS:** [`docs/DESPLIEGUE.md`](docs/DESPLIEGUE.md).

## Cómo ejecutar en local

```powershell
docker compose -f docker-compose.dev.yml up -d   # PostgreSQL en 127.0.0.1:5432
.\gradlew.bat run                                 # API en http://localhost:8080/api/v1
```

Flyway crea o actualiza las tablas al arrancar (`V1__init.sql`, `V2__roles_fotos_cuidadores_push.sql`,
`V3__inventario_segun_necesidad_instrucciones_telefono.sql`).
Pruebas: `.\gradlew.bat test` (usan Testcontainers: Docker Desktop debe estar abierto).

## Variables de entorno

| Variable | Para qué |
|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Conexión a PostgreSQL (en local tienen valores por defecto). |
| `JWT_SECRET`, `JWT_ISSUER`, `JWT_AUDIENCE` | Firma de los tokens (secreto de 32 caracteres o más). |
| `APP_ENV` | `development` (por defecto) o `production` (rechaza secretos de desarrollo). |
| `FIREBASE_CREDENTIALS` | **Opcional.** Ruta al JSON de la cuenta de servicio de Firebase. Sin ella la API funciona igual, pero los avisos push solo se anotan en el log. El JSON vive solo en el servidor, nunca en la app ni en el repositorio. |

## Endpoints (`/api/v1`)

| Grupo | Rutas | Quién |
|---|---|---|
| Salud | `GET /health` | Público |
| Autenticación | `POST /auth/register` (con `role`), `/auth/login`, `/auth/refresh`, `/auth/logout` | Público |
| Perfil | `GET`, `PUT`, `DELETE /users/me` (incluye `role`) | Cualquiera |
| Medicamentos | `GET`, `POST /medications`; `GET`, `PUT`, `DELETE /medications/{id}` | Cualquiera |
| Foto | `PUT`, `GET /medications/{id}/photo` (JPEG o PNG, máx. 2 MB) | Dueño |
| Horarios | `GET`, `POST /schedules`; `GET`, `PUT`, `DELETE /schedules/{id}` | Cualquiera |
| Tomas | `GET`, `POST /intakes`; `GET`, `PUT`, `DELETE /intakes/{id}` | Cualquiera |
| Estadísticas | `GET /stats/adherence?from&to` | Cualquiera |
| Vínculo (paciente) | `POST /links/code`, `GET /links/caregivers`, `DELETE /links/caregivers/{id}` | Paciente |
| Cuidador | `GET`, `POST /caregiver/patients`; `DELETE /caregiver/patients/{id}`; `GET /caregiver/patients/{id}/adherence`; `GET /caregiver/patients/{id}/intakes` | Cuidador |
| Dispositivos | `POST /devices`, `DELETE /devices/{token}` | Cualquiera |
| Contacto | `POST /contact` | Público (5 cada 10 min por IP) |

Una ruta de otro rol responde `403 FORBIDDEN_ROLE`.

## Roles y vínculo paciente-cuidador

- Cada cuenta es `PATIENT` (por defecto) o `CAREGIVER`. Las cuentas creadas antes de la V2 quedan como pacientes.
- El paciente genera un código de **6 caracteres** (`POST /links/code`): dura 24 horas, sirve una sola vez y generar
  otro invalida el anterior. No usa `0/O` ni `1/I/L` para poder dictarlo sin errores.
- El cuidador lo escribe en `POST /caregiver/patients` (se acepta en minúsculas y con espacios o guiones).
  Errores: `INVALID_LINK_CODE` (no existe, ya se usó o venció) y `ALREADY_LINKED`.
- El cuidador **solo consulta**: cumplimiento y tomas de sus pacientes. Un paciente que no es suyo responde 404.

## Avisos push

Cuando un paciente registra una toma como **omitida** (`SKIPPED`) u **olvidada** (`MISSED`), la API avisa a sus
cuidadores con Firebase Cloud Messaging (en segundo plano: la respuesta no espera a Firebase).

- Solo se avisa de tomas programadas en las últimas 24 horas (una toma vieja que llega tarde no sirve de aviso).
- Usa el canal Android `caregiver_alerts` de la app y lleva en `data`: `type=dose_not_taken`, `patientId` e `intakeId`,
  para que al tocarlo la app abra a ese paciente.
- Los tokens que Firebase reporta como inexistentes (app desinstalada) se borran solos.

## Campos de la V3

Todos son opcionales en las peticiones, así que una app anterior sigue funcionando sin cambios.

| Recurso | Campo | Reglas |
|---|---|---|
| Medicamento | `stock` | Pastillas que quedan, 0 a 9999, o `null` si no se lleva inventario. |
| Medicamento | `refillThreshold` | Umbral de aviso de "pocas pastillas", 0 a 999 (`null` = el de la app, 5). |
| Medicamento | `asNeeded` | `true` = "solo cuando lo necesito": sin alarmas y fuera del cumplimiento. |
| Medicamento | `maxDailyDoses` | Máximo de tomas al día, 1 a 24; solo se guarda si `asNeeded` es `true`. |
| Medicamento | `instructions` | Lista de `WITH_FOOD`, `EMPTY_STOMACH`, `BEFORE_BED`, `WITH_WATER`, `NO_DAIRY` (sin repetir). |
| Perfil | `phone` | Teléfono del paciente: 7 a 15 dígitos, se permiten `+`, espacios, guiones y paréntesis. Vacío lo borra. |

- `GET /stats/adherence` (y el del cuidador) **no cuenta** las tomas de medicamentos "según necesidad".
- `GET /caregiver/patients` incluye el `phone` de cada paciente, y el push de toma no realizada lo manda en
  `data.patientPhone` para que la notificación ofrezca **Llamar**.

## Foto del medicamento

`PUT /medications/{id}/photo` recibe la imagen tal cual (`Content-Type: image/jpeg` o `image/png`, máx. 2 MB) y
comprueba la firma del archivo. Actualiza `photoUpdatedAt` y `updatedAt` del medicamento para que los demás
teléfonos la descarguen al sincronizar. Se guarda en la tabla `medication_photos` (fuera de `medications`, para que
listar no lea los bytes) y se borra si se elimina el medicamento. En producción, Caddy permite 2 MB solo en esa ruta.

## Estructura

```
src/main/kotlin/com/medialarma/api/
├── auth/          Registro (con rol), login, refresh y logout
├── care/          Vínculo paciente-cuidador: códigos, vínculos y consultas del cuidador
├── common/        Errores, validación, paginación y utilidades
├── config/        Configuración y base de datos (Hikari + Flyway)
├── contact/       Formulario "Contáctame"
├── devices/       Tokens de Firebase de cada teléfono
├── health/        GET /health
├── intakes/       Tomas (y DoseAlerts, el gancho de los avisos)
├── medications/   Medicamentos y su foto
├── plugins/       Ktor: rutas, seguridad, límites, errores, Koin
├── push/          Firebase Cloud Messaging y avisos a cuidadores
├── schedules/     Horarios
├── stats/         Cumplimiento (adherencia)
└── users/         Perfil y roles
```

El árbol completo está en [`tree.txt`](tree.txt).
