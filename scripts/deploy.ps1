<#
  Actualiza la API en el servidor EC2 desde Windows.
  Ejecutalo desde la terminal de IntelliJ (Alt+F12), en la raiz del proyecto:

    .\scripts\deploy.ps1 -Server ubuntu@midominio.duckdns.org -Key C:\Users\oscar\.ssh\medialarma.pem

  Pasos: pruebas -> JAR -> copia por scp -> "docker compose up -d --build" -> espera a que la API este healthy.
  Usa -SkipTests solo si ya corriste las pruebas hace un momento.
#>
param(
    [Parameter(Mandatory = $true)][string]$Server,
    [Parameter(Mandatory = $true)][string]$Key,
    [switch]$SkipTests
)

$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)

function Invoke-Checked([scriptblock]$Command, [string]$ErrorMessage) {
    & $Command
    if ($LASTEXITCODE -ne 0) { throw $ErrorMessage }
}

if (-not $SkipTests) {
    Invoke-Checked { .\gradlew.bat test } 'Las pruebas fallaron: no se despliega.'
}
Invoke-Checked { .\gradlew.bat buildFatJar } 'No se pudo construir el JAR.'

$jar = @(Get-ChildItem build\libs -Filter '*-all.jar')
if ($jar.Count -ne 1) { throw "Debe haber exactamente un *-all.jar en build\libs (hay $($jar.Count))." }
Write-Host "JAR: $($jar[0].Name) ($([math]::Round($jar[0].Length / 1MB, 1)) MB)"

# Carpeta del proyecto en el servidor: ~/medialarma. Se borra el JAR anterior para que quede uno solo.
Invoke-Checked { ssh -i $Key $Server 'mkdir -p ~/medialarma/build/libs ~/medialarma/scripts && rm -f ~/medialarma/build/libs/*.jar' } 'Fallo la conexion SSH.'
Invoke-Checked { scp -i $Key $jar[0].FullName "${Server}:medialarma/build/libs/" } 'Fallo la copia del JAR.'
Invoke-Checked { scp -i $Key Dockerfile .dockerignore docker-compose.yml Caddyfile "${Server}:medialarma/" } 'Fallo la copia de los archivos de Docker.'
Invoke-Checked { scp -i $Key scripts\backup.sh scripts\restore-test.sh "${Server}:medialarma/scripts/" } 'Fallo la copia de los scripts.'

# Los scripts deben tener saltos de linea LF y permiso de ejecucion (si se editaron en Windows pueden traer CRLF).
Invoke-Checked { ssh -i $Key $Server "cd ~/medialarma && sed -i 's/\r$//' scripts/*.sh Caddyfile && chmod +x scripts/*.sh" } 'Fallo al preparar los scripts.'

Invoke-Checked { ssh -i $Key $Server 'cd ~/medialarma && docker compose up -d --build' } 'Fallo docker compose up.'

# Espera hasta 90 s a que la API pase el chequeo de salud.
$remoteWait = 'cd ~/medialarma; for i in $(seq 1 45); do s=$(docker inspect --format "{{.State.Health.Status}}" $(docker compose ps -q api)); echo "api: $s"; [ "$s" = healthy ] && exit 0; sleep 2; done; exit 1'
Invoke-Checked { ssh -i $Key $Server $remoteWait } 'La API no llego a healthy en 90 s. Revisa: docker compose logs api'

Write-Host "`nMigraciones de Flyway:"
ssh -i $Key $Server 'cd ~/medialarma && docker compose logs --no-log-prefix api | grep -i -e flyway -e migrat | tail -5'
Write-Host "`nListo. Verifica con: curl.exe https://<tu-dominio>/api/v1/health"
