import { useEffect, useMemo, useRef } from 'react'
import { NODOS } from './datos.js'

export const FAMILIAS = {
  ELECCION: { nombre: 'Elección', color: '#b3261e' },
  CENTRALIZADO: { nombre: 'Servidor centralizado', color: '#0b5cad' },
  RICART_AGRAWALA: { nombre: 'Ricart y Agrawala', color: '#0b5cad' },
  TOKEN_RING: { nombre: 'Anillo de token', color: '#0b5cad' },
  RELOJES: { nombre: 'Relojes', color: '#6b3fa0' },
  CONSENSO: { nombre: 'Consenso', color: '#8a5a00' },
  DIAGNOSTICO: { nombre: 'Diagnóstico', color: '#56636f' },
}
export const familia = (a) => FAMILIAS[a] ?? { nombre: a, color: '#56636f' }

export const ALTO_CARRIL = 92
const ANCHO_ENVIO = 46
const ANCHO_RECEPCION = 24
const y = (n) => (n - 0.5) * ALTO_CARRIL

/**
 * Diagrama de espacio y tiempo. El eje horizontal es el orden de los eventos,
 * no la duración: así se distinguen mensajes que ocurren en el mismo milisegundo.
 */
function ubicar(mensajes) {
  const eventos = []
  for (const m of mensajes) {
    const salida = m.salida ?? m.envio ?? m.inicio
    eventos.push({ m, clase: 'salida', t: salida, l: m.lamport })
    if (m.recepcion) eventos.push({ m, clase: 'llegada', t: m.recepcion, l: m.lamport + 0.5 })
    else if (m.descarte) eventos.push({ m, clase: 'descarte', t: m.descarte, l: m.lamport + 0.5 })
  }
  eventos.sort((a, b) => a.t - b.t || a.l - b.l)
  let x = 24
  let previo = null
  const puntos = new Map()
  const pausas = []
  for (const e of eventos) {
    if (previo !== null && e.t - previo > 800) {
      pausas.push({ x: x + 14, segundos: (e.t - previo) / 1000 })
      x += 54
    }
    const p = puntos.get(e.m.id) ?? { m: e.m }
    p[e.clase] = x
    puntos.set(e.m.id, p)
    x += e.clase === 'salida' ? ANCHO_ENVIO : ANCHO_RECEPCION
    previo = e.t
  }
  return { puntos: [...puntos.values()], pausas, ancho: x + 40 }
}

function Flecha({ p }) {
  const { m } = p
  const color = familia(m.algoritmo).color
  const y1 = y(m.origen)
  const y2 = y(m.destino)
  const detalle = `${m.tipo} N${m.origen} a N${m.destino}, Lamport ${m.lamport}${m.epoca ? `, época ${m.epoca}` : ''}`
  if (m.origen === m.destino) {
    const fin = p.llegada ?? p.salida + 20
    return (
      <g>
        <title>{detalle}</title>
        <path d={`M${p.salida},${y1} C${p.salida},${y1 - 34} ${fin},${y1 - 34} ${fin},${y1 - 5}`}
          fill="none" stroke={color} strokeWidth="1.6" markerEnd={`url(#punta-${m.algoritmo})`} />
        <circle cx={p.salida} cy={y1} r="3.5" fill={color} />
        <text x={(p.salida + fin) / 2} y={y1 - 32} textAnchor="middle" fill={color} className="etiqueta">{m.tipo}</text>
      </g>
    )
  }
  const perdido = p.descarte !== undefined
  const fin = p.llegada ?? p.descarte ?? p.salida + 30
  // Un mensaje perdido o en camino se dibuja solo hasta la mitad.
  const parte = p.llegada ? 1 : 0.5
  const x2 = p.salida + (fin - p.salida) * parte
  const yf = y1 + (y2 - y1) * parte
  const giro = (Math.atan2(y2 - y1, fin - p.salida) * 180) / Math.PI
  const lectura = giro < -90 || giro > 90 ? giro + 180 : giro
  // Cerca del destino: los envíos de una misma ráfaga salen casi juntos.
  const saltos = Math.abs(m.destino - m.origen)
  const tramo = p.llegada ? (saltos - 0.5) / saltos : 0.3
  const xt = p.salida + (fin - p.salida) * tramo
  const yt = y1 + (y2 - y1) * tramo
  return (
    <g>
      <title>{detalle}{perdido ? ', descartado' : ''}</title>
      <line x1={p.salida} y1={y1} x2={x2} y2={yf} stroke={color} strokeWidth="1.6"
        strokeDasharray={p.llegada ? undefined : '4 4'}
        markerEnd={p.llegada ? `url(#punta-${m.algoritmo})` : undefined} />
      <circle cx={p.salida} cy={y1} r="3.5" fill={color} />
      {perdido && <path d={`M${x2 - 5},${yf - 5}l10,10m0,-10l-10,10`} stroke={color} strokeWidth="2.4" />}
      <text transform={`translate(${xt},${yt}) rotate(${lectura}) translate(0,-4)`} textAnchor="middle"
        fill={color} className="etiqueta">{m.tipo}</text>
    </g>
  )
}

export default function Diagrama({ mensajes, estado, seguir }) {
  const caja = useRef(null)
  const { puntos, pausas, ancho } = useMemo(() => ubicar(mensajes), [mensajes])
  useEffect(() => {
    if (seguir && caja.current) caja.current.scrollLeft = caja.current.scrollWidth
  }, [ancho, seguir])
  const alto = NODOS.length * ALTO_CARRIL
  return (
    <div className="lienzo" ref={caja} tabIndex="0" role="region" aria-label="Diagrama de mensajes entre nodos">
      <svg width={ancho} height={alto} style={{ minWidth: '100%' }}>
        <defs>
          {Object.entries(FAMILIAS).map(([clave, f]) => (
            <marker key={clave} id={`punta-${clave}`} viewBox="0 0 8 8" refX="8" refY="4" markerWidth="7" markerHeight="7" orient="auto">
              <path d="M0,0 L8,4 L0,8 z" fill={f.color} />
            </marker>
          ))}
        </defs>
        {NODOS.map((n) => (
          <line key={n} x1="0" x2="100%" y1={y(n)} y2={y(n)}
            className={estado.nodos[n]?.activo === false ? 'carril caido' : 'carril'} />
        ))}
        {pausas.map((p) => (
          <g key={p.x} className="pausa">
            <line x1={p.x} x2={p.x} y1="0" y2={alto} />
            <text x={p.x + 4} y="11">{p.segundos.toLocaleString('es-EC', { maximumFractionDigits: p.segundos < 10 ? 1 : 0 })} s</text>
          </g>
        ))}
        {puntos.map((p) => <Flecha key={p.m.id} p={p} />)}
      </svg>
      {!mensajes.length && <p className="vacio">Aún no hay mensajes. Inicia una elección o registra una venta para verlos aquí.</p>}
    </div>
  )
}
