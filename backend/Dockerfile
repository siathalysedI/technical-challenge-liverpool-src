# Imagen del servicio de pedidos para Cloud Run.
#
# La versión de Maven es la misma que fija el wrapper (apache-maven 3.9.9), así que
# el build dentro del contenedor resuelve los mismos artefactos que el build a mano.

FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /workspace

# Primero solo las declaraciones de dependencias: la capa del repositorio local se
# reutiliza mientras no cambie el pom, y el paso de empaquetar no vuelve a bajar todo.
COPY pom.xml ./
COPY .mvn .mvn
RUN mvn -B -q dependency:go-offline

COPY src ./src
# Las pruebas no se corren aquí: ya corrieron en el pipeline, con el gate de
# cobertura del dominio (backend/pom.xml). Repetirlas en la imagen solo suma minutos.
RUN mvn -B -DskipTests package

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
RUN addgroup -S app && adduser -S app -G app
# En target/ queda un único .jar (el .original de Spring Boot no entra en el patrón).
COPY --from=build --chown=app:app /workspace/target/*.jar app.jar
USER app

# Cloud Run inyecta PORT y el servicio la lee; 8080 es el valor por defecto del pom.
EXPOSE 8080
# El heap se dimensiona contra la memoria del contenedor (512Mi-1Gi recomendado) y
# ante un OOM el proceso muere y Cloud Run levanta otra instancia, no se queda zombi.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
