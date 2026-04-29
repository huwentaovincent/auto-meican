FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY pom.xml mvnw ./
COPY .mvn .mvn
RUN MAVEN_CONFIG= ./mvnw -q -DskipTests dependency:go-offline
COPY src src
RUN MAVEN_CONFIG= ./mvnw -q -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
RUN mkdir -p /app/data
COPY --from=build /workspace/target/auto-meican-*.jar /app/auto-meican.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/auto-meican.jar"]
