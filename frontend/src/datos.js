import { useCallback, useEffect, useRef, useState } from 'react'
import { Client } from '@stomp/stompjs'

export const NODOS = [1, 2, 3, 4]
const MAX_MENSAJES = 400

export async function pedir(ruta, cuerpo, metodo) {
  const r = await fetch(ruta, {
    method: metodo ?? (cuerpo === undefined ? 'GET' : 'POST'),
    headers: cuerpo === undefined ? undefined : { 'Content-Type': 'application/json' },
    body: cuerpo === undefined ? undefined : JSON.stringify(cuerpo),
    signal: AbortSignal.timeout(4000),
  })
  const texto = await r.text()
  if (!r.ok) {
    const error = new Error(`HTTP ${r.status}`)
    error.estado = r.status
    throw error
  }
  return texto ? JSON.parse(texto) : null
}

export const nodo = (n, ruta, cuerpo, metodo) => pedir(`/api/nodos/${n}/${ruta}`, cuerpo, metodo)
export const inventario = (ruta, cuerpo) => pedir(`/api/inventario/${ruta}`, cuerpo)
export const catalogo = (ruta) => pedir(`/api/catalogo/${ruta}`)
export const ventas = (ruta = '', cuerpo, metodo) => pedir(`/api/ventas${ruta ? `/${ruta}` : ''}`, cuerpo, metodo)

/** Consulta periódica del estado de los nodos y de la autoridad de época. */
export function useEstado() {
  const [estado, setEstado] = useState({ nodos: {}, control: null, listo: false })
  const refrescar = useCallback(async () => {
    const consultas = NODOS.map(async (n) => {
      try {
        const [info, eleccion, fallos] = await Promise.all([
          nodo(n, 'nodo'),
          // Con ELECTION_ALGORITHM=FIJO esta ruta no existe.
          nodo(n, 'eleccion').catch((e) => { if (e.estado === 404) return null; throw e }),
          nodo(n, 'fallos'),
        ])
        return [n, { activo: true, lamport: info.lamport, eleccion, fallos }]
      } catch {
        return [n, { activo: false, fallos: [] }]
      }
    })
    const [pares, control] = await Promise.all([
      Promise.all(consultas),
      inventario('control').catch(() => null),
    ])
    setEstado({ nodos: Object.fromEntries(pares), control, listo: true })
  }, [])
  useEffect(() => {
    let activo = true
    let espera
    const ciclo = async () => {
      await refrescar()
      if (activo) espera = setTimeout(ciclo, 1000)
    }
    ciclo()
    return () => { activo = false; clearTimeout(espera) }
  }, [refrescar])
  return [estado, refrescar]
}

/** Une el envío y la recepción de un mismo mensaje por su identificador. */
function incorporar(mapa, e) {
  const previo = mapa.get(e.id) ?? {
    id: e.id, algoritmo: e.algoritmo, tipo: e.tipo, origen: e.origen, destino: e.destino,
    lamport: e.lamport, epoca: e.epoca, recurso: e.recurso, inicio: e.instanteMs,
  }
  const m = { ...previo, inicio: Math.min(previo.inicio, e.instanteMs) }
  if (e.evento === 'ENVIO') m.envio = e.instanteMs
  if (e.evento === 'RECEPCION') m.recepcion = e.instanteMs
  if (e.evento === 'RETRASO') { m.retraso = e.retrasoMs; m.salida = e.instanteMs }
  if (e.evento.startsWith('DESCARTE')) m.descarte = e.instanteMs
  mapa.set(e.id, m)
}

/** Suscripción a inventario.monitor por Web STOMP. */
export function useMensajes() {
  const mapa = useRef(new Map())
  const [mensajes, setMensajes] = useState([])
  const [latidos, setLatidos] = useState({})
  const [conectado, setConectado] = useState(false)

  useEffect(() => {
    let pendiente = false
    const publicar = () => {
      if (pendiente) return
      pendiente = true
      setTimeout(() => {
        pendiente = false
        const lista = [...mapa.current.values()].sort((a, b) => a.inicio - b.inicio || a.lamport - b.lamport)
        if (lista.length > MAX_MENSAJES) {
          for (const viejo of lista.splice(0, lista.length - MAX_MENSAJES)) mapa.current.delete(viejo.id)
        }
        setMensajes(lista)
      }, 150)
    }
    const historial = () => NODOS.forEach((n) => nodo(n, 'mensajes')
      .then((lista) => { lista.forEach((e) => incorporar(mapa.current, e)); publicar() })
      .catch(() => {}))

    const protocolo = location.protocol === 'https:' ? 'wss' : 'ws'
    const cliente = new Client({
      brokerURL: `${protocolo}://${location.host}/ws`,
      connectHeaders: {
        login: import.meta.env.VITE_STOMP_USER ?? 'inventario',
        passcode: import.meta.env.VITE_STOMP_PASSWORD ?? 'inventario_dev',
      },
      reconnectDelay: 2000,
      onConnect: () => {
        setConectado(true)
        historial()
        cliente.subscribe('/exchange/inventario.monitor/#', (marco) => {
          const e = JSON.parse(marco.body)
          if (e.tipo === 'HEARTBEAT') {
            if (e.evento === 'ENVIO') setLatidos((l) => ({ ...l, [e.origen]: (l[e.origen] ?? 0) + 1 }))
            return
          }
          incorporar(mapa.current, e)
          publicar()
        })
      },
      onWebSocketClose: () => setConectado(false),
    })
    cliente.activate()
    return () => { cliente.deactivate() }
  }, [])

  const limpiar = () => { mapa.current.clear(); setMensajes([]) }
  return { mensajes, latidos, conectado, limpiar }
}
