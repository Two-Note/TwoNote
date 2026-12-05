# TwoNote Sync Server

Ktor-based backend for TwoNote. Its sole responsibility is authenticating users via OIDC JWTs and storing/serving end-to-end encrypted (E2EE) sync state: user keypair blobs, workspaces, note metadata, encrypted CRDT delta logs, and presigned S3 URLs for CRDT snapshots and binary workspace files.

The server never sees plaintext note content, plaintext file bytes, or unencrypted symmetric keys.

---

## Architecture

```
server/src/main/kotlin/org/twonote/
├── Application.kt          # Entry point, .env loader, Ktor module wiring
├── config/
│   └── ServerConfig.kt     # Env / system-property configuration
├── auth/                   # OIDC discovery & PKCE helpers
├── plugins/                # Ktor HTTP/CORS, JWT auth, JSON, StatusPages
├── db/
│   ├── DatabaseFactory.kt  # HikariCP + Flyway migration runner
│   └── tables/             # Exposed table definitions
├── repositories/           # Repository interfaces + Exposed implementations
├── s3/
│   ├── ObjectStorageClient.kt
│   └── GarageS3Client.kt   # AWS S3 SDK wrapper for Garage presigned URLs
└── routes/                 # Ktor route handlers + RouteHelpers
```

### Configuration

`Application.kt` loads `docker/garage.generated.env` and `docker/.env` into JVM system properties (real process environment variables always win), then builds `ServerConfig.fromEnvironment()`:

| Variable | Default | Description |
|---|---|---|
| `SERVER_HOST` | `0.0.0.0` | Bind host |
| `SERVER_PORT` | `8081` | Bind port |
| `DB_URL` | `jdbc:postgresql://localhost:5432/twonote` | PostgreSQL JDBC URL |
| `DB_USER` | `twonote` | Database user |
| `DB_PASSWORD` | `twonote` | Database password |
| `DB_POOL_SIZE` | `10` | HikariCP max pool size |
| `OIDC_ISSUER` | `http://localhost:9400/default` | Internal OIDC issuer URL |
| `OIDC_EXTERNAL_ISSUER` | *(same as `OIDC_ISSUER`)* | Public OIDC issuer URL rewritten in `/auth/config` |
| `OIDC_CLIENT_ID` | `twonote-dev` | OAuth 2.0 client ID |
| `OIDC_SCOPES` | `openid,profile,email` | Comma-separated OAuth scopes |
| `S3_ENDPOINT` | `http://localhost:3900` | Internal S3/Garage endpoint for signing |
| `S3_EXTERNAL_ENDPOINT` | *(same as `S3_ENDPOINT`)* | External S3 origin rewritten in presigned URLs |
| `S3_BUCKET` | `twonote` | S3 bucket name |
| `S3_ACCESS_KEY` | `twonote-access-key` | S3 access key |
| `S3_SECRET_KEY` | `twonote-secret-key` | S3 secret key |

---

## Database & Migrations

Flyway owns all DDL under `server/src/main/resources/db/migration/`:
- `V1__init.sql` — `users`, `user_keys`, `workspaces`, `workspace_members`, `workspace_keys`, `workspace_files`, `notes`, `note_keys`, `note_updates`, `note_snapshots`.
- `V2__sync_constraints_and_snapshot_confirmation.sql` — adds `UNIQUE (note_id, seq)` on `note_updates` and `confirmed_at` on `note_snapshots`.

---

## E2EE & Sync Model

1. **User Keys**: Each user generates an RSA-OAEP 2048-bit keypair client-side, wraps the private key with a PBKDF2-derived AES-256-GCM key (plus a recovery-wrapped copy), and stores the blobs via `/user/keys`.
2. **Notes & CRDT Deltas**:
   - Each note has a random 256-bit AES-GCM key wrapped with the user's RSA public key (`note_keys`).
   - Edits are encoded as Yrs CRDT deltas, encrypted with the note key, and appended to `note_updates` with a monotonically increasing `seq` per note.
   - `NoteUpdateRepository.push` locks the parent `notes` row (`FOR UPDATE`) and computes `MAX(seq) + 1` in SQL.
