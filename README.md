# OYL Frutos Secos

App Android (Kotlin + Jetpack Compose) y backend de microservicios en **Kotlin + Spring Boot**
con Spring Cloud (Eureka + API Gateway), una base **PostgreSQL por microservicio**, Flyway y JWT.

## Arquitectura

```
                     ┌──────────────────────────┐
 App Android ──────▶ │ api-gateway :8080        │  /api/v1/**  (único punto de entrada)
 Retrofit + OkHttp   └────────────┬─────────────┘
                                  │  lb://  (Eureka :8761)
     ┌──────────────┬─────────────┼───────────────┬───────────────────┐
     ▼              ▼             ▼               ▼                   │
 ms-usuarios    ms-productos   ms-ventas     ms-notificaciones   eureka-server
   :8081          :8082          :8083           :8084              :8761
     │              │             │               │
 PostgreSQL     PostgreSQL     PostgreSQL     PostgreSQL     (una instancia por servicio)
   :5433          :5434          :5435           :5436
```

- **ms-usuarios**: registro, login (emite el JWT HS256) y perfil.
- **ms-productos**: catálogo, categorías, tiendas, QR, inventario e imágenes. Reserva stock con bloqueo pesimista.
- **ms-ventas**: validación del carrito y pedidos. Al crear un pedido reserva stock en
  ms-productos; si algo falla, lo libera. Al cancelar, devuelve el stock.
- **ms-notificaciones**: avisos in-app (pedido nuevo, cambio de estado, stock bajo) y tokens de dispositivo.
- Los servicios se llaman entre sí por `/internal/**` con el header `X-Internal-Token`.
  El gateway **no** enruta `/internal/**`.
- Todos los errores son JSON: `{"code": "...", "message": "...", "details": ...}`.
  Por ejemplo: `VALIDATION_ERROR` (details = campo → mensaje), `STOCK_INSUFICIENTE`
  (details = productos), `ALIAS_TAKEN`, `INVALID_CREDENTIALS`, `UNAUTHORIZED` o `SERVICE_UNAVAILABLE`.

## Cómo ejecutar el backend

Requisitos: Docker Desktop (o Docker Engine con Compose v2).

```bash
cp .env.example .env          # Windows: copy .env.example .env
#   editar .env y cambiar TODOS los valores "cambiar-..."
docker compose up --build --remove-orphans
```

El primer build compila todo con Maven dentro de Docker y tarda unos minutos.
Cuando `oyl-api-gateway` aparece como *healthy*, ya está listo:

```bash
docker compose ps
curl http://localhost:8080/actuator/health
curl http://localhost:8761                    # panel de Eureka (5 servicios registrados)
```

- `docker compose down` detiene los contenedores y **conserva** los datos.
- `docker compose down -v` detiene los contenedores y **borra** los datos.

Los volúmenes nuevos se llaman `*_v2`, así que el backend anterior no choca con las nuevas migraciones.

Con `OYL_DEMO_SEED=true`, el sistema siembra datos la primera vez:
- 3 categorías, 3 tiendas y 11 productos (QR `OYL-P-0001`…`OYL-P-0011`).
- El administrador `admin` (`admin@admin.cl`), con la clave de `OYL_ADMIN_PASSWORD`.

Si `OYL_ADMIN_PASSWORD` está vacía, el administrador no se crea.

### Endpoints (todos por `http://localhost:8080/api/v1`)

| Método y ruta | Servicio | Acceso |
|---|---|---|
| `POST /auth/register` → 201 `{token, user}` | usuarios | público |
| `POST /auth/login` `{login, password, role}` → `{token, user}` | usuarios | público |
| `GET /users/me`, `PUT /users/me` | usuarios | sesión |
| `GET /users` | usuarios | admin |
| `GET /products?category=&q=&active=`, `GET /products/{id}`, `GET /products/by-qr/{code}` | productos | público |
| `GET /categories`, `GET /stores` | productos | público |
| `POST /products`, `PUT /products/{id}`, `PATCH /products/{id}/active`, `POST /products/{id}/image` | productos | admin |
| `GET /inventory?lowStock=`, `POST /inventory/movements` (idempotente por `localId`) | productos | admin |
| `POST /cart/validate` → `{valid, subtotal, shipping, total, issues}` | ventas | sesión |
| `POST /orders` | ventas | cliente |
| `GET /orders?status=`, `GET /orders/{id}` | ventas | sesión (el cliente ve solo los suyos) |
| `PATCH /orders/{id}/status` | ventas | admin |
| `GET /notifications`, `POST /notifications/{id}/read`, `POST /notifications/read-all` | notificaciones | sesión |
| `POST /devices/fcm-token` | notificaciones | sesión |

