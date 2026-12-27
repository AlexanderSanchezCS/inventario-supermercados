CREATE TABLE IF NOT EXISTS replica_stock (
    producto_id VARCHAR(64) NOT NULL,
    sucursal_id VARCHAR(64) NOT NULL,
    cantidad INTEGER NOT NULL CHECK (cantidad >= 0),
    version BIGINT NOT NULL CHECK (version >= 0),
    evento_id UUID NOT NULL,
    PRIMARY KEY (producto_id, sucursal_id)
);
CREATE TABLE IF NOT EXISTS replica_evento (
    evento_id UUID PRIMARY KEY,
    producto_id VARCHAR(64) NOT NULL,
    sucursal_id VARCHAR(64) NOT NULL,
    version BIGINT NOT NULL,
    aplicado BOOLEAN NOT NULL,
    reentregas INTEGER NOT NULL DEFAULT 0
);
