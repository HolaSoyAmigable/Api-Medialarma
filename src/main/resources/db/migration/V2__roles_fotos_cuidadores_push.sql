-- Unidad 4: roles, foto del medicamento, vínculo paciente-cuidador, dispositivos para push y contacto.

-- Rol de la cuenta. Las cuentas que ya existían quedan como pacientes.
ALTER TABLE users
    ADD COLUMN role VARCHAR(10) NOT NULL DEFAULT 'PATIENT';
ALTER TABLE users
    ADD CONSTRAINT ck_users_role CHECK (role IN ('PATIENT', 'CAREGIVER'));

-- Cuándo se subió la foto actual del medicamento (null si no tiene). Viaja con el medicamento al sincronizar.
ALTER TABLE medications
    ADD COLUMN photo_updated_at TIMESTAMPTZ;

-- La imagen va aparte para que listar medicamentos no lea los bytes de las fotos.
CREATE TABLE medication_photos (
    medication_id UUID PRIMARY KEY REFERENCES medications(id) ON DELETE CASCADE,
    content_type  VARCHAR(30) NOT NULL,
    data          BYTEA       NOT NULL,
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Código de 6 caracteres que el paciente comparte con su cuidador: dura 24 horas y sirve una sola vez
-- (al usarse se borra). Cada paciente tiene como máximo un código vigente.
CREATE TABLE link_codes (
    code       CHAR(6)     PRIMARY KEY,
    patient_id UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_link_codes_patient ON link_codes (patient_id);

-- Qué cuidadores acompañan a qué pacientes.
CREATE TABLE caregiver_links (
    patient_id   UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    caregiver_id UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (patient_id, caregiver_id),
    CONSTRAINT ck_link_distinct CHECK (patient_id <> caregiver_id)
);
CREATE INDEX ix_links_caregiver ON caregiver_links (caregiver_id);

-- Tokens de Firebase Cloud Messaging de cada teléfono. Un token pertenece a una sola cuenta a la vez.
CREATE TABLE devices (
    token      VARCHAR(512) PRIMARY KEY,
    user_id    UUID         NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    platform   VARCHAR(20)  NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_devices_user ON devices (user_id);

-- Mensajes del formulario "Contáctame" (es público: no requiere cuenta).
CREATE TABLE contact_messages (
    id         UUID          PRIMARY KEY,
    name       VARCHAR(60)   NOT NULL,
    email      VARCHAR(254)  NOT NULL,
    message    VARCHAR(2000) NOT NULL,
    created_at TIMESTAMPTZ   NOT NULL DEFAULT now()
);
