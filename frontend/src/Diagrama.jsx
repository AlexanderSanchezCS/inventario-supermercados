function hora(ms) {
  return new Date(ms).toLocaleTimeString('es-EC', { hour12: false })
}

function descripcion(mensaje) {
  const ruta = `N${mensaje.origen} → N${mensaje.destino}`
  const recurso = mensaje.recurso ? ` · ${mensaje.recurso}` : ''
  if (mensaje.descarte) return `${ruta}${recurso} · mensaje descartado`
  if (mensaje.retraso) return `${ruta}${recurso} · retraso ${mensaje.retraso} ms`
  if (mensaje.recepcion) return `${ruta}${recurso} · recibido`
  return `${ruta}${recurso}`
}

// Componente por vista: presenta el flujo recibido por el Observer useMensajes().
export default function Diagrama({ mensajes, conectado, limpiar }) {
  const recientes = [...mensajes].sort((a, b) => b.inicio - a.inicio).slice(0, 80)
  return (
    <section className="bloque caja panel-mensajes">
      <div className="cabecera-mensajes">
        <h2>Mensajes</h2>
        <span className={conectado ? 'muted' : 'fallo'}>{conectado ? 'Recibiendo de RabbitMQ' : 'Sin conexión con RabbitMQ'}</span>
        <button className="enlace" onClick={limpiar}>Limpiar</button>
      </div>
      <div className="registro-mensajes" aria-live="polite">
        {recientes.length ? recientes.map((mensaje) => (
          <div className="mensaje" key={mensaje.id}>
            <time>{hora(mensaje.inicio)}</time>
            <b className={mensaje.descarte ? 'fallo' : mensaje.recepcion ? 'correcto' : ''}>{mensaje.tipo}</b>
            <span>{descripcion(mensaje)}</span>
          </div>
        )) : <p className="sin-mensajes">Todavía no hay mensajes observados.</p>}
      </div>
    </section>
  )
}
