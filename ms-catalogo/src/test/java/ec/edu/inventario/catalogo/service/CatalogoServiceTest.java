package ec.edu.inventario.catalogo.service;

import ec.edu.inventario.catalogo.modelo.Producto;
import ec.edu.inventario.catalogo.modelo.Sucursal;
import ec.edu.inventario.catalogo.modelo.Validacion;
import ec.edu.inventario.catalogo.repositorio.CatalogoRepositorio;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Reglas del catálogo con un repositorio en memoria: no necesita PostgreSQL ni Docker. */
class CatalogoServiceTest {

    /** Repositorio en memoria con el mismo contrato que JdbcCatalogoRepositorio. */
    static class RepositorioEnMemoria implements CatalogoRepositorio {
        final Map<String, Producto> productos = new TreeMap<>();
        final Map<String, Sucursal> sucursales = new TreeMap<>();

        public List<Producto> productos(Boolean activo) {
            return productos.values().stream().filter(p -> activo == null || p.activo() == activo).toList();
        }
        public Optional<Producto> producto(String id) { return Optional.ofNullable(productos.get(id)); }
        public boolean insertar(Producto p) { return productos.putIfAbsent(p.productoId(), p) == null; }
        public boolean actualizar(Producto p) { return productos.replace(p.productoId(), p) != null; }

        public List<Sucursal> sucursales(Boolean activa) {
            return sucursales.values().stream().filter(s -> activa == null || s.activa() == activa).toList();
        }
        public Optional<Sucursal> sucursal(String id) { return Optional.ofNullable(sucursales.get(id)); }
        public boolean insertar(Sucursal s) { return sucursales.putIfAbsent(s.sucursalId(), s) == null; }
        public boolean actualizar(Sucursal s) { return sucursales.replace(s.sucursalId(), s) != null; }
    }

    private RepositorioEnMemoria repositorio;
    private CatalogoService catalogo;

    @BeforeEach
    void preparar() {
        repositorio = new RepositorioEnMemoria();
        catalogo = new CatalogoService(repositorio);
        catalogo.crearProducto("SKU-001", "Arroz blanco 2 kg", "Granos", new BigDecimal("2.35"));
        catalogo.crearSucursal("S1", "Sucursal Centro", "Loja");
    }

    @Test
    void formatoDeIdCompatibleConElRecursoDeLosNodos() {
        for (String valido : List.of("SKU-001", "S1", "a_b-C9", "x".repeat(64))) {
            assertTrue(CatalogoService.idValido(valido), valido);
        }
        // ':' rompería el recurso productoId:sucursalId de los nodos.
        for (String invalido : Arrays.asList(null, "", "SKU:001", "SKU 001", "x".repeat(65), "ñandú", "S1/2")) {
            assertFalse(CatalogoService.idValido(invalido), String.valueOf(invalido));
        }
        assertThrows(IllegalArgumentException.class, () ->
                catalogo.crearProducto("SKU:009", "Sal 1 kg", "Condimentos", BigDecimal.ONE));
        assertThrows(IllegalArgumentException.class, () -> catalogo.producto("SKU 001"));
    }

    @Test
    void creaYConsultaProductoNormalizandoDatos() {
        Producto p = catalogo.crearProducto("SKU-002", "  Leche entera 1 L ", "Lácteos", new BigDecimal("1.5"));
        assertEquals("Leche entera 1 L", p.nombre());
        assertEquals(new BigDecimal("1.50"), p.precio());
        assertTrue(p.activo());
        assertEquals(p, catalogo.producto("SKU-002"));
    }

    @Test
    void rechazaDuplicadosEInexistentes() {
        assertThrows(IllegalStateException.class, () ->
                catalogo.crearProducto("SKU-001", "Otro arroz", "Granos", BigDecimal.ONE));
        assertThrows(IllegalStateException.class, () -> catalogo.crearSucursal("S1", "Otra", "Loja"));
        assertThrows(NoEncontradoException.class, () -> catalogo.producto("SKU-999"));
        assertThrows(NoEncontradoException.class, () -> catalogo.darDeBajaSucursal("S9"));
    }

    @Test
    void rechazaDatosInvalidos() {
        assertThrows(IllegalArgumentException.class, () ->
                catalogo.crearProducto("SKU-003", "Aceite", "Aceites", new BigDecimal("-0.01")));
        assertThrows(IllegalArgumentException.class, () ->
                catalogo.crearProducto("SKU-003", "Aceite", "Aceites", new BigDecimal("2.999")));
        assertThrows(IllegalArgumentException.class, () ->
                catalogo.crearProducto("SKU-003", "   ", "Aceites", BigDecimal.ONE));
        assertThrows(IllegalArgumentException.class, () ->
                catalogo.crearProducto("SKU-003", "Aceite", "Aceites", null));
        assertTrue(repositorio.producto("SKU-003").isEmpty());
    }

    @Test
    void bajaLogicaConservaElRegistroYEsIdempotente() {
        Producto baja = catalogo.darDeBajaProducto("SKU-001");
        assertFalse(baja.activo());
        // Sigue existiendo: se puede consultar e interpretar ventas históricas.
        assertEquals("Arroz blanco 2 kg", catalogo.producto("SKU-001").nombre());
        assertEquals(baja, catalogo.darDeBajaProducto("SKU-001"));
        assertTrue(catalogo.listarProductos(true).isEmpty());
        assertEquals(1, catalogo.listarProductos(false).size());
        assertEquals(1, catalogo.listarProductos(null).size());
    }

    @Test
    void actualizarCambiaDatosYPermiteReactivar() {
        catalogo.darDeBajaProducto("SKU-001");
        Producto sinCambiarEstado = catalogo.actualizarProducto("SKU-001", "Arroz 2 kg", "Granos",
                new BigDecimal("2.40"), null);
        assertFalse(sinCambiarEstado.activo());
        Producto reactivado = catalogo.actualizarProducto("SKU-001", "Arroz 2 kg", "Granos",
                new BigDecimal("2.40"), true);
        assertTrue(reactivado.activo());
        assertEquals(new BigDecimal("2.40"), catalogo.producto("SKU-001").precio());
    }

    @Test
    void validarExigeProductoYSucursalExistentesYActivos() {
        Validacion ok = catalogo.validar("SKU-001", "S1");
        assertTrue(ok.valido());
        assertEquals("SKU-001:S1", ok.recurso());

        catalogo.darDeBajaSucursal("S1");
        Validacion baja = catalogo.validar("SKU-001", "S1");
        assertFalse(baja.valido());
        assertTrue(baja.sucursalExiste());
        assertFalse(baja.sucursalActiva());
        assertNull(baja.recurso());
        assertEquals("Sucursal dada de baja", baja.motivo());

        Validacion inexistente = catalogo.validar("SKU-999", "S1");
        assertFalse(inexistente.productoExiste());
        assertEquals("Producto inexistente; Sucursal dada de baja", inexistente.motivo());

        assertThrows(IllegalArgumentException.class, () -> catalogo.validar("SKU:001", "S1"));
    }
}
