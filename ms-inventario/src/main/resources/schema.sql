CREATE TABLE IF NOT EXISTS stock (
    producto_id VARCHAR(64) NOT NULL,
    sucursal_id VARCHAR(64) NOT NULL,
    cantidad INTEGER NOT NULL CHECK (cantidad >= 0),
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (producto_id, sucursal_id)
);

CREATE TABLE IF NOT EXISTS operacion_inventario (
    venta_id UUID PRIMARY KEY,
    permiso_id UUID NOT NULL,
    nodo_id INTEGER NOT NULL,
    algoritmo VARCHAR(32) NOT NULL,
    epoca BIGINT NOT NULL,
    producto_id VARCHAR(64) NOT NULL,
    sucursal_id VARCHAR(64) NOT NULL,
    cantidad INTEGER NOT NULL CHECK (cantidad > 0),
    estado VARCHAR(24) NOT NULL CHECK (estado IN ('PENDIENTE','CONFIRMADA','SIN_STOCK','NO_EXISTE')),
    stock_resultante INTEGER,
    version_resultante BIGINT,
    creada_en TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);


-- Migración no destructiva: conserva las ventas de las fases anteriores.
ALTER TABLE operacion_inventario ADD COLUMN IF NOT EXISTS coordinador_id INTEGER;

CREATE TABLE IF NOT EXISTS control_escritura (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    epoca BIGINT NOT NULL CHECK (epoca > 0),
    coordinador_id INTEGER NOT NULL,
    algoritmo VARCHAR(32) NOT NULL
        CHECK (algoritmo IN ('CENTRALIZADO','RICART_AGRAWALA','TOKEN_RING')),
    habilitada BOOLEAN NOT NULL,
    actualizada_en TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS outbox_evento (
    evento_id UUID PRIMARY KEY,
    tipo VARCHAR(32) NOT NULL,
    producto_id VARCHAR(64) NOT NULL,
    sucursal_id VARCHAR(64) NOT NULL,
    cantidad INTEGER NOT NULL CHECK (cantidad >= 0),
    version BIGINT NOT NULL CHECK (version >= 0),
    venta_id UUID,
    publicado BOOLEAN NOT NULL DEFAULT false,
    intentos INTEGER NOT NULL DEFAULT 0,
    ultimo_error VARCHAR(500),
    creado_en TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    publicado_en TIMESTAMPTZ,
    UNIQUE (producto_id, sucursal_id, version)
);
CREATE INDEX IF NOT EXISTS outbox_pendientes_idx ON outbox_evento (publicado, creado_en);
