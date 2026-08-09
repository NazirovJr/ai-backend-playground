# syntax=docker/dockerfile:1

# ---------- ЭТАП 1: сборка ----------
# Отдельный "тяжёлый" образ с Maven и JDK. В финальный образ он НЕ попадёт.
FROM eclipse-temurin:21-jdk AS builder
WORKDIR /build

# Сначала только pom.xml и wrapper — чтобы слой с зависимостями
# кэшировался и не пересобирался при каждой правке кода.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw dependency:go-offline -B

# Теперь исходники: этот слой пересобирается часто, но зависимости уже в кэше
COPY src/ src/
RUN ./mvnw clean package -DskipTests -B

# Распаковываем jar на слои (layertools) — образ обновляется быстрее,
# потому что меняется только тонкий слой с нашим кодом, а не весь fat-jar
RUN java -Djarmode=tools -jar target/*.jar extract --layers --launcher --destination extracted

# ---------- ЭТАП 2: рантайм ----------
# Лёгкий образ: только JRE, без Maven, JDK и исходников
FROM eclipse-temurin:21-jre AS runtime
WORKDIR /app

# БЕЗОПАСНОСТЬ: не запускаем приложение от root
RUN groupadd --system spring && useradd --system --gid spring spring
USER spring:spring

# Копируем слои по возрастанию частоты изменений — Docker переиспользует кэш
COPY --from=builder --chown=spring:spring /build/extracted/dependencies/ ./
COPY --from=builder --chown=spring:spring /build/extracted/spring-boot-loader/ ./
COPY --from=builder --chown=spring:spring /build/extracted/snapshot-dependencies/ ./
COPY --from=builder --chown=spring:spring /build/extracted/application/ ./

EXPOSE 8081

# Контейнеру нужны адреса сервисов извне, а не localhost — задаём при запуске
# ВАЖНО: при extract --layers --launcher файла app.jar НЕ создаётся —
# слои раскладываются как распакованная структура (BOOT-INF/lib, org/, BOOT-INF/classes).
# Поэтому запускаем класс-лаунчер напрямую (он же указан в Main-Class манифеста).
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "org.springframework.boot.loader.launch.JarLauncher"]
