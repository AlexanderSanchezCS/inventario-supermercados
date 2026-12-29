package ec.edu.inventario.ventas.api;

import ec.edu.inventario.ventas.modelo.Venta;
import ec.edu.inventario.ventas.service.VentasService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@Validated
@RequestMapping("/api/ventas")
public class VentaController {
    private final VentasService ventas;

    public VentaController(VentasService ventas) {
        this.ventas = ventas;
    }

    @PostMapping
    public Venta crear(@Valid @RequestBody SolicitudVenta solicitud) {
        return ventas.registrar(solicitud);
    }

    @GetMapping
    public List<Venta> listar(@RequestParam(defaultValue = "50") @Min(1) @Max(500) int limite) {
        return ventas.listar(limite);
    }

    @GetMapping("/{ventaId}")
    public Venta consultar(@PathVariable UUID ventaId) {
        return ventas.consultar(ventaId);
    }
}
