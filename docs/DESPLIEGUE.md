# Despliegue de la API MediAlarma en AWS EC2

Guía paso a paso, pensada para hacerla desde **Windows** (PowerShell) y sin experiencia previa en servidores.
Región **us-east-1**, instancia **t3.small**, **Ubuntu Server 24.04 LTS**, disco **gp3 de 20 GB cifrado**, dominio en **DuckDNS**.

> Los comandos marcados como **[PC]** se ejecutan en tu laptop (terminal de IntelliJ, `Alt+F12`).
> Los marcados como **[SERVIDOR]** se ejecutan dentro de la instancia, después de conectarte por SSH.

---

## 0. Antes de empezar: qué es cada cosa (2 líneas cada una)

- **Instancia EC2:** una computadora virtual en AWS. Ahí corre Docker con tres contenedores: base de datos, API y Caddy.
- **Grupo de seguridad:** el firewall de la instancia. Solo deja pasar los puertos que tú abras.
- **IP elástica:** una IP pública fija. Sin ella, la IP cambia cada vez que la instancia se detiene y el dominio dejaría de apuntar a ella.
- **Volumen EBS:** el disco de la instancia. Lo ciframos para que los datos de salud no queden en claro en el disco.
- **Docker Compose:** arranca los tres contenedores juntos a partir de `docker-compose.yml`.
- **Caddy:** el proxy que recibe las peticiones HTTPS desde internet, obtiene solo el certificado de Let's Encrypt y las pasa a la API.
- **Cron:** el programador de tareas de Linux; lo usamos para el respaldo diario.

### Lo que debes confirmar en la consola del Learner Lab (no lo puedo verificar yo)

Marca cada punto antes de crear nada:

- [ ] Puedes asignar una **IP elástica** (EC2 → Elastic IPs). Una IP elástica asociada a una instancia en ejecución no se cobra; si la dejas sin asociar, sí.
- [ ] Ves los **créditos restantes** del lab (pantalla del Learner Lab) y sabes que la instancia es sensible a ellos.
- [ ] Sabes qué pasa al terminar la sesión del lab: normalmente las instancias se **detienen**. Con IP elástica la IP se conserva al detener e iniciar; los datos del disco EBS también. Si la IP elástica no está disponible, la IP pública cambia y hay que actualizar DuckDNS (ver 3.2).
- [ ] Tienes el archivo **`.pem`** del par de claves y sabes tu **IP pública actual** (para el puerto 22).
- [ ] (Solo si quieres respaldo a S3) El lab te deja crear un bucket de S3. Si no, el respaldo se queda solo en el servidor y está bien.

---

## 1. Crear la instancia

1. En la consola de AWS, región **N. Virginia (us-east-1)**, entra a **EC2 → Launch instance**.
2. **Nombre:** `medialarma-api`.
3. **AMI:** *Ubuntu Server 24.04 LTS*.
4. **Tipo de instancia:** `t3.small`.
5. **Par de claves:** crea uno nuevo (`medialarma`, tipo RSA, formato `.pem`). Se descarga una sola vez: guárdalo, por ejemplo en `C:\Users\oscar\.ssh\medialarma.pem`.
6. **Configuración de red → Grupo de seguridad:** crea uno nuevo con estas reglas de entrada:

   | Tipo | Puerto | Origen |
   |---|---|---|
   | SSH | 22 | **My IP** (solo tu IP) |
   | HTTP | 80 | Anywhere (0.0.0.0/0) |
   | HTTPS | 443 | Anywhere (0.0.0.0/0) |

   El 80 debe estar abierto aunque la API solo se use por HTTPS: Let's Encrypt lo usa para comprobar que el dominio es tuyo. Caddy redirige solo el 80 al 443.
7. **Almacenamiento:** volumen raíz **gp3, 20 GiB**, en *Advanced* → **Encrypted: Yes**.
8. Lanza la instancia.

Si tu IP cambia (otra red, otro día): EC2 → Security Groups → tu grupo → *Edit inbound rules* → en la regla SSH elige *My IP* otra vez.

