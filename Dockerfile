# CrewSync V3 — Multi-stage Remote Docker Build (Render Free Web Service, 512 MB RAM)
# Zero local Docker required: Render builds this Dockerfile directly on its servers.

# Stage 1: Build React 19 + Vite 8 + Tailwind v4 SPA
FROM node:22-alpine AS frontend-build
WORKDIR /build/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

# Stage 2: Package Spring Boot 4.1.4 fat JAR with embedded SPA dist/
FROM eclipse-temurin:21-jdk-alpine AS backend-build
WORKDIR /build/backend
COPY backend/.mvn ./.mvn
COPY backend/mvnw backend/pom.xml ./
COPY backend/crewsync-engine/pom.xml ./crewsync-engine/
COPY backend/crewsync-api/pom.xml ./crewsync-api/
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY backend/crewsync-engine/src ./crewsync-engine/src
COPY backend/crewsync-api/src ./crewsync-api/src
COPY --from=frontend-build /build/frontend/dist ./crewsync-api/src/main/resources/static
RUN ./mvnw -B package -DskipTests

# Stage 3: Minimal JRE 21 runtime tuned for Render Free (512 MB RAM / ~0.1 vCPU)
FROM eclipse-temurin:21-jre-alpine AS runtime
RUN addgroup -S crewsync && adduser -S crewsync -G crewsync
WORKDIR /app
COPY --from=backend-build /build/backend/crewsync-api/target/crewsync-api-*.jar /app/app.jar
RUN chown crewsync:crewsync /app/app.jar
USER crewsync

ENV PORT=8080
ENV JAVA_TOOL_OPTIONS="-Duser.timezone=UTC -XX:+UseContainerSupport -XX:MaxRAMPercentage=65.0 -Xmx320m -XX:+UseSerialGC -Xss512k -XX:ReservedCodeCacheSize=32m -XX:MaxMetaspaceSize=128m"
EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