Reglas: el envío cuesta $2.500 y es gratis desde $25.000. Los pedidos se numeran `OYL-000001` y
los estados avanzan `PENDIENTE_VALIDACION → CONFIRMADO → PREPARADO → ENTREGADO`
(se puede cancelar antes de la entrega). Los pedidos con despacho exigen una dirección en el perfil.

## Cómo se conecta la app

- Toda la comunicación usa **Retrofit + OkHttp** con una sola interfaz,
  `data/remote/api/OylApi.kt`, y DTOs `kotlinx.serialization` iguales al JSON del backend.
  Hilt la arma en `core/di/NetworkModule.kt`. `AuthInterceptor` agrega `Authorization: Bearer <jwt>`.
- La base URL es `http://<host>:8080/api/v1/`, es decir, siempre el API Gateway. El host se configura en `local.properties`:

| Dispositivo | Configuración |
|---|---|
| Emulador | nada (por defecto usa `10.0.2.2`) |
| Teléfono por USB | `oylDevHost=localhost` en `local.properties` y `adb reverse tcp:8080 tcp:8080` |
| Teléfono por WiFi | `oylDevHost=192.168.x.x` (IP del computador con Docker) |

- **Registro y login siempre requieren el backend.** Sin servidor no se crea una cuenta
  local ni se inicia sesión: la pantalla muestra "Sin conexión" (solo ante un fallo de red
  o un timeout). Si la app se reabre con una sesión ya guardada, esa sesión se restaura
  y la caché local sigue disponible; no es un login offline.
- **Mensajes de error reales:** "Sin conexión" aparece solo ante un fallo de red o un timeout.
  Si el servidor responde con un error (400, 401, 409, 503…), la app muestra su `message`.
- **Room funciona como caché.** El catálogo, las tiendas, los pedidos y los avisos se sincronizan al abrir la app,
  al iniciar sesión y cada 45 s. Crear o cambiar pedidos exige conexión.
  Los movimientos de inventario sin red quedan en cola y se reenvían solos.
- En **Perfil → Servidor y base de datos** se comprueba el gateway y cada microservicio a través de él.
- `oylUseRemote=false` (en `local.properties`) activa el modo 100 % local, sin backend.

## Pruebas y cobertura

**Backend** (JaCoCo exige ≥ 80 % de líneas en cada módulo; el build falla si baja):

```bash
cd backend
./mvnw verify          # Windows: mvnw.cmd verify
# informe: backend/<módulo>/target/site/jacoco/index.html
```

Las pruebas usan PostgreSQL real embebido (Zonky), no H2, y no necesitan Docker.

**App** (Kover, solo pruebas unitarias JVM/Robolectric):

```bash
./gradlew :app:testDebugUnitTest :app:koverVerifyDebug :app:koverHtmlReportDebug
# informe: app/build/reports/kover/htmlDebug/index.html
```

- **Qué mide Kover:** `data.*` (Retrofit, repositorios, Room, sincronización), `domain.*`,
  `core.util.*` y todas las clases `*ViewModel`. `koverVerifyDebug` exige ≥ 80 % de líneas.
- **Qué queda fuera:**
  - la UI Compose (pantallas, componentes, tema y navegación), que se prueba con `AppSmokeTest`;
  - el código generado por Hilt, Room y kotlinx.serialization (`*_Impl`, `*_Factory`, `Hilt_*`, `*$$serializer`);
  - las funciones `@Composable`;
  - las clases de arranque de Android (`MainActivity` y `OylApplication`).
- **Pruebas de la capa remota:** ejercitan Retrofit y OkHttp reales contra `MockWebServer`.