## 2. IP elástica

1. EC2 → **Elastic IPs → Allocate Elastic IP address → Allocate**.
2. Selecciona la IP → **Actions → Associate Elastic IP address** → elige tu instancia → *Associate*.
3. Anota esa IP (la llamaremos `IP_ELASTICA`).

## 3. Dominio en DuckDNS

1. Entra a <https://www.duckdns.org> e inicia sesión.
2. En *domains* escribe el nombre que quieras (por ejemplo `medialarma-oscar`) → **add domain**.
3. En el campo *current ip* escribe `IP_ELASTICA` → **update ip**.
4. Tu dominio será `medialarma-oscar.duckdns.org` (el que pongas en `DOMAIN`).

Comprueba que apunta bien (puede tardar unos minutos):

```powershell
nslookup medialarma-oscar.duckdns.org
```

Debe responder con `IP_ELASTICA`.

### 3.2 Si la IP cambió
Si no tienes IP elástica o se liberó: obtén la nueva IP pública de la instancia (consola EC2) y repite el paso 3 (campo *current ip* → **update ip**) con la IP nueva. Caddy renueva el certificado solo; no hay que tocar nada más. Espera unos minutos a que el DNS se actualice.

## 4. Conectarte por SSH desde Windows

Windows trae el cliente `ssh`. El archivo `.pem` debe ser legible **solo por ti**; si no, `ssh` lo rechaza ("UNPROTECTED PRIVATE KEY FILE"). Corrige los permisos **[PC]**:

```powershell
$key = "$env:USERPROFILE\.ssh\medialarma.pem"
icacls $key /inheritance:r
icacls $key /grant:r "$($env:USERNAME):(R)"
```

Conéctate **[PC]** (la primera vez responde `yes` a la pregunta de la huella):

```powershell
ssh -i $key ubuntu@medialarma-oscar.duckdns.org
```

El usuario de las AMI de Ubuntu es `ubuntu`. Para salir: `exit`.

## 5. Preparar el servidor

### 5.1 Actualizar e instalar Docker Engine y el plugin Compose **[SERVIDOR]**

Estos son los pasos oficiales para Ubuntu (repositorio apt de Docker). Si algún comando falla, compara con <https://docs.docker.com/engine/install/ubuntu/> porque Docker puede cambiarlos.

```bash
sudo apt-get update && sudo apt-get -y upgrade

sudo apt-get install -y ca-certificates curl
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
sudo chmod a+r /etc/apt/keyrings/docker.asc

sudo tee /etc/apt/sources.list.d/docker.sources <<EOF
Types: deb
URIs: https://download.docker.com/linux/ubuntu
Suites: $(. /etc/os-release && echo "${UBUNTU_CODENAME:-$VERSION_CODENAME}")
Components: stable
Signed-By: /etc/apt/keyrings/docker.asc
EOF

sudo apt-get update
sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin

# Permite usar docker sin sudo (cierra la sesión SSH y vuelve a entrar para que surta efecto)
sudo usermod -aG docker ubuntu
exit
```

Vuelve a conectarte y comprueba **[SERVIDOR]**:

```bash
docker --version && docker compose version && docker run --rm hello-world
```

### 5.2 Swap (opcional con t3.small)
Con 2 GB no es obligatorio. Es un seguro contra picos de memoria; si quieres activarlo **[SERVIDOR]**:

```bash
sudo fallocate -l 1G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
```

### 5.3 Zona horaria y reloj
Los respaldos usan la hora del servidor. Déjala en UTC (por defecto) y no la cambies; es lo más simple.

## 6. Subir el proyecto

### 6.1 Compilar y copiar **[PC]**

Desde la raíz del proyecto (`C:\Users\oscar\IdeaProjects\medialarma-api`):

```powershell
.\gradlew.bat test
.\gradlew.bat buildFatJar
Get-ChildItem build\libs -Filter *-all.jar    # debe haber exactamente un archivo
```

