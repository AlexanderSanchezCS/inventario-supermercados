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
