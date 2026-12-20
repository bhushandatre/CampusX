# ---------- Stage 1: build the jar with Maven (this stage is thrown away) ----------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
# Copy only the pom first: dependencies are downloaded in their own layer and cached
# until pom.xml changes, so code-only changes rebuild in seconds.
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -DskipTests package && cp target/campusx-*.jar app.jar

# ---------- Stage 2: small runtime image, JRE only (no Maven, no JDK, no source) ----------
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
# Never run as root inside the container
RUN addgroup -S campusx && adduser -S campusx -G campusx
COPY --from=build --chown=campusx:campusx /workspace/app.jar app.jar
USER campusx

# Heap is a share of the container memory limit, so the same image fits a 1 GB or a 4 GB host.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=5 \
  CMD wget -qO- http://localhost:8080/actuator/health | grep -q '"status":"UP"' || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
