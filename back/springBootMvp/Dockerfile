FROM eclipse-temurin:21-jdk AS build

WORKDIR /app

COPY . .

RUN sh ./gradlew clean bootJar --no-daemon


FROM eclipse-temurin:21-jre

WORKDIR /app

COPY --from=build /app/build/libs/*.jar app.jar

EXPOSE 10000

CMD ["java", "-jar", "app.jar"]
