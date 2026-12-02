# ms-core — backend integral de OYL (Spring Boot + Kotlin + PostgreSQL)

Backend REST principal de OYL Frutos Secos. **La app Android lo usa por defecto**
(`USE_REMOTE_REPOSITORIES=true`) a través del `api-gateway` (`/api/v1/**`), con Room como
caché offline. Para volver al modo 100 % local: `oylUseRemote=false` en `local.properties`.

## Ejecutar

Con Docker (recomendado, desde la raíz del repo):
```bash
cp .env.example .env     # cambiar contraseñas y secretos
docker compose up --build
```

Sin Docker (requiere JDK 21 y un PostgreSQL con la base `oyl_core`):
```bash
cd backend/ms-core
DB_URL=jdbc:postgresql://localhost:5436/oyl_core DB_USERNAME=oyl_core DB_PASSWORD=... ./gradlew bootRun
./gradlew test           # PostgreSQL 16 embebido, no requiere Docker
```
- Base de datos: **PostgreSQL 16**, esquema versionado con **Flyway** (`src/main/resources/db/migration/V1__init_core.sql`);
  Hibernate solo valida (`ddl-auto: validate`). Ya no se usa H2 ni `/h2-console`.
- Datos semilla (admin demo, categorías, tiendas, 11 productos con QR `OYL-P-0001`…): una sola vez, desactivable con `OYL_DEMO_SEED=false`.
- Variables de entorno: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `OYL_JWT_SECRET` (≥32 caracteres,
  **obligatorio cambiar fuera de dev**), `OYL_ADMIN_PASSWORD`, `OYL_DEMO_SEED`, `OYL_UPLOADS_DIR`, `SERVER_PORT` (8084).

## Endpoints (`/api/v1`)
| Método | Ruta | Acceso |
|---|---|---|
| POST | `/auth/register`, `/auth/login` (alias o email + clave + rol) | público |
| GET | `/products?q=&categoryId=`, `/products/{id}`, `/products/by-qr/{code}`, `/stores` | público |
| POST/PUT/PATCH | `/products`, `/products/{id}`, `/products/{id}/active`, `/products/{id}/image` (multipart) | ADMINISTRADOR |
| POST | `/cart/validate`, `/orders` | autenticado |
| GET | `/orders`, `/orders/{id}` (cliente: solo los suyos; admin: todos) | autenticado |
| PATCH | `/orders/{id}/status` | ADMINISTRADOR |
| GET/POST | `/inventory?lowStock=`, `/inventory/movements` (idempotente por `localId`) | ADMINISTRADOR |
| GET/POST | `/notifications`, `/notifications/{id}/read`, `/devices/fcm-token` | autenticado |
| GET | `/actuator/health` | público |

Errores JSON `{code, message, details}`; stock insuficiente → **409 `STOCK_INSUFICIENTE`** con detalle por producto.

## Diseño
- JWT HS256 (Spring Security OAuth2 Resource Server + Nimbus), sesión stateless, BCrypt, claim `role` → `ROLE_*`.
- Pedido transaccional con bloqueo pesimista (`SELECT … FOR UPDATE` ordenado por id) → sin sobreventa (probado con pedidos simultáneos por la última unidad).
- Cancelar un pedido repone stock; transiciones de estado validadas.
- Push: `LoggingPushSender` simula FCM (solo log). **Pendiente:** Firebase Admin SDK con credenciales de servicio (paso manual, fuera del repo).
- Sin Swagger/OpenAPI en esta versión.
