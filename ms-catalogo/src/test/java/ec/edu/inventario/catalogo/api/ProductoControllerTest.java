package ec.edu.inventario.catalogo.api;

import ec.edu.inventario.catalogo.modelo.Producto;
import ec.edu.inventario.catalogo.service.CatalogoService;
import ec.edu.inventario.catalogo.service.NoEncontradoException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Capa HTTP sin base de datos: comprueba los códigos 201, 400, 404 y 409 y el JSON de error. */
@WebMvcTest(ProductoController.class)
class ProductoControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean CatalogoService catalogo;

    @Test
    void creaProductoCon201() throws Exception {
        when(catalogo.crearProducto("SKU-020", "Sal 1 kg", "Condimentos", new BigDecimal("0.60")))
                .thenReturn(new Producto("SKU-020", "Sal 1 kg", "Condimentos", new BigDecimal("0.60"), true));
        mvc.perform(post("/api/catalogo/productos").contentType(MediaType.APPLICATION_JSON).content("""
                        {"productoId":"SKU-020","nombre":"Sal 1 kg","categoria":"Condimentos","precio":0.60}
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.activo").value(true));
    }

    @Test
    void idConDosPuntosOPrecioNegativoDan400SinLlegarAlServicio() throws Exception {
        mvc.perform(post("/api/catalogo/productos").contentType(MediaType.APPLICATION_JSON).content("""
                        {"productoId":"SKU:020","nombre":"Sal","categoria":"Condimentos","precio":-1}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());
        mvc.perform(post("/api/catalogo/productos").contentType(MediaType.APPLICATION_JSON).content("{malformado"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(catalogo);
    }

    @Test
    void traduceExcepcionesDelServicioA404Y409() throws Exception {
        when(catalogo.producto("SKU-999")).thenThrow(new NoEncontradoException("Producto inexistente: SKU-999"));
        mvc.perform(get("/api/catalogo/productos/SKU-999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Producto inexistente: SKU-999"));

        when(catalogo.crearProducto(any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("El producto ya existe: SKU-001"));
        mvc.perform(post("/api/catalogo/productos").contentType(MediaType.APPLICATION_JSON).content("""
                        {"productoId":"SKU-001","nombre":"Arroz","categoria":"Granos","precio":2.35}
                        """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("El producto ya existe: SKU-001"));
    }

    @Test
    void filtroActivoInvalidoDa400() throws Exception {
        mvc.perform(get("/api/catalogo/productos").param("activo", "quizas"))
                .andExpect(status().isBadRequest());
    }
}
