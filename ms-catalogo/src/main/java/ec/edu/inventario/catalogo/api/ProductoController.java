package ec.edu.inventario.catalogo.api;

import ec.edu.inventario.catalogo.modelo.Producto;
import ec.edu.inventario.catalogo.service.CatalogoService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/catalogo/productos")
public class ProductoController {
    public record ProductoNuevo(
            @NotBlank(message = "productoId es obligatorio")
            @Pattern(regexp = CatalogoService.FORMATO_ID, message = "productoId debe cumplir " + CatalogoService.FORMATO_ID)
            String productoId,
            @NotBlank(message = "nombre es obligatorio") @Size(max = 120, message = "nombre admite hasta 120 caracteres")
            String nombre,
            @NotBlank(message = "categoria es obligatoria") @Size(max = 60, message = "categoria admite hasta 60 caracteres")
            String categoria,
            @NotNull(message = "precio es obligatorio") @DecimalMin(value = "0.00", message = "precio no puede ser negativo")
            @Digits(integer = 8, fraction = 2, message = "precio admite hasta 8 enteros y 2 decimales")
            BigDecimal precio) {}

    /** PUT reemplaza nombre, categoría y precio; activo es opcional (permite reactivar). */
    public record ProductoCambios(
            @NotBlank(message = "nombre es obligatorio") @Size(max = 120, message = "nombre admite hasta 120 caracteres")
            String nombre,
            @NotBlank(message = "categoria es obligatoria") @Size(max = 60, message = "categoria admite hasta 60 caracteres")
            String categoria,
            @NotNull(message = "precio es obligatorio") @DecimalMin(value = "0.00", message = "precio no puede ser negativo")
            @Digits(integer = 8, fraction = 2, message = "precio admite hasta 8 enteros y 2 decimales")
            BigDecimal precio,
            Boolean activo) {}

    private final CatalogoService catalogo;

    public ProductoController(CatalogoService catalogo) {
        this.catalogo = catalogo;
    }

    @GetMapping
    public List<Producto> listar(@RequestParam(name = "activo", required = false) Boolean activo) {
        return catalogo.listarProductos(activo);
    }

    @GetMapping("/{id}")
    public Producto consultar(@PathVariable("id") String id) {
        return catalogo.producto(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Producto crear(@Valid @RequestBody ProductoNuevo p) {
        return catalogo.crearProducto(p.productoId(), p.nombre(), p.categoria(), p.precio());
    }

    @PutMapping("/{id}")
    public Producto actualizar(@PathVariable("id") String id, @Valid @RequestBody ProductoCambios c) {
        return catalogo.actualizarProducto(id, c.nombre(), c.categoria(), c.precio(), c.activo());
    }

    /** Baja lógica: responde el producto con activo=false. */
    @DeleteMapping("/{id}")
    public Producto darDeBaja(@PathVariable("id") String id) {
        return catalogo.darDeBajaProducto(id);
    }
}
