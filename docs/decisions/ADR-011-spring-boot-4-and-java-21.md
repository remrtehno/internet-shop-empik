# ADR-011: Spring Boot 4.2 targeting Java 21

Status: accepted

## Context

The specification asks for Java 21 and Spring Boot. On the development machine only a JDK 25 installation was usable
(the `temurin-21` directory was empty), and Spring Initializr offered only Spring Boot 4.x; the 3.5 line had reached
end of open-source support.

## Decision

* Spring Boot 4.2.0 (Spring Framework 7.1, Hibernate 7, Jackson 3, Flyway 12, JUnit 6, Testcontainers 2).
* Compile with `java.version=21` (`--release 21`), so the code uses only Java 21 APIs, even when built on JDK 25.
* Docker images build and run on Eclipse Temurin 21 (`eclipse-temurin:21-jdk` / `21-jre-alpine`).

## Consequences

* Jackson 3 package names (`tools.jackson.databind.*`; annotations stay in `com.fasterxml.jackson.annotation`).
* Spring Boot 4 module names in tests (`org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc`).
* Verified: backend tests run on JDK 25 with `--release 21`; the container image runs on JRE 21
  (`docker compose up --build`).

## When to revisit

If the target environment mandates Spring Boot 3.x, the code would need the Jackson 2 package names and the older
test auto-configuration packages; the domain and SQL code are version-independent.
