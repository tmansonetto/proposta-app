# Imagem apenas com o runtime do Java 25 (JRE): menor que a JDK, que so e necessaria para compilar
FROM eclipse-temurin:25-jre
LABEL authors="thiag"

WORKDIR /app

# Roda a aplicacao com um usuario sem privilegios de root
RUN groupadd --system spring && useradd --system --gid spring spring

# JAR gerado por "mvnw package" (deve ser executado antes do "docker build")
COPY --chown=spring:spring target/proposta-app-*.jar app.jar

USER spring

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
