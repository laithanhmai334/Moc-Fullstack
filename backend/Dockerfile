FROM maven:3.9.11-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B dependency:go-offline
COPY src src
RUN mvn -B package -DskipTests
FROM eclipse-temurin:17-jre
WORKDIR /app
RUN groupadd --system moc && useradd --system --gid moc moc
RUN install -d -o moc -g moc /app/uploads/product-images
COPY --from=build /app/target/moc-api-1.0.0.jar app.jar
USER moc
EXPOSE 8080
ENTRYPOINT ["java","-jar","app.jar"]
