CREATE TABLE IF NOT EXISTS venta (
    venta_id UUID PRIMARY KEY,
    producto_id VARCHAR(64) NOT NULL,
    sucursal_id VARCHAR(64) NOT NULL,
    cantidad INTEGER NOT NULL CHECK (cantidad BETWEEN 1 AND 1000000),
    nodo_origen INTEGER NOT NULL CHECK (nodo_origen > 0),
    operacion_id UUID,
    estado VARCHAR(20) NOT NULL CHECK (estado IN (
        'PENDIENTE', 'CONFIRMADA', 'SIN_STOCK', 'NO_EXISTE',
        'PERMISO_INVALIDO', 'ERROR'
    )),
    stock_resultante INTEGER CHECK (stock_resultante IS NULL OR stock_resultante >= 0),
    creada_en TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    resuelta_en TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_venta_creada_en ON venta (creada_en DESC);
CREATE INDEX IF NOT EXISTS idx_venta_pendiente ON venta (creada_en ASC) WHERE estado = 'PENDIENTE';
