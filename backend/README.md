# Backend OYL Frutos Secos (Kotlin + Spring Boot)

El cómo ejecutar, los endpoints y la cobertura están en el [README principal](../README.md).

| Módulo | Puerto | Contenido |
|---|---|---|
| `oyl-common` | — | Librería compartida. Errores JSON `{code,message,details}`, seguridad JWT (HS256), token interno y clientes REST entre servicios |
| `eureka-server` | 8761 | Descubrimiento de servicios |
| `api-gateway` | 8080 | Spring Cloud Gateway: enruta `/api/v1/**` por Eureka (`lb://`), CORS y errores JSON (404/503/504) |
| `ms-usuarios` | 8081 | Cuentas, login y perfil. Base `oyl_usuarios` |
| `ms-productos` | 8082 | Catálogo, inventario, tiendas e imágenes. Base `oyl_productos` |
| `ms-ventas` | 8083 | Carrito y pedidos (saga reservar → guardar → liberar si falla). Base `oyl_ventas` |
| `ms-notificaciones` | 8084 | Avisos y tokens de dispositivo (el push queda simulado en el log). Base `oyl_notificaciones` |

- **Versiones:** Spring Boot 4.2.0, Spring Cloud 2026.0.0, Kotlin 2.4.21 y Java 21.
- **Esquemas:** cada servicio tiene su esquema Flyway en `src/main/resources/db/migration`.
- **Sin Docker:** cada servicio lee `SERVER_PORT`, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`,
  `OYL_JWT_SECRET`, `OYL_INTERNAL_TOKEN` y `EUREKA_URI` (ver `.env.example`).

```bash
./mvnw install -DskipTests        # compila oyl-common y los módulos
./mvnw -pl ms-usuarios spring-boot:run
```
