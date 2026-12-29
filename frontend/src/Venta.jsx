import { useEffect, useState } from 'react'
import { NODOS, inventario, nodo } from './datos.js'

const RUTAS = { CENTRALIZADO: 'centralizado', RICART_AGRAWALA: 'ricart-agrawala' }
const RESULTADOS = {
  CONFIRMADA: 'Venta confirmada', SIN_STOCK: 'Sin stock', PERMISO_INVALIDO: 'Rechazada: permiso de otra época',
  NO_EXISTE: 'El producto no existe', ID_REUTILIZADO: 'Identificador reutilizado',
}

/** Crea un producto de prueba, vende desde un nodo y muestra las réplicas. */
export default function Venta({ estado }) {
  const [recurso, setRecurso] = useState(null)
  const [existencias, setExistencias] = useState({})
  const [origen, setOrigen] = useState(1)
  const [aviso, setAviso] = useState('')
  const [ocupado, setOcupado] = useState(false)
  const ruta = RUTAS[estado.control?.algoritmo]

  useEffect(() => {
    if (!recurso) return undefined
    const leer = async () => {
      const camino = `${recurso.producto}/${recurso.sucursal}`
      const pares = await Promise.all([
        inventario(`stock/${camino}`).then((s) => ['total', s.stock], () => ['total', null]),
        ...NODOS.map((n) => nodo(n, `replica/stock/${camino}`).then((s) => [n, s.stock], () => [n, null])),
      ])
      setExistencias(Object.fromEntries(pares))
    }
    leer()
    const t = setInterval(leer, 1000)
    return () => clearInterval(t)
  }, [recurso])

  const crear = async () => {
    const nuevo = { producto: 'SKU-001', sucursal: `S1-panel-${Date.now().toString(36)}` }
    try {
      await inventario('pruebas/stock', { productoId: nuevo.producto, sucursalId: nuevo.sucursal, stock: 5 })
      setRecurso(nuevo)
      setAviso('')
    } catch {
      setAviso('No se creó el producto: el servicio de inventario no responde')
    }
  }

  const vender = async () => {
    setOcupado(true)
    setAviso(`N${origen} pide permiso`)
    try {
      const op = await nodo(origen, `${ruta}/ventas`, {
        recurso: `${recurso.producto}:${recurso.sucursal}`, ventaId: crypto.randomUUID?.() ?? uuid(), cantidad: 1,
      })
      for (let i = 0; i < 40; i++) {
        const v = await nodo(origen, `${ruta}/solicitudes/${op.operacionId}`)
        if (v.estado === 'LIBERADO') { setAviso(`${RESULTADOS[v.resultado.estado] ?? v.resultado.estado} en la época ${v.epoca}`); return }
        if (v.estado === 'ERROR') { setAviso('El resultado es incierto; el permiso queda retenido'); return }
        await new Promise((r) => setTimeout(r, 250))
      }
      setAviso('Sigue esperando el permiso')
    } catch (e) {
      setAviso(e.estado === 503 ? 'No se admiten ventas durante la elección' : `N${origen} no responde`)
    } finally {
      setOcupado(false)
    }
  }

  return (
    <section>
      <h2>Venta de prueba</h2>
      {estado.control && !ruta
        ? <p className="nota">En modo Token Ring, usa pruebas/probar-ventas.py.</p>
        : !recurso
          ? <button onClick={crear} disabled={!estado.control}>Crear producto con 5 unidades</button>
          : (
            <>
              <table>
                <thead><tr><th>Stock</th>{NODOS.map((n) => <th key={n} className="num">N{n}</th>)}</tr></thead>
                <tbody><tr><td>{existencias.total ?? 'Sin dato'} en PostgreSQL</td>
                  {NODOS.map((n) => <td key={n} className="num">{existencias[n] ?? '–'}</td>)}</tr></tbody>
              </table>
              <div className="barra">
                <label>Desde <select value={origen} onChange={(e) => setOrigen(Number(e.target.value))}>
                  {NODOS.map((n) => <option key={n} value={n}>N{n}</option>)}</select></label>
                <button onClick={vender} disabled={ocupado}>Vender 1 unidad</button>
              </div>
            </>
          )}
      <p className="nota" role="status">{aviso}</p>
    </section>
  )
}

/** randomUUID solo existe en localhost o HTTPS. */
function uuid() {
  const b = crypto.getRandomValues(new Uint8Array(16))
  b[6] = (b[6] & 0x0f) | 0x40
  b[8] = (b[8] & 0x3f) | 0x80
  const h = [...b].map((x) => x.toString(16).padStart(2, '0')).join('')
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}`
}
