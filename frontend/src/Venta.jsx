import { ventas } from './datos.js'

export function enviarVenta(nodo, productoId, sucursalId, cantidad = 1) {
  return ventas('', { productoId, sucursalId, cantidad, nodo })
}

export function SimulacionConcurrente({ busy, resultado, onSimular }) {
  return (
    <section className="bloque caja simulacion">
      <div className="encabezado-simulacion">
        <div>
          <h2>Venta concurrente</h2>
          <p>Dos cajas intentan vender la última unidad del mismo producto y sucursal.</p>
        </div>
        <button className="boton" disabled={busy} onClick={onSimular}>{busy ? 'Simulando…' : 'Simular'}</button>
      </div>
      <div className="pasos-venta" aria-live="polite">
        {!resultado && <div><em>Listo</em>El coordinador concederá acceso a una sola caja.</div>}
        {resultado?.cargando && <div><em>En curso</em>Creando stock 1 y enviando las dos solicitudes al mismo tiempo.</div>}
        {resultado?.pasos?.map((evento) => (
          <div key={`${evento.secuencia}-${evento.operacionId}`}>
            <em>{evento.tipo}</em>
            {`N${evento.nodo} · solicitud ${String(evento.operacionId).slice(0, 8)} · orden ${evento.secuencia}`}
          </div>
        ))}
        {resultado?.resultados?.map((venta) => (
          <div className={venta.estado === 'CONFIRMADA' ? 'correcto' : venta.estado === 'SIN_STOCK' ? 'fallo' : ''}
            key={venta.operacionId}>
            <em>Resultado</em>{`N${venta.nodo}: ${venta.estado}`}
          </div>
        ))}
        {resultado?.error && <div className="fallo" role="alert"><em>Error</em>{resultado.error}</div>}
        {resultado?.correcto && <div className="correcto"><em>Verificado</em>Una venta confirmada y una rechazada por stock; no hubo sobreventa.</div>}
      </div>
    </section>
  )
}
