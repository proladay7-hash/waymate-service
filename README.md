# ⚙️ WayMate Service (Backend Microservice)

[![Java](https://img.shields.io/badge/Java-21%20LTS-ED8B00.svg)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.1-6DB33F.svg)](https://spring.io/projects/spring-boot)
[![PostgreSQL](https://img.shields.io/badge/Database-PostgreSQL%2017-4169E1.svg)](https://www.postgresql.org/)
[![Spring Security](https://img.shields.io/badge/Security-Spring%20Security%20%2B%20JWT-6DB33F.svg)](https://spring.io/projects/spring-security)
[![WebSocket](https://img.shields.io/badge/Real--time-WebSocket-blue.svg)](https://spring.io/)
[![License](https://img.shields.io/badge/License-MIT-purple.svg)](LICENSE)

> Core REST and WebSocket backend service for the **WayMate** platform. Built with Java 21, Spring Boot, and **PostgreSQL** (JPA, Flyway) to power community friendships, vehicle telemetry, real-time messaging, and high-performance 10km radius emergency SOS dispatch.

---

## 🧭 Table of Contents

- [🏛️ Architectural Overview](#️-architectural-overview)
- [🗄️ Data Model and Transactions](#️-data-model-and-transactions)
- [🚀 Key Modules & Capabilities](#-key-modules--capabilities)
- [📡 WebSocket Real-Time Chat Engine](#-websocket-real-time-chat-engine)
- [🚨 Emergency SOS Radius Dispatch Engine](#-emergency-sos-radius-dispatch-engine)
- [🧩 Services and Modules](#-services-and-modules)
- [📂 Project Directory Structure](#-project-directory-structure)
- [📊 REST API Endpoints](#-rest-api-endpoints)
- [⚙️ Configuration & Environment Variables](#️-configuration--environment-variables)
- [🛠️ Build, Test & Run](#️-build-test--run)

---

## 🏛️ Architectural Overview

WayMate Service implements a clean, decoupled layered architecture:
```
Client Requests (HTTP / WebSocket)
               │
               ▼
┌──────────────────────────────────────────────┐
│  Security Layer (JWT Filter + CORS)          │
└──────────────────────┬───────────────────────┘
                       │
                       ▼
┌──────────────────────────────────────────────┐
│  Controller Layer (REST & WebSocket Handlers)│
└──────────────────────┬───────────────────────┘
                       │
                       ▼
┌──────────────────────────────────────────────┐
│  Service Layer (Business Logic & Algorithms) │
└──────────────────────┬───────────────────────┘
                       │
                       ▼
┌──────────────────────────────────────────────┐
│  Repository Layer (Spring Data JPA)          │
└──────────────────────┬───────────────────────┘
                       │
                       ▼
┌──────────────────────────────────────────────┐
│  PostgreSQL (schema owned by Flyway)         │
└──────────────────────────────────────────────┘
```

---

## 🗄️ Data Model and Transactions

```mermaid
erDiagram
    users ||--o{ vehicles : owns
    vehicles ||--o{ maintenance_histories : has
    maintenance_histories ||--o{ maintenances : contains
    users ||--o{ friendships : "asks / answers"
    users ||--o{ posts : writes
    posts ||--o{ post_comments : has
    posts ||--o{ post_likes : ""
    post_comments ||--o{ post_comment_likes : ""
    chat_rooms ||--o{ chat_room_members : ""
    chat_rooms ||--o{ messages : contains
    messages ||--o{ message_reads : ""
    users ||--o{ sos_requests : sends
    users ||--o{ notifications : receives
    users ||--o{ shared_routes : shares
    shared_routes ||--o{ route_follows : ""
    traffic_reports ||--o{ traffic_report_votes : ""
    users ||--o{ subscription_orders : pays
    users ||--o| premium_memberships : has
```

**Schema.** Flyway owns it: `src/main/resources/db/migration`. Hibernate only checks at the start that the entities fit (`ddl-auto: validate`). Change the schema with a new file (`V4__...sql`), never by editing an old one.

**Transactions.**
- `@Transactional` is on service methods that change more than one row, or read a row and change it depending on what they read.
- *Read, then change* locks the row first (`findByIdForUpdate`, `SELECT ... FOR UPDATE`). Lock before anything else reads the same row in that transaction: Hibernate would otherwise return the values from before the lock.
- *Create unless it exists* is protected by a unique constraint. A pair of riders (friendship, direct chat) is also locked with `PairLock`, because a row that does not exist yet cannot be locked.
- *Count something once* uses `INSERT ... ON CONFLICT DO NOTHING`, and counters are raised in the database.
- Redis, WebSocket and push must only learn about data that is really stored. `AfterCommit` runs cache changes after the commit. Notifications go through the outbox, see [Services and Modules](#-services-and-modules).

---

## 🧩 Services and Modules

```mermaid
flowchart LR
    App["App"] --> Gateway["gateway<br/>:8781"]
    Gateway -->|"/api/v1/notifications"| Notification["notification-service<br/>:8784"]
    Gateway -->|"everything else, /ws"| Service["waymate-service<br/>:8781"]
    Service -->|"change + message in one transaction"| DB[("PostgreSQL<br/>public.outbox")]
    Service -->|"OutboxRelay"| Kafka{{"Kafka"}}
    Kafka --> Notification
    Notification --> NDB[("PostgreSQL<br/>schema notification")]
    Notification -->|"open apps"| Redis["Redis Pub/Sub"] --> Service
    Notification -->|"phones"| Expo["Expo Push"]
```

| Topic | Content | Key |
| :--- | :--- | :--- |
| `waymate.notification.urgent` | SOS alerts, so they never wait behind likes | first recipient |
| `waymate.notification.requested` | Likes, comments, friends, trips, Premium | first recipient |
| `waymate.push.requested` | Chat messages, only shown on phones | chat room |
| `<topic>-dlt` | Messages that could not be handled | same |

**Nothing is lost, nothing is stored twice.**
- A message is written into the table `outbox` in the transaction of the change it reports, and removed after Kafka has it. While Kafka is down the app keeps working and messages wait.
- Kafka may deliver a message twice. `notification-service` stores its id in the same transaction as the notification and skips ids it knows.
- While its database is down, `notification-service` tries again until it works. A broken message moves to the `-dlt` topic and does not hold up the others.
- Live events and pushes are sent once, after the commit. If the server stops at that moment, the notification is still in the app.
- An SOS has `alerted_at`. Until it is set, `SosAlertService` tries again every 10 seconds.

**Look inside Kafka:** `docker compose --profile tools up -d kafka-ui`, then http://localhost:8785.

**Rules between modules** (`ModuleBoundariesTest` fails the build otherwise): only the listed dependencies, no cycles, and no module uses a repository of another one. That keeps the next extraction possible: `map` and `traffic` first, then `chat`.

**A module becomes a service** in the way notifications did: publish events instead of calling it, give it its own tables without foreign keys to others, let it copy its old data in its first migration, and change the path in `gateway/default.conf.template`.

---

## 🚀 Key Modules & Capabilities

### 1. 🔐 Security & Identity (`UserController`, `SecurityConfig`, `CurrentUserService`)
- **Every endpoint needs a login** (`Authorization: Bearer <token>`), except sign-up and sign-in, password reset, the trip list, Premium plans, media files, health and the payment webhook. The list is in `SecurityConfig`.
- **The user always comes from the token.** A `userId` in a request may be left out; the id of another rider is answered with 403.
- **Other riders see a public profile**: no email, phone number or position. Only an SOS shares the phone number and position of its sender.
- **3D garage**: open and free for every rider; `CUSTOM_GARAGE_ENABLED=false` closes it (403 `COMING_SOON`). Riders reach only their own drafts.
- **Stateless Authentication**: High-entropy JWT tokens with configurable expiration (default 24 hours).
- **Password Security**: Strong BCrypt hashing for all stored credentials.
- **Google sign-in runs on the server**, so the client secret never leaves it. The app sends the hash of a random verifier, opens the returned address and collects its session with the verifier; the result can be used once. Without `GOOGLE_REDIRECT_URI` Google returns through the Expo proxy, which is for development only.
- **Forgot Password Flow**: Secure 6-digit verification code delivered directly via **Jakarta Mail (SMTP)**.

### 2. 🏍️ Garage & Telemetry Engine (`VehicleController`, `MaintenanceController`)
- Complete CRUD operations for motorcycles and cars.
- Real-time Odometer (ODO) updates.
- Service history creation and calculation of upcoming maintenance due milestones.

### 3. 🚨 Emergency SOS & Radius Dispatch (`SosController`, `SosService`)
- Immediate storage of roadside breakdown incidents.
- Mathematical **Haversine formula** execution across active rider coordinates.
- Automatic creation and dispatch of high-priority emergency notifications to all riders within **10 km**.
- Endpoint to query detailed emergency info by ID (`GET /api/v1/sos/{id}`).
- Community status updates (`HELPING` by any rider, `RESOLVED` or `CANCELLED` only by the sender).

### 4. 💬 Real-Time Messenger & Read Receipts (`ChatController`, `ChatService`)
- 1-on-1 direct rooms and multi-rider group chats.
- WebSocket message broadcast and database persistence.
- Real-time unread counter per room and across all user rooms (`GET /api/v1/chat/unread-count`).
- Read receipt synchronization (`POST /api/v1/chat/rooms/{roomId}/read`).

### 5. 🔔 Notification System (`notification-service`)
- Stored once, then shown live in open apps (WebSocket) and on phones (Expo Push), with separate Android channels for SOS, chat and social news.
- The other modules only publish `NotificationRequested` or `PushRequested`.

---

## 📡 WebSocket Real-Time Chat Engine

- **Handshake Endpoint**: `ws://localhost:8781/ws/chat`
- **Login**: the token is sent as a WebSocket subprotocol, `new WebSocket(url, ['bearer', token])`. A connection without a valid token is refused, and closed with code 1008 when the token expires.
- **Format**: plain JSON packets with a `type`; no STOMP. The sender is always the user of the token.

| Direction | `type` | Purpose |
| :--- | :--- | :--- |
| App → server | `SEND_MESSAGE` | Sends a message to a room the user is a member of. |
| App → server | `PING` | Keeps the connection open; answered with `PONG`. |
| Server → app | `NEW_MESSAGE` | A message in one of the user's rooms. |
| Server → app | `NOTIFICATION` | A new in-app notification. |
| Server → app | `SOS_ALERT` | An SOS within 10 km. |
| Server → app | `ERROR` | The packet was refused. |

--- | :--- |
| `/topic/room.{roomId}` | Subscribes to all real-time incoming messages within a specific chat room. |
| `/topic/user.{userId}` | Personal channel for private alerts, typing status, and direct notifications. |
| `/topic/sos` | Broadcast channel for public emergency roadside alerts within community radius. |

---

## 🚨 Emergency SOS Radius Dispatch Engine

The SOS engine computes the great-circle distance between the emergency location and all registered riders using the **Haversine formula**:

$$\Delta\sigma = 2 \arcsin \left( \sqrt{\sin^2\left(\frac{\Delta\phi}{2}\right) + \cos(\phi_1)\cos(\phi_2)\sin^2\left(\frac{\Delta\lambda}{2}\right)} \right)$$

$$d = R \cdot \Delta\sigma$$

*(where $R = 6,371\text{ km}$, $\phi$ is latitude in radians, $\lambda$ is longitude in radians)*

Any active rider within $d \le 10.0\text{ km}$ receives an immediate notification with embedded GPS coordinates, bike details, and contact phone number.

---

## 📂 Project Directory Structure

```
waymate-service/
├── src/main/java/com/waymate/service/   # The main backend, one package per business module
│   ├── identity/                        # Accounts, sign-in, tokens; RiderDirectory for the other modules
│   ├── garage/                          # Motorcycles, maintenance, 3D garage
│   ├── social/                          # Posts, friends, trips
│   ├── chat/                            # Rooms, messages, WebSocket
│   ├── sos/                             # Emergency requests and alerts
│   ├── map/, traffic/                   # Search, routes, road warnings, rides
│   ├── premium/                         # Plans, orders, payments
│   ├── media/, agent/                   # Uploads, AI assistant
│   ├── notification/, outbox/           # Hands messages to notification-service through Kafka
│   └── common/                          # Settings, errors and helpers without business rules
├── src/main/resources/db/migration/     # Database schema (Flyway)
├── notification-service/                # Second service: stores and delivers notifications
└── gateway/                             # Nginx: one address for the app, port 8781
```

---

## 📊 REST API Endpoints

### 🔐 Authentication & Profile (`/api/v1/user`)
- `POST /api/v1/user/signup` - Register a new rider account.
- `POST /api/v1/user/signin` - Authenticate and return JWT token.
- `POST /api/v1/user/google/start`, `GET /api/v1/user/google/callback`, `POST /api/v1/user/google/finish` - Google sign-in.
- `POST /api/v1/user/forgot-password` - Request password reset verification code via email.
- `POST /api/v1/user/reset-password` - Reset password with verification code.
- `POST /api/v1/user/update-password` - Update password for authenticated user.
- `GET /api/v1/user/me` - Your own account.
- `GET /api/v1/user/{id}` - Public profile of a rider.

### 🏍️ Vehicles & Maintenance (`/api/v1/vehicle`, `/api/v1/maintenance`)
- `GET /api/v1/vehicle?userId={userId}` - List user's garage vehicles with maintenance logs.
- `POST /api/v1/vehicle?userId={userId}` - Add a new vehicle (brand, model, plate, ODO).
- `PUT /api/v1/vehicle` - Update vehicle details or current ODO.
- `DELETE /api/v1/vehicle/{id}` - Remove vehicle from garage.
- `POST /api/v1/maintenance?vehicleId={vehicleId}` - Log a completed service item.

### 🚨 Emergency SOS Roadside Assistance (`/api/v1/sos`)
- `POST /api/v1/sos` - Broadcast emergency roadside assistance (auto-dispatches to 10km radius).
- `GET /api/v1/sos/active?lat={lat}&lng={lng}` - Query nearby active SOS alerts.
- `GET /api/v1/sos/{id}` - Retrieve detailed emergency SOS information by ID.
- `PUT /api/v1/sos/{id}/status?status={HELPING|RESOLVED}` - Update assistance progress.

### 💬 Real-Time Chat & Rooms (`/api/v1/chat`)
- `GET /api/v1/chat/rooms?userId={userId}` - List user's active chat conversations.
- `POST /api/v1/chat/rooms/direct` - Get or create a 1-on-1 direct room between two riders.
- `POST /api/v1/chat/rooms/group` - Create a multi-rider convoy group chat.
- `GET /api/v1/chat/rooms/{roomId}/messages` - Fetch paginated message history.
- `POST /api/v1/chat/rooms/{roomId}/read?userId={userId}` - Mark room messages as read.
- `GET /api/v1/chat/unread-count?userId={userId}` - Get total count of unread messages.

### 🗺️ Map (`/api/v1/map`)
- `POST /api/v1/map/directions` - Routes with alternatives and turn-by-turn steps.
- `GET /api/v1/map/search`, `GET /api/v1/map/places` - Search, and places by type in the visible area.
- `GET|POST /api/v1/map/routes`, `GET /api/v1/map/routes/mine`, `GET|DELETE /api/v1/map/routes/{id}`, `POST /api/v1/map/routes/{id}/follow` - Routes shared by riders.

### 🔔 Notifications (`/api/v1/notifications`)
- `GET /api/v1/notifications?userId={userId}` - Fetch user's in-app notifications.
- `GET /api/v1/notifications/unread-count?userId={userId}` - Get unread notification badge count.
- `POST /api/v1/notifications/{id}/read` - Mark single notification as read.
- `POST /api/v1/notifications/read-all?userId={userId}` - Mark all notifications as read.

---

## ⚙️ Configuration & Environment Variables

`application.yaml` holds the settings of every environment; `application-dev.yaml`, `-qa` and `-prod` only the differences. On your own computer, private values can also be in `application-local.yaml`, which git ignores.

| Variable | Default Value | Description |
| :--- | :--- | :--- |
| `server.port` | `8781` | HTTP port for REST and WebSocket connections. |
| `POSTGRES_HOST`, `POSTGRES_PORT` | `127.0.0.1`, `5432` | PostgreSQL server. |
| `POSTGRES_DB`, `POSTGRES_USER` | `waymate` | Database and user. |
| `POSTGRES_PASSWORD` | `waymate` | Required in production, which has no default. |
| `KAFKA_BOOTSTRAP_SERVERS` | `127.0.0.1:9092` | Kafka. While it cannot be reached, only notifications wait. |
| `POSTGRES_POOL_SIZE` | `15` | Connections per instance. All instances together must stay below `max_connections` (100). |
| `JWT_SECRET` | none | Signs the login tokens; at least 32 random characters. Without it, or with the old published default, a random key is made at every start and everyone has to sign in again. |
| `MAIL_USERNAME` | none | SMTP username for password reset emails. |
| `MAIL_PASSWORD` | none | SMTP app password for Google Mail. |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | none | OAuth client for Google sign-in. |
| `GOOGLE_REDIRECT_URI` | none | qa and production: `https://<host>/api/v1/user/google/callback`, also registered in the Google Cloud console. |
| `CORS_ALLOWED_ORIGINS` | localhost | Web addresses that may use the server, comma-separated. Required in qa and production. |
| `AI_AGENT_URL` | `http://localhost:8000` | Address of `waymate-agent` service. |
| `AGENT_API_KEY` | none | Shared with `waymate-agent`, so it accepts the API description sent at startup. |
| `PUSH_ENABLED`, `EXPO_ACCESS_TOKEN` | `true`, none | For `notification-service`: push notifications through Expo. The token is only needed with "Enhanced Security for Push Notifications". |
| `TRAFFIC_PREMIUM_REQUIRED` | `false` | `false`: traffic warnings are free. `true`: they need WayMate Premium. The 3D garage is always free. |
| `CUSTOM_GARAGE_ENABLED` | `true` | `false` closes the 3D garage. |
| `ROUTING_URL`, `MAP_SEARCH_URL` | public servers | Valhalla and Photon. Host your own for production. |
| `PREMIUM_PRICE_MONTHLY`, `PREMIUM_PRICE_YEARLY` | `29000`, `290000` | Premium prices in VND. |
| `PREMIUM_BANK_CODE`, `PREMIUM_BANK_ACCOUNT`, `PREMIUM_BANK_ACCOUNT_NAME` | none | Account shown in the VietQR code. |
| `SEPAY_WEBHOOK_SECRET` or `SEPAY_API_KEY` | none | Proves that a payment webhook comes from SePay. Without either, all are refused. |
| `PREMIUM_DEV_MODE` | `false` | `true` lets the app confirm its own payment. For local testing only. |
| `OVERPASS_URLS` | two public servers | Map data servers for traffic warnings, comma-separated. |

Keep real values in `.env` (see `.env.example`), never in a committed file. The traffic warnings are explained in `docs/canh-bao-giao-thong.md`, next to this repository.

---

## 🛠️ Build, Test & Run

### Option A: Everything in Docker (recommended)
Stand in the folder above this repository, where `docker-compose.yml` is, and set `JWT_SECRET` in `.env`:
```bash
docker compose up -d --build
```
The app uses http://localhost:8781, the gateway. `waymate-service` itself is on http://localhost:8783, only from this computer.

### Option B: One service in your IDE, the rest in Docker
```powershell
docker compose up -d
docker compose stop waymate-service
$env:GATEWAY_SERVICE_URL = "http://host.docker.internal:8786"   # the gateway now asks your IDE
docker compose up -d --no-deps gateway
$env:SERVER_PORT = "8786"; $env:JWT_SECRET = "<the value in .env>"
cd waymate-service; .\mvnw.cmd spring-boot:run
```

### Tests
```bash
./mvnw verify                               # and the same in notification-service
RUN_INTEGRATION_TESTS=true ./mvnw verify    # also with a real PostgreSQL, Redis and Kafka; writes test data
```

### 3. Interactive API Documentation (Swagger)
Once started, navigate to:
```
http://localhost:8783/swagger-ui.html
```

---

## 📄 License

MIT License for the source code; 3D models, map data and brands: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Engineered with ❤️ for the adventure riding community.
