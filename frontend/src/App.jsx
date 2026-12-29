import { useMemo, useState } from 'react'
import Diagrama, { familia } from './Diagrama.jsx'
import Venta from './Venta.jsx'
import { NODOS, nodo, useEstado, useMensajes } from './datos.js'

const hora = (ms) => new Date(ms).toLocaleTimeString('es-EC', { hour12: false }) + '.' + String(ms % 1000).padStart(3, '0')

function resumen(estado) {
  if (!estado.listo) return 'Consultando los nodos'
  const activos = NODOS.filter((n) => estado.nodos[n].activo)
  if (!activos.length) return 'Ningún nodo responde'
  const lideres = new Map()
  for (const n of activos) {
    const e = estado.nodos[n].eleccion
    if (e) lideres.set(`${e.coordinador}/${e.epoca}`, e)
  }
  if (!lideres.size) return estado.control ? `N${estado.control.coordinadorId} es el coordinador fijo` : 'Sin elección automática'
  const vistas = [...lideres.values()]
  if (vistas.some((e) => e.coordinador === null)) return 'Elección en curso'
  if (vistas.length > 1) return 'Los nodos no coinciden en el coordinador'
  return `N${vistas[0].coordinador} coordina en la época ${vistas[0].epoca}`
}

function FichaNodo({ n, datos, latidos, refrescar }) {
  const [error, setError] = useState(null)
  const e = datos?.eleccion
  const aislado = datos?.fallos.some((r) => r.accion === 'DESCARTAR' && r.sentido === 'AMBOS' && !r.tipo)
  const hacer = async (ruta, cuerpo, metodo) => {
    try {
      await nodo(n, ruta, cuerpo, metodo)
      setError(null)
    } catch {
      setError('El nodo no respondió')
    }
    refrescar()
  }
  let rol = 'Consultando'
  if (datos && !datos.activo) rol = 'Detenido'
  else if (datos && !e) rol = 'Activo'
  else if (e) {
    rol = e.cambiandoEpoca ? 'Cambia la época'
      : { COORDINADOR: 'Coordinador', SEGUIDOR: `Sigue a N${e.coordinador}`, SIN_COORDINADOR: 'En elección' }[e.rol]
  }
  return (
    <div className={`ficha ${datos?.activo === false ? 'detenido' : ''} ${e?.rol === 'COORDINADOR' ? 'lider' : ''}`}>
      <div className="identidad">
        <strong>N{n}</strong>
        {datos?.activo && <span key={latidos ?? 0} className="latido" title="Heartbeat enviado" />}
      </div>
      <div className="datos">
        <span className="rol">{rol}</span>
        {datos?.activo
          ? <><span>{e ? `Época ${e.epoca}` : 'Sin elección'}</span><span>Lamport {datos.lamport}</span></>
          : <span>Sin respuesta</span>}
        {error && <span role="alert" className="error">{error}</span>}
        {!error && datos?.fallos.length > 0 && (
          <span className="fallo">{aislado ? 'Aislado' : datos.fallos.map((r) =>
            `${r.accion === 'RETRASAR' ? `Retrasa ${r.retrasoMs} ms` : 'Pierde'} ${r.tipo ?? 'mensajes'}`).join(', ')}</span>
        )}
      </div>
      <div className="acciones">
        {datos?.fallos.length > 0
          ? <button onClick={() => hacer('fallos', undefined, 'DELETE')}>Quitar fallos</button>
          : (
            <select aria-label={`Fallo para N${n}`} value="" disabled={!datos?.activo} onChange={(ev) => {
              const v = ev.target.value
              if (v === 'aislar') hacer('fallos/aislar', undefined, 'POST')
              if (v === 'latidos') hacer('fallos', { accion: 'DESCARTAR', tipo: 'HEARTBEAT' })
              if (v === 'retraso') hacer('fallos', { accion: 'RETRASAR', retrasoMs: 1500 })
              if (v === 'perdida') hacer('fallos', { accion: 'DESCARTAR', probabilidad: 0.3 })
            }}>
              <option value="">Provocar fallo</option>
              <option value="aislar">Aislar el nodo</option>
              <option value="latidos">Perder sus heartbeats</option>
              <option value="retraso">Retrasar 1,5 s</option>
              <option value="perdida">Perder el 30 %</option>
            </select>
          )}
      </div>
    </div>
  )
}

