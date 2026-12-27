FROM eclipse-temurin:17-jre
WORKDIR /app
COPY target/nodo-coordinacion-0.1.0.jar app.jar
RUN mkdir -p /app/replica/data && touch /app/replica/data/.init && chown -R 10001:10001 /app/replica
USER 10001
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/app.jar"]
