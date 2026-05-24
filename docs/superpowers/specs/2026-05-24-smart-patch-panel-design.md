# Smart Patch Panel Phase 1 Design

## Goal

Create a runnable front-end/back-end separated management system named `smart-patch-panel` for smart patch panel asset management, covering authentication, basic infrastructure assets, visual rack/map workflows, link tracing, and deployment through Docker Compose.

## Scope

Phase 1 ships a complete management-console baseline:

- JWT login and authenticated REST API access.
- Basic CRUD for users, buildings, floors, rooms, racks, devices, ports, information points, and links.
- Floor map upload and coordinate marking for information points.
- 42U rack visualization using device `startU` and `uHeight`.
- Link tracing from an information point or port by traversing configured link edges.
- Dashboard statistics for main asset totals.
- PostgreSQL schema managed by Flyway, Redis configured for caching readiness, and a storage service interface with local upload implementation plus reserved MinIO configuration.

## Architecture

The backend is a Spring Boot 3 application on Java 17. It uses Spring Security with a stateless JWT filter, MyBatis-Plus mappers for persistence, PostgreSQL as the primary database, Redis connection configuration, and Flyway migrations. CRUD controllers expose RESTful endpoints under `/api`.

The frontend is a Vue 3 + TypeScript + Vite application. It uses Element Plus for management UI, Pinia for authentication state, Vue Router for guarded admin routes, and Axios for API calls. Shared CRUD pages use one configurable component, while map marking, rack visualization, link tracing, and dashboard pages are custom.

Docker Compose starts PostgreSQL, Redis, MinIO, backend, frontend, and a public Nginx gateway. The gateway proxies `/api` and `/uploads` to the backend and all other traffic to the frontend container.

## Data Model

Primary entities:

- `app_user`: login account, display name, role, and active status.
- `buildings`, `floors`, `rooms`: physical location hierarchy.
- `racks`, `devices`, `ports`: cabinet and network equipment inventory.
- `info_points`: room/floor information points with optional map coordinates.
- `links`: graph edges connecting ports and information points.
- `map_assets`: uploaded floor base maps.

## API Shape

Authentication:

- `POST /api/auth/login`
- `GET /api/auth/me`

CRUD resources:

- `/api/users`
- `/api/buildings`
- `/api/floors`
- `/api/rooms`
- `/api/racks`
- `/api/devices`
- `/api/ports`
- `/api/info-points`
- `/api/links`

Special resources:

- `GET /api/dashboard/summary`
- `POST /api/maps/upload`
- `GET /api/maps`
- `GET /api/racks/{id}/visualization`
- `GET /api/links/trace?type=INFO_POINT&id=1`

## Error Handling

Backend controllers return regular HTTP statuses. Security rejects unauthenticated requests with `401`. The frontend Axios interceptor clears invalid sessions and redirects to login on `401`.

## Testing And Verification

The first verification target is structural: generated code, routes, SQL, and deployment files are present. Where local dependencies are available, run backend tests/build and frontend type/build checks. Docker startup is documented for full environment verification.