3. **Snapshots (S3)**:
   - Clients compact history using a two-phase protocol: `POST /notes/{noteId}/snapshot/prepare` (allocates `snapshotId` and presigned PUT URL with `confirmed_at = NULL`) → client uploads encrypted snapshot directly to S3 → `POST /notes/{noteId}/snapshot/confirm` (sets `seq_up_to` and `confirmed_at`).
   - `GET /notes/{noteId}/snapshot` only returns confirmed snapshots (`confirmed_at IS NOT NULL`).
4. **Workspace Binary Files (S3)**:
   - Non-note files share a per-workspace AES-256-GCM key (`workspace_keys`), encrypted client-side, and uploaded/downloaded via presigned S3 URLs (`workspace_files`).

---

## REST Endpoints

All endpoints except `/` and `/auth/config` require `Authorization: Bearer <OIDC JWT>`. Errors return `ApiError` JSON (`status`, `code`, `message`).

| Method | Path | Description |
|---|---|---|
| `GET` | `/` | Health check |
| `GET` | `/auth/config` | Public OIDC/PKCE configuration |
| `GET` | `/me` | Authenticated user's JWT claims |
| `GET` | `/admin` | Admin-only check (`admin` group claim) |
| `POST` | `/user/keys` | Upload initial E2EE keypair bundle (`201` / `409`) |
| `PUT` | `/user/keys` | Update E2EE keypair bundle (`204` / `404`) |
| `GET` | `/user/keys` | Fetch caller's keypair bundle (`200` / `404`) |
| `GET` | `/users/{userId}/pubkey` | Fetch another user's RSA public key (`200` / `404`) |
| `GET` | `/workspaces` | List workspaces the caller belongs to |
| `POST` | `/workspaces` | Create a new workspace (`201`) |
| `GET` | `/workspaces/{wsId}/notes` | List notes in workspace (including `deleted` flag) |
| `POST` | `/workspaces/{wsId}/notes` | Register a note (or restore a soft-deleted note at `path`) |
| `DELETE` | `/notes/{noteId}` | Soft-delete a note (`204`) |
| `GET` | `/notes/{noteId}/key` | Fetch caller's RSA-wrapped note key (`200` / `404`) |
| `PUT` | `/notes/{noteId}/key` | Store/replace caller's RSA-wrapped note key (`204`) |
| `POST` | `/notes/{noteId}/share` | Share note key with another workspace member (`204`) |
| `POST` | `/notes/{noteId}/updates` | Push encrypted CRDT delta (`201` with `seq`) |
| `GET` | `/notes/{noteId}/updates?since=N&limit=M` | Pull encrypted deltas with `seq > N` (default `limit=500`, max `2000`) |
| `GET` | `/notes/{noteId}/snapshot` | Latest confirmed snapshot + presigned GET URL (`200` / `204`) |
| `POST` | `/notes/{noteId}/snapshot/prepare` | Allocate snapshot + presigned PUT URL (`201`) |
| `POST` | `/notes/{noteId}/snapshot/confirm` | Confirm snapshot upload with `seqUpTo` (`204` / `404`) |
| `GET` | `/workspaces/{workspaceId}/key` | Fetch caller's RSA-wrapped workspace key (`200` / `404`) |
| `PUT` | `/workspaces/{workspaceId}/key` | Store/replace caller's RSA-wrapped workspace key (`204`) |
| `GET` | `/workspaces/{workspaceId}/files` | List workspace binary files + presigned GET URLs |
| `POST` | `/workspaces/{workspaceId}/files/prepare?path=...&hash=...` | Upsert file record + presigned PUT URL |
| `DELETE` | `/workspaces/{workspaceId}/files/{fileId}` | Hard-delete workspace file record (`204`) |
