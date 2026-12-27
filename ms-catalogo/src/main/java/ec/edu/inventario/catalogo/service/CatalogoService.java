package ec.edu.inventario.catalogo.service;

import ec.edu.inventario.catalogo.modelo.Producto;
import ec.edu.inventario.catalogo.modelo.Sucursal;
import ec.edu.inventario.catalogo.modelo.Validacion;
import ec.edu.inventario.catalogo.repositorio.CatalogoRepositorio;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Reglas del catálogo. Errores: IllegalArgumentException (400), NoEncontradoException (404)
 * e IllegalStateException (409), igual que ms-inventario.
 */
@Service
public class CatalogoService {
    private static final Logger log = LoggerFactory.getLogger(CatalogoService.class);
    /** Mismo formato que ms-inventario y los nodos; sin ':' (separador de productoId:sucursalId). */
    public static final String FORMATO_ID = "[A-Za-z0-9_-]{1,64}";
    private static final Pattern ID = Pattern.compile(FORMATO_ID);
    /** NUMERIC(10,2): hasta 8 dígitos enteros y 2 decimales. */
    private static final BigDecimal PRECIO_MAXIMO = new BigDecimal("99999999.99");

    private final CatalogoRepositorio repositorio;

    public CatalogoService(CatalogoRepositorio repositorio) {
        this.repositorio = repositorio;
    }

    public static boolean idValido(String id) {
        return id != null && ID.matcher(id).matches();
    }

    // ---------- Productos ----------

    public List<Producto> listarProductos(Boolean activo) {
        return repositorio.productos(activo);
    }

    public Producto producto(String productoId) {
        validarId(productoId, "producto");
        return repositorio.producto(productoId).orElseThrow(() ->
                new NoEncontradoException("Producto inexistente: " + productoId));
    }

    public Producto crearProducto(String productoId, String nombre, String categoria, BigDecimal precio) {
        validarId(productoId, "producto");
        Producto nuevo = new Producto(productoId, texto(nombre, "nombre", 120),
                texto(categoria, "categoria", 60), precio(precio), true);
        if (!repositorio.insertar(nuevo)) {
            throw new IllegalStateException("El producto ya existe: " + productoId);
        }
        log.info("CATALOGO producto creado id={} nombre={}", productoId, nuevo.nombre());
        return nuevo;
    }

    /** Reemplaza nombre, categoría y precio. activo == null conserva el estado actual. */
    public Producto actualizarProducto(String productoId, String nombre, String categoria,
                                       BigDecimal precio, Boolean activo) {
        Producto actual = producto(productoId);
        Producto cambiado = new Producto(productoId, texto(nombre, "nombre", 120),
                texto(categoria, "categoria", 60), precio(precio),
                activo == null ? actual.activo() : activo);
        guardar(cambiado);
        log.info("CATALOGO producto actualizado id={} activo={}", productoId, cambiado.activo());
        return cambiado;
    }

    /** Baja lógica: el producto se conserva con activo=false. Repetirla no cambia nada. */
    public Producto darDeBajaProducto(String productoId) {
        Producto actual = producto(productoId);
        if (!actual.activo()) return actual;
        Producto baja = new Producto(productoId, actual.nombre(), actual.categoria(), actual.precio(), false);
        guardar(baja);
        log.info("CATALOGO producto dado de baja id={}", productoId);
        return baja;
    }

    private void guardar(Producto p) {
        if (!repositorio.actualizar(p)) {
            throw new NoEncontradoException("Producto inexistente: " + p.productoId());
        }
    }

    // ---------- Sucursales ----------

    public List<Sucursal> listarSucursales(Boolean activa) {
        return repositorio.sucursales(activa);
    }

    public Sucursal sucursal(String sucursalId) {
        validarId(sucursalId, "sucursal");
        return repositorio.sucursal(sucursalId).orElseThrow(() ->
                new NoEncontradoException("Sucursal inexistente: " + sucursalId));
    }