Copia los archivos con `scp` (primero crea la carpeta):

```powershell
$srv = "ubuntu@medialarma-oscar.duckdns.org"
ssh -i $key $srv "mkdir -p ~/medialarma/build/libs ~/medialarma/scripts"
scp -i $key build\libs\*-all.jar "${srv}:medialarma/build/libs/"
scp -i $key Dockerfile .dockerignore docker-compose.yml Caddyfile "${srv}:medialarma/"
scp -i $key scripts\backup.sh scripts\restore-test.sh "${srv}:medialarma/scripts/"
ssh -i $key $srv "cd ~/medialarma && sed -i 's/\r$//' scripts/*.sh Caddyfile && chmod +x scripts/*.sh"
```

(`scripts\deploy.ps1` hace todo esto de una vez; úsalo para las **actualizaciones**, sección 8.)

### 6.2 Crear el `.env` en el servidor **[SERVIDOR]**

Los secretos se generan **en el servidor** y nunca viajan por tu laptop ni el repositorio:

```bash
cd ~/medialarma
umask 077
cat > .env <<EOF
DOMAIN=medialarma-oscar.duckdns.org
DB_PASSWORD=$(openssl rand -hex 24)
JWT_SECRET=$(openssl rand -hex 32)
EOF
chmod 600 .env
ls -l .env        # debe mostrar -rw------- (permisos 600)
```

> **Importante:** `DB_PASSWORD` solo se usa la **primera vez** que PostgreSQL crea su volumen. Si después cambias el valor en el `.env`, la base conserva la contraseña anterior y la API no podrá conectarse. Si necesitas empezar de cero (y borrar todos los datos): `docker compose down -v`.

### 6.3 Levantar todo **[SERVIDOR]**

```bash
cd ~/medialarma
docker compose up -d --build
docker compose ps
```

Debes ver `db` y `api` en estado **healthy** y `caddy` en *running* (la API tarda unos 20 a 40 s en pasar a healthy). La primera vez, Flyway crea las tablas.

### 6.4 Avisos push a cuidadores (opcional) **[PC] + [SERVIDOR]**

La API avisa a los cuidadores cuando un paciente **omite u olvida** una toma, con Firebase Cloud Messaging.
Sin esta configuración todo funciona igual y los avisos solo se anotan en el log (`Push no enviado (sin FIREBASE_CREDENTIALS)`).

1. **[PC]** En la consola de Firebase (el mismo proyecto del `google-services.json` de la app):
   *Configuración del proyecto → Cuentas de servicio → Generar nueva clave privada*. Se descarga un JSON.
   **Ese archivo da acceso total al proyecto: nunca lo subas al repositorio ni lo metas en la app.**
2. **[PC]** Cópialo al servidor:
   ```powershell
   ssh -i $key $srv "mkdir -p ~/medialarma/secrets && chmod 700 ~/medialarma/secrets"
   scp -i $key .\firebase-service-account.json "${srv}:medialarma/secrets/firebase-service-account.json"
   ```
3. **[SERVIDOR]** Permisos, variable y volumen:
   ```bash
   cd ~/medialarma
   chmod 600 secrets/firebase-service-account.json
   echo "FIREBASE_CREDENTIALS=/run/secrets/firebase-service-account.json" >> .env
   nano docker-compose.yml   # descomenta las 2 lineas de "volumes" del servicio api
   docker compose up -d
   docker compose logs api | grep -i firebase   # debe decir "Firebase Cloud Messaging listo"
   ```

## 7. Verificar

Desde tu laptop **[PC]**:

```powershell
curl.exe -i https://medialarma-oscar.duckdns.org/api/v1/health
```

Esperado: `HTTP/2 200`, cuerpo `{"status":"ok"}` y las cabeceras `cache-control: no-store` y `x-content-type-options: nosniff`.

```powershell
curl.exe -I http://medialarma-oscar.duckdns.org/api/v1/health     # 308 con Location: https://...
```