function Elecciones({ estado }) {
  // Un cambio de coordinador, visto por todos los nodos que lo registraron.
  const cambios = useMemo(() => {
    const grupos = new Map()
    for (const n of NODOS) {
      for (const r of estado.nodos[n]?.eleccion?.historial ?? []) {
        const clave = `${r.coordinador}/${r.epoca}`
        const g = grupos.get(clave) ?? { coordinador: r.coordinador, epoca: r.epoca, nodos: new Set(), fin: 0, inicio: Infinity }
        g.nodos.add(n)
        // Un nodo que se une después no alarga la medida del cambio original.
        if (r.detectadoMs) g.inicio = Math.min(g.inicio, r.detectadoMs)
        g.registros = [...(g.registros ?? []), r]
        grupos.set(clave, g)
      }
    }
    return [...grupos.values()].map((g) => {
      const primero = Math.min(...g.registros.map((r) => r.acordadoMs))
      const cercanos = g.registros.filter((r) => r.acordadoMs - primero < 2000)
      return { ...g, momento: primero, duracion: Number.isFinite(g.inicio) && g.inicio <= primero
        ? Math.max(...cercanos.map((r) => r.acordadoMs)) - g.inicio : null }
    }).sort((a, b) => b.momento - a.momento).slice(0, 8)
  }, [estado])
  return (
    <section>
      <h2>Cambios de coordinador</h2>
      {cambios.length ? (
        <table>
          <thead><tr><th>Hora</th><th>Coordinador</th><th className="num">Época</th><th className="num">Elección</th></tr></thead>
          <tbody>{cambios.map((c) => (
            <tr key={`${c.coordinador}/${c.epoca}/${c.momento}`}>
              <td>{hora(c.momento).slice(0, 8)}</td><td>N{c.coordinador}</td><td className="num">{c.epoca}</td>
              <td className="num">{c.duracion === null ? 'Solo anuncio' : `${c.duracion.toLocaleString('es-EC')} ms`}</td>
            </tr>))}
          </tbody>
        </table>
      ) : <p className="nota">Todavía no se registra ningún cambio.</p>}
    </section>
  )
}

