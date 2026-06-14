CREATE TABLE users (
    id         UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    oidc_sub   TEXT        NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE user_keys (
    user_id                        UUID  PRIMARY KEY REFERENCES users(id),
    public_key                     BYTEA NOT NULL,
    encrypted_private_key          BYTEA NOT NULL,
    kdf_salt                       BYTEA NOT NULL,
    kdf_iterations                 INT   NOT NULL DEFAULT 600000,
    recovery_encrypted_private_key BYTEA NOT NULL,
    recovery_kdf_salt              BYTEA NOT NULL
);

CREATE TABLE workspaces (
    id         UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id   UUID        NOT NULL REFERENCES users(id),
    name       TEXT        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE workspace_members (
    workspace_id UUID NOT NULL REFERENCES workspaces(id),
    user_id      UUID NOT NULL REFERENCES users(id),
    role         TEXT NOT NULL DEFAULT 'member',
    PRIMARY KEY (workspace_id, user_id)
);

CREATE TABLE workspace_keys (
    workspace_id  UUID  NOT NULL REFERENCES workspaces(id),
    user_id       UUID  NOT NULL REFERENCES users(id),
    encrypted_key BYTEA NOT NULL,
    PRIMARY KEY (workspace_id, user_id)
);

CREATE TABLE workspace_files (
    id           UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id UUID        NOT NULL REFERENCES workspaces(id),
    path         TEXT        NOT NULL,
    s3_key       TEXT        NOT NULL,
    content_hash TEXT,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (workspace_id, path)
);

CREATE TABLE notes (
    id           UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id UUID        NOT NULL REFERENCES workspaces(id),
    path         TEXT        NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at   TIMESTAMPTZ,
    UNIQUE (workspace_id, path)
);

CREATE TABLE note_keys (
    note_id       UUID  NOT NULL REFERENCES notes(id),
    user_id       UUID  NOT NULL REFERENCES users(id),
    encrypted_key BYTEA NOT NULL,
    PRIMARY KEY (note_id, user_id)
);

CREATE TABLE note_updates (
    id         UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    note_id    UUID        NOT NULL REFERENCES notes(id),
    device_id  TEXT        NOT NULL,
    seq        BIGINT      NOT NULL,
    nonce      BYTEA       NOT NULL,
    ciphertext BYTEA       NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ON note_updates (note_id, seq);

CREATE TABLE note_snapshots (
    id         UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    note_id    UUID        NOT NULL REFERENCES notes(id),
    s3_key     TEXT        NOT NULL,
    seq_up_to  BIGINT      NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