Abre en el navegador `https://medialarma-oscar.duckdns.org/docs`: debe verse Swagger UI con el contrato (el navegador descarga la interfaz desde unpkg.com, así que necesita internet). El candado del navegador debe ser válido (certificado de Let's Encrypt).

Migraciones aplicadas **[SERVIDOR]**:

```bash
docker compose logs --no-log-prefix api | grep -i -E "flyway|migrat"
```

## 8. Actualizar la API

Desde la raíz del proyecto **[PC]**:

```powershell
.\scripts\deploy.ps1 -Server ubuntu@medialarma-oscar.duckdns.org -Key $key
```

El script corre las pruebas, construye el JAR, lo copia, ejecuta `docker compose up -d --build` (solo se reconstruye y reinicia la API; la interrupción es de unos segundos), espera a que quede *healthy* y muestra las líneas de Flyway. Si la API tenía migraciones nuevas, ahí aparecen como "Successfully applied".

## 9. Respaldos

### 9.1 Respaldo diario con retención de 7 días **[SERVIDOR]**

Prueba el script una vez a mano:

```bash
~/medialarma/scripts/backup.sh
ls -lh ~/medialarma/backups/
```

Programa el respaldo diario (cron). Abre el editor con `crontab -e` (elige `nano` si te pregunta) y añade al final:

```
PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
30 3 * * * /home/ubuntu/medialarma/scripts/backup.sh >> /home/ubuntu/medialarma/backups/backup.log 2>&1
```

(Todos los días a las 03:30 UTC.) Comprueba que quedó con `crontab -l`. Al día siguiente revisa `~/medialarma/backups/backup.log`.

### 9.2 Copia a S3 (opcional)
Solo si el lab te deja crear un bucket y la instancia tiene credenciales (por ejemplo, el rol del lab) y `aws-cli` instalado (`sudo snap install aws-cli --classic`). Añade la variable en la línea del cron:

```
30 3 * * * BACKUP_S3_BUCKET=nombre-de-tu-bucket /home/ubuntu/medialarma/scripts/backup.sh >> ...
```

Si el lab no lo permite, deja el respaldo solo en el servidor. Ten en cuenta que, si borras la instancia, los respaldos locales se pierden con ella; descargar uno de vez en cuando a tu laptop es una opción simple (`scp -i $key "${srv}:medialarma/backups/db-*.sql.gz" .`).

### 9.3 Prueba de restauración (hazla al menos una vez)
Un respaldo que nunca se restauró no es un respaldo. **[SERVIDOR]**:

```bash
~/medialarma/scripts/restore-test.sh
```

Carga el respaldo más reciente en una base temporal (`medialarma_restore_test`), compara las tablas con la base real, imprime las filas por tabla y borra la temporal. Debe terminar con `OK: la restauración funciona...`.

### 9.4 Restaurar de verdad (emergencia)
Esto **reemplaza** los datos actuales. Detén la API, vacía la base, carga el respaldo y vuelve a arrancar **[SERVIDOR]**:

```bash
cd ~/medialarma
docker compose stop api
docker compose exec -T db psql -U medialarma -d postgres -c "DROP DATABASE medialarma" -c "CREATE DATABASE medialarma"
gunzip -c backups/db-AAAA-MM-DD_HHMM.sql.gz | docker compose exec -T db psql -U medialarma -d medialarma -v ON_ERROR_STOP=1 -q
docker compose start api
```

## 10. Monitoreo de `/health`

La opción más sencilla y que no depende de los permisos del Learner Lab es un servicio externo gratuito de disponibilidad (por ejemplo UptimeRobot):

1. Crea una cuenta, **Add New Monitor** → tipo *HTTP(s)*.
2. URL: `https://medialarma-oscar.duckdns.org/api/v1/health`; intervalo: el mínimo que permita el plan gratuito.
3. Añade tu correo como contacto de alerta.

Prueba la alarma: `docker compose stop api` en el servidor, espera a que llegue el aviso, y `docker compose start api`.

(Alternativa: una alarma de CloudWatch con un chequeo de estado de la instancia; el Learner Lab puede limitar este servicio, así que confírmalo en tu consola.)

## 11. Logs

```bash
docker compose logs -f api            # seguir los logs de la API (Ctrl+C para salir)
docker compose logs --tail 100 caddy
```

Los logs rotan: cada contenedor guarda como máximo 3 archivos de 10 MB. Compruébalo **[SERVIDOR]**:

```bash
docker inspect --format '{{.HostConfig.LogConfig}}' $(docker compose ps -q api)
```

Debe mostrar `json-file` con `max-file:3 max-size:10m`. Los logs de la API nunca incluyen cuerpos, query strings ni tokens.

## 12. Lista de verificación de seguridad (sección 8 del contrato)

Marca cada punto al terminar:

- [ ] Solo los puertos 80 y 443 están abiertos al mundo (grupo de seguridad).
- [ ] El puerto 22 solo acepta tu IP.
- [ ] El volumen EBS está cifrado (EC2 → Volumes → *Encryption: Encrypted*).
- [ ] `.env` tiene permisos 600 y no está en el repositorio (`git status` no lo muestra; `.gitignore` lo excluye).
- [ ] La API corre sin root: `docker compose exec api id` muestra `uid=10001(app)`.
- [ ] Los puertos 8080 y 5432 **no** responden desde internet (desde tu laptop: `curl.exe -m 5 http://medialarma-oscar.duckdns.org:8080/api/v1/health` y `Test-NetConnection medialarma-oscar.duckdns.org -Port 5432` deben fallar o agotar el tiempo).
- [ ] HTTPS obligatorio: `curl.exe -I http://...` redirige a `https://...`.
- [ ] `Cache-Control: no-store` y `X-Content-Type-Options: nosniff` aparecen en las respuestas.
- [ ] El límite de `/auth/*` usa la **IP real del cliente**, no la del proxy (prueba: 11 intentos de login desde tu laptop dan un 429 en el 11.º, y desde otra red o el celular con datos móviles el primer intento da 401, no 429).
- [ ] Un cuerpo de más de 64 KB se rechaza con 413.
- [ ] Los logs no contienen cuerpos ni tokens (revisa `docker compose logs api` tras registrar un usuario).
- [ ] Se hizo y salió bien una prueba de restauración (9.3).

## 13. Solución de problemas

| Síntoma | Causa probable | Qué hacer |
|---|---|---|
| El certificado no se emite (`curl` da error TLS, el navegador avisa) | DNS sin apuntar a la IP, puerto 80 cerrado, o límite de Let's Encrypt | `nslookup` al dominio; revisar la regla del puerto 80; `docker compose logs caddy` (busca "obtaining certificate"). No reinicies en bucle: Let's Encrypt limita los intentos fallidos. |
| `nslookup` no devuelve la IP | DNS sin propagar o IP mal escrita en DuckDNS | Revisa la IP en duckdns.org; espera unos minutos. |
| Contenedor `api` reiniciándose | Falta un secreto, secretos de desarrollo detectados, o no conecta a la base | `docker compose logs api`: los mensajes nombran la variable (`DB_PASSWORD`, `JWT_SECRET`), nunca su valor. |
| La API no conecta a la base tras cambiar `DB_PASSWORD` | La base conserva la contraseña de la primera vez | Devuelve el valor original al `.env`, o borra el volumen con `docker compose down -v` (pierde los datos). |
| `api` muere con código 137 | Docker la mató por memoria | `docker stats --no-stream`; sube `mem_limit` de `api` y revisa `JAVA_OPTS`. |
| `db` no arranca / no queda healthy | Volumen dañado o contraseña distinta | `docker compose logs db`. |
| `docker compose up` dice "Falta DB_PASSWORD…" | El `.env` no está junto al compose o está vacío | `ls -l ~/medialarma/.env` y revisa el contenido. |
| No puedes entrar por SSH | Tu IP cambió | Actualiza la regla SSH del grupo de seguridad (paso 1). |
| El dominio dejó de responder tras detener la instancia | No hay IP elástica y la IP cambió | Paso 3.2. |
| Los scripts `.sh` fallan con `^M` o `bad interpreter` | Saltos de línea CRLF | `sed -i 's/\r$//' ~/medialarma/scripts/*.sh` |

## 14. Prueba de carga (k6)

Instala k6 en Windows **[PC]** (<https://grafana.com/docs/k6/latest/set-up/install-k6/>):

```powershell
winget install k6 --source winget
```

Cierra y abre la terminal, y comprueba `k6 version`. Ejecútalo contra tu dominio:

```powershell
k6 run -e BASE_URL=https://medialarma-oscar.duckdns.org/api/v1 loadtest\medialarma.js
```

Qué esperar:

- Los primeros ~4.5 minutos **no hay carga**: `setup()` crea 40 usuarios a 10 por minuto porque `/auth/*` admite solo 10 peticiones por minuto por IP. Después, 2 minutos a 50 peticiones por segundo repartidas entre los 40 usuarios (cada uno hace unas 75 por minuto, por debajo de su límite de 120).
- Al final, `teardown()` borra los usuarios de prueba.
- k6 marca cada umbral con ✓ o ✗: p95 < 300 ms, errores < 1 %, `dropped_iterations` = 0 (si no es 0, k6 no logró sostener 50/s).
- No alargues `DURATION` más de 8 minutos: los tokens de acceso duran 15 minutos y el primero se emitió al principio del setup.

**Qué medir además:**

- **Arranque (< 10 s):** mide desde que se pide el arranque hasta que `/health` responde 200 a través de Caddy **[PC]**:
  ```powershell
  # Prueba local (certificado interno): usa -k. En EC2 quita -k y pon tu dominio. Para EC2 reinicia la API por SSH.
  docker compose restart api
  $t = [Diagnostics.Stopwatch]::StartNew()
  do { Start-Sleep -Milliseconds 250; curl.exe -fsk -o NUL https://localhost/api/v1/health } until ($LASTEXITCODE -eq 0)
  "Arranque hasta /health 200: {0:N1} s" -f $t.Elapsed.TotalSeconds
  ```
  (Mientras la API arranca, Caddy responde 502 y `curl -f` falla; el bucle termina con el primer 200.) El tiempo interno de Ktor aparece en `docker compose logs --no-log-prefix api | grep "Application started"`.
- **Memoria en reposo (≈ 200 a 300 MB):** con la API sin carga, `docker stats --no-stream`.
- **Créditos de CPU:** una `t3.small` rinde su CPU completa solo mientras tiene créditos. Una prueba corta (2 minutos) casi no los gasta; una prueba larga puede terminar con la instancia limitada a su base y latencias peores. Puedes ver *CPUCreditBalance* en EC2 → Monitoring.
- Anota **dónde** mediste cada cifra: laptop (Docker Desktop) o EC2.

> Los objetivos de la sección 9.3 son metas de diseño. No se dan por cumplidos hasta tener la medición de EC2.

## 15. Resumen de archivos

| Archivo | Para qué |
|---|---|
| `Dockerfile`, `.dockerignore` | Empaquetan el JAR en una imagen con usuario sin privilegios. |
| `docker-compose.yml` | Base de datos, API y Caddy con límites de memoria, healthchecks y rotación de logs. |
| `Caddyfile` | HTTPS automático, límite de cuerpo de 64 KB (2 MB para la foto del medicamento), proxy hacia la API. |
| `.env.example` | Plantilla de variables (el `.env` real nunca se sube). |
| `secrets/firebase-service-account.json` | (Opcional, solo en el servidor) cuenta de servicio de Firebase para los avisos push. |
| `scripts/deploy.ps1` | Actualización desde Windows. |
| `scripts/backup.sh`, `scripts/restore-test.sh` | Respaldo diario y prueba de restauración. |
| `loadtest/medialarma.js` | Prueba de carga con k6. |
