import { useState } from 'react'
import { nodo } from './datos.js'

const pausa = (ms) => new Promise((resolver) => setTimeout(resolver, ms))

function uuid() {
  if (crypto.randomUUID) return crypto.randomUUID()
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const valor = [...bytes].map((x) => x.toString(16).padStart(2, '0')).join('')
  return `${valor.slice(0, 8)}-${valor.slice(8, 12)}-${valor.slice(12, 16)}-${valor.slice(16, 20)}-${valor.slice(20)}`
}

export function enviarVenta(numeroNodo, recurso, cantidad = 1) {
  return nodo(numeroNodo, 'centralizado/ventas', {
    recurso,
    ventaId: uuid(),
    cantidad,
    pausarAntesDeInventario: false,
  })
}

export async function esperarVenta(numeroNodo, operacionId) {
  for (let intento = 0; intento < 40; intento += 1) {
    const estado = await nodo(numeroNodo, `centralizado/solicitudes/${operacionId}`)
    if (estado.estado === 'LIBERADO') return estado
    if (estado.estado === 'ERROR') throw new Error('La operación terminó con ERROR; el permiso puede seguir retenido.')
    await pausa(250)
  }
  throw new Error('La venta sigue esperando después de 10 segundos.')
}

function hora(ms) {
  return new Date(ms).toLocaleTimeString('es-EC', { hour12: false })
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
