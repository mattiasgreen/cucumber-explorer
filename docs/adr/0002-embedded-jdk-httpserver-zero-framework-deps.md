---
status: accepted
---

# Embedded JDK `HttpServer` and Pure-Java JSON Codec (Zero Framework Runtime Dependencies)

`cucumber-explorer` serves its Web UI and HTTP/SSE API over the JDK's built-in `com.sun.net.httpserver.HttpServer` (with virtual threads) and serializes JSON using a small internal pure-Java codec, shipping zero Spring Boot, Servlet, Jackson, or logging-framework runtime dependencies. The published library modules target **Java 21 LTS** bytecode (`--release 21`) while developing on JDK 25 LTS.

## Considered Options

- **Spring Boot + Jackson:** Familiar ergonomics and built-in JSON/SSE/actuator tooling, but introduces heavy transitive dependencies that frequently clash with consumer Cucumber-JVM test classpaths (different Spring Boot, Jackson, Servlet, or Logback versions) and slows container startup.
- **Embedded Jetty / Undertow + Jackson:** Lighter than Spring Boot, but still pulls Servlet and Jackson transitive dependencies onto consumer test classpaths.
- **JDK `HttpServer` + internal pure-Java JSON codec + zero-dep `cucumber-explorer-api` (chosen):** Zero transitive dependency clashes with any consumer suite (Spring, Quarkus, Micronaut, Guice, PicoContainer, or plain Java), sub-second startup, tiny container image, and direct alignment with `procomp`'s proven JDK `HttpServer` + SSE pattern.

## Consequences

- `cucumber-explorer-api` has zero transitive dependencies, making it safe to add to any consumer CI classpath.
- `cucumber-explorer` depends only on the JDK and Cucumber-JVM 7.x; optional logging integration (e.g., Logback) lives in a separate `cucumber-explorer-logback` module.
- The internal JSON codec is scoped strictly to `cucumber-explorer`'s own small DTO surface and tested at Level 1.
