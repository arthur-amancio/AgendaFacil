# syntax=docker/dockerfile:1
FROM maven:3.9.11-eclipse-temurin-17-alpine AS java-build
WORKDIR /build
COPY pom.xml ./
COPY src ./src
RUN mvn -B -ntp -DskipTests package

FROM golang:1.26-alpine AS proxy-build
WORKDIR /build
COPY ops/render/proxy/ ./
RUN go test main.go main_test.go && CGO_ENABLED=0 go build -trimpath -o /render-proxy main.go

FROM eclipse-temurin:17-jre-noble
WORKDIR /app
COPY --from=java-build /build/target/agendafacil-pro-1.0.0.jar /app/agenda.jar
COPY --from=proxy-build /render-proxy /app/render-proxy
USER 10001:10001
EXPOSE 10000
ENTRYPOINT ["/app/render-proxy"]
