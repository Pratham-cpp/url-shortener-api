# Build stage: has the JDK and Maven, is thrown away afterwards.
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
# Dependencies first: this layer is reused until pom.xml changes.
RUN ./mvnw -B -ntp -q dependency:go-offline
COPY src src
# Tests need Docker, and CI already ran them on this commit.
RUN ./mvnw -B -ntp -q package -DskipTests && mv target/url-shortener-api-*.jar app.jar

FROM eclipse-temurin:25-jre
RUN useradd --system --no-create-home app
USER app
WORKDIR /app
COPY --from=build /src/app.jar app.jar
# Sized for 512 MB: leave room beside the heap for threads and class data.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xss512k"
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8080
# exec form, so the JVM receives the stop signal and can shut down cleanly
ENTRYPOINT ["java", "-jar", "app.jar"]
