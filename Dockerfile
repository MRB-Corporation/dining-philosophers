# Image unique paramétrée par le module à construire :
#   docker build --build-arg MODULE=philosopher-service -t philo/philosopher-service .
# ---------- étape 1 : compilation ----------
FROM maven:3.9-eclipse-temurin-21 AS build
ARG MODULE
WORKDIR /src
# couche de dépendances mise en cache tant que les pom.xml ne changent pas
COPY pom.xml .
COPY philo-core/pom.xml philo-core/
COPY monitor-service/pom.xml monitor-service/
COPY supervisor-service/pom.xml supervisor-service/
COPY philosopher-service/pom.xml philosopher-service/
RUN mvn -q -B dependency:go-offline -DskipTests || true
COPY . .
RUN mvn -q -B -pl ${MODULE} -am package -DskipTests \
 && cp ${MODULE}/target/${MODULE}-*.jar /app.jar \
 && java -Djarmode=layertools -jar /app.jar extract --destination /layers

# ---------- étape 2 : exécution ----------
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=build /layers/dependencies/ ./
COPY --from=build /layers/spring-boot-loader/ ./
COPY --from=build /layers/snapshot-dependencies/ ./
COPY --from=build /layers/application/ ./
USER app
EXPOSE 8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
HEALTHCHECK --interval=10s --timeout=3s --retries=5 \
  CMD wget -qO- http://localhost:${PORT:-8080}/actuator/health/liveness || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS org.springframework.boot.loader.launch.JarLauncher"]