    public Sucursal crearSucursal(String sucursalId, String nombre, String ciudad) {
        validarId(sucursalId, "sucursal");
        Sucursal nueva = new Sucursal(sucursalId, texto(nombre, "nombre", 120), texto(ciudad, "ciudad", 60), true);
        if (!repositorio.insertar(nueva)) {
            throw new IllegalStateException("La sucursal ya existe: " + sucursalId);
        }
        log.info("CATALOGO sucursal creada id={} nombre={}", sucursalId, nueva.nombre());
        return nueva;
    }

    /** Reemplaza nombre y ciudad. activa == null conserva el estado actual. */
    public Sucursal actualizarSucursal(String sucursalId, String nombre, String ciudad, Boolean activa) {
        Sucursal actual = sucursal(sucursalId);
        Sucursal cambiada = new Sucursal(sucursalId, texto(nombre, "nombre", 120), texto(ciudad, "ciudad", 60),
                activa == null ? actual.activa() : activa);
        guardar(cambiada);
        log.info("CATALOGO sucursal actualizada id={} activa={}", sucursalId, cambiada.activa());
        return cambiada;
    }

    public Sucursal darDeBajaSucursal(String sucursalId) {
        Sucursal actual = sucursal(sucursalId);
        if (!actual.activa()) return actual;
        Sucursal baja = new Sucursal(sucursalId, actual.nombre(), actual.ciudad(), false);
        guardar(baja);
        log.info("CATALOGO sucursal dada de baja id={}", sucursalId);
        return baja;
    }

    private void guardar(Sucursal s) {
        if (!repositorio.actualizar(s)) {
            throw new NoEncontradoException("Sucursal inexistente: " + s.sucursalId());
        }
    }

    // ---------- Validación para ventas ----------

    /**
     * Indica si se puede vender el producto en la sucursal: ambos deben existir y estar activos.
     * No lanza 404: "no existe" es una respuesta válida de la consulta.
     */
    public Validacion validar(String productoId, String sucursalId) {
        validarId(productoId, "producto");
        validarId(sucursalId, "sucursal");
        Optional<Producto> p = repositorio.producto(productoId);
        Optional<Sucursal> s = repositorio.sucursal(sucursalId);

        List<String> motivos = new ArrayList<>();
        if (p.isEmpty()) motivos.add("Producto inexistente");
        else if (!p.get().activo()) motivos.add("Producto dado de baja");
        if (s.isEmpty()) motivos.add("Sucursal inexistente");
        else if (!s.get().activa()) motivos.add("Sucursal dada de baja");

        boolean valido = motivos.isEmpty();
        return new Validacion(productoId, sucursalId,
                p.isPresent(), p.map(Producto::activo).orElse(false),
                s.isPresent(), s.map(Sucursal::activa).orElse(false),
                valido, valido ? productoId + ":" + sucursalId : null,
                valido ? "Producto y sucursal activos" : String.join("; ", motivos));
    }

    // ---------- Validaciones de datos ----------

    private static void validarId(String id, String tipo) {
        if (!idValido(id)) {
            throw new IllegalArgumentException("ID de " + tipo + " invalido: debe cumplir "
                    + FORMATO_ID + " (sin ':' ni espacios)");
        }
    }

    private static String texto(String valor, String campo, int maximo) {
        if (valor == null || valor.isBlank()) {
            throw new IllegalArgumentException("El campo " + campo + " es obligatorio");
        }
        String limpio = valor.trim();
        if (limpio.length() > maximo) {
            throw new IllegalArgumentException("El campo " + campo + " admite hasta " + maximo + " caracteres");
        }
        return limpio;
    }

    private static BigDecimal precio(BigDecimal precio) {
        if (precio == null) throw new IllegalArgumentException("El precio es obligatorio");
        if (precio.signum() < 0) throw new IllegalArgumentException("El precio no puede ser negativo");
        if (precio.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("El precio admite hasta 2 decimales");
        }
        if (precio.compareTo(PRECIO_MAXIMO) > 0) throw new IllegalArgumentException("Precio demasiado alto");
        return precio.setScale(2);
    }
}
