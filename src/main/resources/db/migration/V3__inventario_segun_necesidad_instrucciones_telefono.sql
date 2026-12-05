-- Inventario, medicamentos "según necesidad", instrucciones de la toma y teléfono del paciente.

-- Inventario: pastillas que quedan en la caja (null = no se lleva la cuenta) y a partir de cuántas avisar.
ALTER TABLE medications ADD COLUMN stock INTEGER;
ALTER TABLE medications ADD COLUMN refill_threshold INTEGER;
ALTER TABLE medications ADD CONSTRAINT ck_medications_stock CHECK (stock IS NULL OR stock BETWEEN 0 AND 9999);
ALTER TABLE medications ADD CONSTRAINT ck_medications_refill
    CHECK (refill_threshold IS NULL OR refill_threshold BETWEEN 0 AND 999);

-- "Solo cuando lo necesito": sin horarios ni alarmas; el usuario registra cada toma a mano.
ALTER TABLE medications ADD COLUMN as_needed BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE medications ADD COLUMN max_daily_doses INTEGER;
ALTER TABLE medications ADD CONSTRAINT ck_medications_max_daily
    CHECK (max_daily_doses IS NULL OR max_daily_doses BETWEEN 1 AND 24);

-- Instrucciones fijas separadas por coma (por ejemplo "WITH_FOOD,BEFORE_BED"). Vacío = sin instrucciones.
ALTER TABLE medications ADD COLUMN instructions VARCHAR(100) NOT NULL DEFAULT '';

-- Teléfono opcional del usuario: lo ven solo las cuentas vinculadas (para el botón "Llamar").
ALTER TABLE users ADD COLUMN phone VARCHAR(20);
