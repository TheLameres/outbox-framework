# syntax=docker/dockerfile:1

# ─────────────────────────────────────────────────────────────────────────────
# Один Dockerfile на оба приложения примера: payment-service и provider-simulator.
# Отличаются только build-arg MODULE_PATH.
#
# Контекст сборки — корень репозитория (../.. от docker-compose.yml): приложения
# зависят от модулей TxBox и txbox-payment-domain, которые собираются из исходников
# через -am. Перед изменением списка модулей в txbox-examples/pom.xml проверьте,
# что все дочерние pom.xml реактора копируются ниже — иначе Maven не построит
# граф проектов ещё до начала компиляции.
# ─────────────────────────────────────────────────────────────────────────────

ARG MAVEN_IMAGE=maven:3.9.16-eclipse-temurin-25-noble
ARG JRE_IMAGE=eclipse-temurin:25-jre-alpine

# ── Stage 1: сборка ──────────────────────────────────────────────────────────
FROM ${MAVEN_IMAGE} AS build

WORKDIR /workspace

# Сначала только pom'ы: слой зависимостей переиспользуется между сборками.
COPY pom.xml lombok.config ./
COPY txbox-core/pom.xml txbox-core/
COPY txbox-jpa/pom.xml txbox-jpa/
COPY txbox-kafka/pom.xml txbox-kafka/
COPY txbox-rabbitmq/pom.xml txbox-rabbitmq/
COPY txbox-producer/pom.xml txbox-producer/
COPY txbox-producer/txbox-producer-api/pom.xml txbox-producer/txbox-producer-api/
COPY txbox-producer/txbox-producer-jpa/pom.xml txbox-producer/txbox-producer-jpa/
COPY txbox-producer/txbox-producer-kafka/pom.xml txbox-producer/txbox-producer-kafka/
COPY txbox-producer/txbox-producer-rabbitmq/pom.xml txbox-producer/txbox-producer-rabbitmq/
COPY txbox-producer/txbox-producer-rabbitmq-starter/pom.xml txbox-producer/txbox-producer-rabbitmq-starter/
COPY txbox-producer/txbox-producer-core-starter/pom.xml txbox-producer/txbox-producer-core-starter/
COPY txbox-producer/txbox-producer-kafka-starter/pom.xml txbox-producer/txbox-producer-kafka-starter/
COPY txbox-consumer/pom.xml txbox-consumer/
COPY txbox-consumer/txbox-consumer-api/pom.xml txbox-consumer/txbox-consumer-api/
COPY txbox-consumer/txbox-consumer-jpa/pom.xml txbox-consumer/txbox-consumer-jpa/
COPY txbox-consumer/txbox-consumer-kafka/pom.xml txbox-consumer/txbox-consumer-kafka/
COPY txbox-consumer/txbox-consumer-rabbitmq/pom.xml txbox-consumer/txbox-consumer-rabbitmq/
COPY txbox-consumer/txbox-consumer-rabbitmq-starter/pom.xml txbox-consumer/txbox-consumer-rabbitmq-starter/
COPY txbox-consumer/txbox-consumer-core-starter/pom.xml txbox-consumer/txbox-consumer-core-starter/
COPY txbox-consumer/txbox-consumer-kafka-starter/pom.xml txbox-consumer/txbox-consumer-kafka-starter/
COPY txbox-examples/pom.xml txbox-examples/
COPY txbox-examples/txbox-full-example/pom.xml txbox-examples/txbox-full-example/
COPY txbox-examples/txbox-coffeeshop-example/pom.xml txbox-examples/txbox-coffeeshop-example/
COPY txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-domain/pom.xml txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-domain/
COPY txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/pom.xml txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/
COPY txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-order-service/pom.xml txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-order-service/
COPY txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-inventory-service/pom.xml txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-inventory-service/
COPY txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-barista-service/pom.xml txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-services/txbox-coffeeshop-barista-service/
COPY txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-ui/pom.xml txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-ui/
COPY txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-ui/txbox-coffeeshop-admin-ui-service/pom.xml txbox-examples/txbox-coffeeshop-example/txbox-coffeeshop-ui/txbox-coffeeshop-admin-ui-service/
COPY txbox-examples/txbox-payment-example/pom.xml txbox-examples/txbox-payment-example/
COPY txbox-examples/txbox-payment-example/txbox-payment-domain/pom.xml txbox-examples/txbox-payment-example/txbox-payment-domain/
COPY txbox-examples/txbox-payment-example/txbox-payment-provider-api/pom.xml txbox-examples/txbox-payment-example/txbox-payment-provider-api/
COPY txbox-examples/txbox-payment-example/txbox-payment-service/pom.xml txbox-examples/txbox-payment-example/txbox-payment-service/
COPY txbox-examples/txbox-payment-example/txbox-payment-provider-simulator/pom.xml txbox-examples/txbox-payment-example/txbox-payment-provider-simulator/
COPY txbox-examples/txbox-payment-example/txbox-payment-api/pom.xml txbox-examples/txbox-payment-example/txbox-payment-api/
COPY txbox-examples/txbox-payment-example/txbox-payment-ui/pom.xml txbox-examples/txbox-payment-example/txbox-payment-ui/

RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -N install

# Исходники модулей, нужных для -am сборки обоих приложений.
COPY txbox-core/src txbox-core/src
COPY txbox-jpa/src txbox-jpa/src
COPY txbox-kafka/src txbox-kafka/src
COPY txbox-producer/txbox-producer-api/src txbox-producer/txbox-producer-api/src
COPY txbox-producer/txbox-producer-jpa/src txbox-producer/txbox-producer-jpa/src
COPY txbox-producer/txbox-producer-kafka/src txbox-producer/txbox-producer-kafka/src
COPY txbox-producer/txbox-producer-core-starter/src txbox-producer/txbox-producer-core-starter/src
COPY txbox-producer/txbox-producer-kafka-starter/src txbox-producer/txbox-producer-kafka-starter/src
COPY txbox-consumer/txbox-consumer-api/src txbox-consumer/txbox-consumer-api/src
COPY txbox-consumer/txbox-consumer-jpa/src txbox-consumer/txbox-consumer-jpa/src
COPY txbox-consumer/txbox-consumer-kafka/src txbox-consumer/txbox-consumer-kafka/src
COPY txbox-consumer/txbox-consumer-core-starter/src txbox-consumer/txbox-consumer-core-starter/src
COPY txbox-consumer/txbox-consumer-kafka-starter/src txbox-consumer/txbox-consumer-kafka-starter/src
COPY txbox-examples/txbox-payment-example/txbox-payment-domain/src txbox-examples/txbox-payment-example/txbox-payment-domain/src
COPY txbox-examples/txbox-payment-example/txbox-payment-provider-api/src txbox-examples/txbox-payment-example/txbox-payment-provider-api/src
COPY txbox-examples/txbox-payment-example/txbox-payment-service/src txbox-examples/txbox-payment-example/txbox-payment-service/src
COPY txbox-examples/txbox-payment-example/txbox-payment-provider-simulator/src txbox-examples/txbox-payment-example/txbox-payment-provider-simulator/src
COPY txbox-examples/txbox-payment-example/txbox-payment-api/src txbox-examples/txbox-payment-example/txbox-payment-api/src
COPY txbox-examples/txbox-payment-example/txbox-payment-ui/src txbox-examples/txbox-payment-example/txbox-payment-ui/src

ARG MODULE_PATH
RUN --mount=type=cache,target=/root/.m2 \
    --mount=type=cache,target=/root/.vaadin \
    test -n "${MODULE_PATH}" || (echo "MODULE_PATH build-arg is required" && exit 1) && \
    mvn -B -q -pl "${MODULE_PATH}" -am -DskipTests package && \
    if [ -f "${MODULE_PATH}/target/app.jar" ]; then \
      cp "${MODULE_PATH}/target/app.jar" /workspace/service.jar; \
    else \
      find "${MODULE_PATH}/target" -maxdepth 1 -name '*.jar' ! -name '*.original' -exec cp {} /workspace/service.jar \; ; \
    fi

# ── Stage 2: рантайм ─────────────────────────────────────────────────────────
FROM ${JRE_IMAGE}

RUN addgroup -S app && adduser -S -G app app

WORKDIR /app
COPY --from=build /workspace/service.jar /app/app.jar

USER app
EXPOSE 8080

ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
