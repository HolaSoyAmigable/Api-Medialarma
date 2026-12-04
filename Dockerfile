# Imagen de la API. El JAR se compila en la laptop (.\gradlew.bat buildFatJar); aqui solo se empaqueta.
FROM eclipse-temurin:21-jre

# Usuario sin privilegios: si alguien lograra ejecutar codigo dentro del contenedor, no seria root.
RUN useradd --system --uid 10001 --no-create-home --shell /usr/sbin/nologin app

WORKDIR /app
# Debe existir exactamente un archivo *-all.jar en build/libs (lo comprueba scripts/deploy.ps1).
COPY --chown=app:app build/libs/*-all.jar app.jar

ENV JAVA_OPTS="-XX:+UseSerialGC -Xms96m -Xmx320m -XX:MaxMetaspaceSize=128m -XX:+ExitOnOutOfMemoryError"

USER app
EXPOSE 8080

# La imagen trae curl. /health responde 503 si la base cae, y -f convierte ese 503 en fallo del chequeo.
HEALTHCHECK --interval=15s --timeout=5s --start-period=40s --start-interval=3s --retries=3 \
  CMD curl -fsS http://127.0.0.1:8080/api/v1/health || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
