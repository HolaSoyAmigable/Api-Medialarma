CREATE TABLE users (
                       id            UUID PRIMARY KEY,
                       email         VARCHAR(254) NOT NULL,
                       password_hash VARCHAR(100) NOT NULL,
                       display_name  VARCHAR(60)  NOT NULL,
                       timezone      VARCHAR(64)  NOT NULL DEFAULT 'America/Mexico_City',
                       created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
                       updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_users_email ON users (lower(email));

CREATE TABLE refresh_tokens (
                                id         UUID PRIMARY KEY,
                                user_id    UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                                token_hash CHAR(64)    NOT NULL,
                                expires_at TIMESTAMPTZ NOT NULL,
                                revoked_at TIMESTAMPTZ,
                                created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_refresh_token_hash ON refresh_tokens (token_hash);
CREATE INDEX ix_refresh_user ON refresh_tokens (user_id);

CREATE TABLE medications (
                             id         UUID PRIMARY KEY,
                             user_id    UUID         NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                             name       VARCHAR(100) NOT NULL,
                             dosage     VARCHAR(50)  NOT NULL,
                             notes      VARCHAR(500),
                             start_date DATE         NOT NULL,
                             end_date   DATE,
                             active     BOOLEAN      NOT NULL DEFAULT TRUE,
                             created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
                             updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
                             deleted_at TIMESTAMPTZ,
                             CONSTRAINT ck_med_dates CHECK (end_date IS NULL OR end_date >= start_date)
);
CREATE INDEX ix_med_user_sync ON medications (user_id, updated_at, id);

CREATE TABLE schedules (
                           id            UUID PRIMARY KEY,
                           user_id       UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                           medication_id UUID        NOT NULL REFERENCES medications(id) ON DELETE CASCADE,
                           time_of_day   TIME        NOT NULL,
                           days_of_week  SMALLINT    NOT NULL,
                           created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
                           updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
                           deleted_at    TIMESTAMPTZ,
                           CONSTRAINT ck_sched_days CHECK (days_of_week BETWEEN 1 AND 127)
);
CREATE INDEX ix_sched_user_sync ON schedules (user_id, updated_at, id);
CREATE INDEX ix_sched_medication ON schedules (medication_id);

CREATE TABLE intakes (
                         id            UUID PRIMARY KEY,
                         user_id       UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                         medication_id UUID        NOT NULL REFERENCES medications(id) ON DELETE CASCADE,
                         schedule_id   UUID        REFERENCES schedules(id) ON DELETE SET NULL,
                         scheduled_at  TIMESTAMPTZ NOT NULL,
                         status        VARCHAR(10) NOT NULL,
                         taken_at      TIMESTAMPTZ,
                         created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
                         updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
                         deleted_at    TIMESTAMPTZ,
                         CONSTRAINT ck_intake_status CHECK (status IN ('TAKEN','SKIPPED','MISSED')),
                         CONSTRAINT ck_intake_taken CHECK (
                             (status = 'TAKEN' AND taken_at IS NOT NULL) OR
                             (status <> 'TAKEN' AND taken_at IS NULL))
);
CREATE UNIQUE INDEX ux_intake_slot
    ON intakes (user_id, medication_id, scheduled_at)
    WHERE deleted_at IS NULL;
CREATE INDEX ix_intake_user_sync ON intakes (user_id, updated_at, id);
CREATE INDEX ix_intake_user_date ON intakes (user_id, scheduled_at);