export default function App() {
  const [estado, refrescar] = useEstado()
  const { mensajes, latidos, conectado, limpiar } = useMensajes()
  const [filtro, setFiltro] = useState('')
  const [congelado, setCongelado] = useState(null)
  const fuente = congelado ?? mensajes
  const visibles = useMemo(() => fuente.filter((m) => !filtro || m.algoritmo === filtro), [fuente, filtro])
  const algoritmos = [...new Set(mensajes.map((m) => m.algoritmo))].sort()
  const conteo = useMemo(() => {
    const c = new Map()
    for (const m of visibles) {
      const clave = `${m.algoritmo}/${m.tipo}`
      const v = c.get(clave) ?? { algoritmo: m.algoritmo, tipo: m.tipo, enviados: 0, perdidos: 0 }
      v.enviados += 1
      if (m.descarte) v.perdidos += 1
      c.set(clave, v)
    }
    return [...c.values()].sort((a, b) => a.algoritmo.localeCompare(b.algoritmo) || b.enviados - a.enviados)
  }, [visibles])
  const elegible = NODOS.find((n) => estado.nodos[n]?.eleccion)
  const algoritmo = elegible && estado.nodos[elegible].eleccion.algoritmo

  return (
    <main>
      <header>
        <div>
          <h1 aria-live="polite">{resumen(estado)}</h1>
          <p>
            {algoritmo ? `Elección por ${algoritmo === 'BULLY' ? 'Bully' : 'Anillo'}. ` : ''}
            {estado.control
              ? `Inventario en la época ${estado.control.epoca}, escrituras ${estado.control.habilitada ? 'habilitadas' : 'suspendidas'}.`
              : estado.listo && 'El servicio de inventario no responde: no se puede cambiar de coordinador ni vender.'}
          </p>
        </div>
        <button className="principal" disabled={!elegible} onClick={() => {
          // El nodo menor recorre el camino más largo de Bully.
          nodo(elegible, 'eleccion/iniciar', undefined, 'POST').then(refrescar, refrescar)
        }}>Iniciar elección{elegible ? ` desde N${elegible}` : ''}</button>
      </header>

      <section className="diagrama">
        <div className="barra">
          <h2>Mensajes entre nodos</h2>
          <label>Mostrar <select value={filtro} onChange={(e) => setFiltro(e.target.value)}>
            <option value="">todos</option>
            {algoritmos.map((a) => <option key={a} value={a}>{familia(a).nombre}</option>)}
          </select></label>
          <button aria-pressed={!!congelado} onClick={() => setCongelado(congelado ? null : mensajes)}>{congelado ? 'Reanudar' : 'Pausar'}</button>
          <button onClick={() => { limpiar(); setCongelado(null) }}>Vaciar</button>
          <span className={conectado ? 'enlace' : 'enlace error'}>{conectado ? 'Recibiendo de RabbitMQ' : 'Sin conexión con RabbitMQ; reintentando'}</span>
        </div>
        <div className="carriles">
          <div className="fichas">{NODOS.map((n) => (
            <FichaNodo key={n} n={n} datos={estado.nodos[n]} latidos={latidos[n]} refrescar={refrescar} />))}</div>
          <Diagrama mensajes={visibles.slice(-60)} estado={estado} seguir={!congelado} />
        </div>
      </section>

      <div className="inferior">
        <section>
          <h2>Registro</h2>
          <div className="registro" tabIndex="0" role="region" aria-label="Registro de mensajes">
            <table>
              <thead><tr><th>Hora</th><th>Mensaje</th><th>Ruta</th><th className="num">Lamport</th><th className="num">Época</th><th className="resultado">Resultado</th></tr></thead>
              <tbody>{visibles.slice(-80).reverse().map((m) => (
                <tr key={m.id}>
                  <td>{hora(m.inicio)}</td>
                  <td style={{ color: familia(m.algoritmo).color }}>{m.tipo}</td>
                  <td>N{m.origen} a N{m.destino}</td>
                  <td className="num">{m.lamport}</td>
                  <td className="num">{m.epoca || ''}</td>
                  <td className="resultado">{m.descarte ? 'Perdido' : m.recepcion ? (m.retraso ? `Recibido con ${m.retraso} ms de retraso` : 'Recibido') : 'Sin recibir'}</td>
                </tr>))}
              </tbody>
            </table>
          </div>
        </section>
        <div className="lateral">
          <Elecciones estado={estado} />
          <Venta estado={estado} />
          <section>
            <h2>Conteo por tipo</h2>
            {conteo.length ? (
              <table>
                <thead><tr><th>Mensaje</th><th className="num">Enviados</th><th className="num">Perdidos</th></tr></thead>
                <tbody>{conteo.map((c) => (
                  <tr key={c.algoritmo + c.tipo}>
                    <td style={{ color: familia(c.algoritmo).color }}>{c.tipo}</td>
                    <td className="num">{c.enviados}</td><td className="num">{c.perdidos}</td>
                  </tr>))}
                </tbody>
              </table>
            ) : <p className="nota">No incluye heartbeats.</p>}
          </section>
        </div>
      </div>
    </main>
  )
}
