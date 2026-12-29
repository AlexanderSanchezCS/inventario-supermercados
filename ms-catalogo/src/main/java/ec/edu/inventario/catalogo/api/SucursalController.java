package ec.edu.inventario.catalogo.api;

import ec.edu.inventario.catalogo.modelo.Sucursal;
import ec.edu.inventario.catalogo.service.CatalogoService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/catalogo/sucursales")
public class SucursalController {
    public record SucursalNueva(
            @NotBlank(message = "sucursalId es obligatorio")
            @Pattern(regexp = CatalogoService.FORMATO_ID, message = "sucursalId debe cumplir " + CatalogoService.FORMATO_ID)
            String sucursalId,
            @NotBlank(message = "nombre es obligatorio") @Size(max = 120, message = "nombre admite hasta 120 caracteres")
            String nombre,
            @NotBlank(message = "ciudad es obligatoria") @Size(max = 60, message = "ciudad admite hasta 60 caracteres")
            String ciudad) {}

    /** PUT reemplaza nombre y ciudad; activa es opcional (permite reactivar). */
    public record SucursalCambios(
            @NotBlank(message = "nombre es obligatorio") @Size(max = 120, message = "nombre admite hasta 120 caracteres")
            String nombre,
            @NotBlank(message = "ciudad es obligatoria") @Size(max = 60, message = "ciudad admite hasta 60 caracteres")
            String ciudad,
            Boolean activa) {}

    private final CatalogoService catalogo;

    public SucursalController(CatalogoService catalogo) {
        this.catalogo = catalogo;
    }

    @GetMapping
    public List<Sucursal> listar(@RequestParam(name = "activo", required = false) Boolean activa) {
        return catalogo.listarSucursales(activa);
    }

    @GetMapping("/{id}")
    public Sucursal consultar(@PathVariable("id") String id) {
        return catalogo.sucursal(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Sucursal crear(@Valid @RequestBody SucursalNueva s) {
        return catalogo.crearSucursal(s.sucursalId(), s.nombre(), s.ciudad());
    }

    @PutMapping("/{id}")
    public Sucursal actualizar(@PathVariable("id") String id, @Valid @RequestBody SucursalCambios c) {
        return catalogo.actualizarSucursal(id, c.nombre(), c.ciudad(), c.activa());
    }

    /** Baja lógica: responde la sucursal con activa=false. */
    @DeleteMapping("/{id}")
    public Sucursal darDeBaja(@PathVariable("id") String id) {
        return catalogo.darDeBajaSucursal(id);
    }
}
