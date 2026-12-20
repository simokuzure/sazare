# 单容器部署：前端打包产物由 Spring Boot 在根路径托管，接口位于 /api。

FROM node:24-alpine AS frontend
WORKDIR /build/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM eclipse-temurin:25-jdk AS backend
WORKDIR /build/backend
COPY backend/.mvn .mvn
COPY backend/mvnw backend/pom.xml ./
# 从 Windows 上传的源码会丢失可执行权限
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY backend/src src
COPY --from=frontend /build/frontend/dist src/main/resources/static
RUN ./mvnw -B -q package -DskipTests

FROM eclipse-temurin:25-jre
RUN useradd --system --uid 10001 --no-create-home sazare
WORKDIR /app
COPY --from=backend /build/backend/target/*.jar app.jar
USER sazare
# Cloud Run 通过 PORT 注入端口；堆内存按容器内存比例分配，给线程栈和元空间留出余量。
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
