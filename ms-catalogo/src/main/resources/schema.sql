-- Catálogo: fuente oficial de productos y sucursales.
-- Los IDs no admiten ':' porque el recurso de los nodos es productoId:sucursalId.

CREATE TABLE IF NOT EXISTS producto (
    producto_id VARCHAR(64) PRIMARY KEY CHECK (producto_id ~ '^[A-Za-z0-9_-]{1,64}$'),
    nombre VARCHAR(120) NOT NULL,
    categoria VARCHAR(60) NOT NULL,
    precio NUMERIC(10,2) NOT NULL CHECK (precio >= 0),
    activo BOOLEAN NOT NULL DEFAULT true,
    creado_en TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    actualizado_en TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sucursal (
    sucursal_id VARCHAR(64) PRIMARY KEY CHECK (sucursal_id ~ '^[A-Za-z0-9_-]{1,64}$'),
    nombre VARCHAR(120) NOT NULL,
    ciudad VARCHAR(60) NOT NULL,
    activa BOOLEAN NOT NULL DEFAULT true,
    creada_en TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    actualizada_en TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Datos semilla. ON CONFLICT DO NOTHING: se puede ejecutar en cada arranque
-- sin duplicar filas ni revertir cambios hechos por la API.
-- SKU-001 y S1 son los IDs que ya usan los scripts de pruebas/.
INSERT INTO producto (producto_id, nombre, categoria, precio) VALUES
    ('SKU-001', 'Arroz blanco 2 kg', 'Granos', 2.35),
    ('SKU-002', 'Leche entera 1 L', 'Lácteos', 1.05),
    ('SKU-003', 'Aceite de girasol 1 L', 'Aceites', 2.80),
    ('SKU-004', 'Azúcar blanca 2 kg', 'Granos', 2.10),
    ('SKU-005', 'Huevos de gallina x 30', 'Huevos', 4.50),
    ('SKU-006', 'Fideo tallarín 400 g', 'Pastas', 0.95),
    ('SKU-007', 'Atún en aceite 170 g', 'Enlatados', 1.65),
    ('SKU-008', 'Pan de molde blanco 500 g', 'Panadería', 2.25),
    ('SKU-009', 'Café molido 250 g', 'Bebidas', 3.40),
    ('SKU-010', 'Detergente en polvo 1 kg', 'Limpieza', 3.15)
ON CONFLICT (producto_id) DO NOTHING;

INSERT INTO sucursal (sucursal_id, nombre, ciudad) VALUES
    ('S1', 'Sucursal Centro', 'Loja'),
    ('S2', 'Sucursal La Tebaida', 'Loja'),
    ('S3', 'Sucursal El Valle', 'Loja'),
    ('S4', 'Sucursal San Sebastián', 'Loja')
ON CONFLICT (sucursal_id) DO NOTHING;
