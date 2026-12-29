import { Fragment, useCallback, useEffect, useMemo, useState } from 'react'
import Diagrama from './Diagrama.jsx'
import { SimulacionConcurrente, enviarVenta } from './Venta.jsx'
import { NODOS, catalogo, inventario, nodo, ventas as consultarVentas, useEstado, useMensajes } from './datos.js'

const ICONS = {
  bag: <><path d="M20 14h24l4 8v30a3 3 0 0 1-3 3H19a3 3 0 0 1-3-3V22z" /><path d="M16 22h32" /><rect x="24" y="31" width="16" height="12" rx="1" /></>,
  carton: <><path d="M22 24l5-12h10l5 12v31H22z" /><path d="M22 24h20M27 12l-2 12" /><rect x="26" y="34" width="12" height="10" rx="1" /></>,
  bottle: <><path d="M28 7h8v8l5 7v30a3 3 0 0 1-3 3H26a3 3 0 0 1-3-3V22l5-7z" /><path d="M28 15h8" /><rect x="26" y="32" width="12" height="12" rx="1" /></>,
  can: <><ellipse cx="32" cy="24" rx="15" ry="5" /><path d="M17 24v16c0 2.8 6.7 5 15 5s15-2.2 15-5V24" /><path d="M17 31c0 2.8 6.7 5 15 5s15-2.2 15-5" /></>,
  sack: <><path d="M18 18l4-5 4 5 4-5 4 5 4-5 4 5 4-5v37a3 3 0 0 1-3 3H21a3 3 0 0 1-3-3z" /><rect x="24" y="31" width="16" height="12" rx="1" /></>,
  pasta: <><rect x="14" y="18" width="36" height="30" rx="3" /><path d="M20 28c3-3 5 3 8 0s5 3 8 0 5 3 8 0M20 36c3-3 5 3 8 0s5 3 8 0 5 3 8 0" /></>,
  coffee: <><path d="M20 12h24v40a3 3 0 0 1-3 3H23a3 3 0 0 1-3-3z" /><path d="M20 20h24" /><circle cx="32" cy="34" r="5" /></>,
  cheese: <><path d="M10 40l26-18 18 10v14H10z" /><path d="M10 40h44" /><circle cx="24" cy="44" r="1.5" /><circle cx="40" cy="36" r="2" /></>,
}

// Strategy: cada SKU selecciona su ilustración SVG local.
const IMAGENES_PRODUCTO = {
  'SKU-001': '/productos/sku-001.svg',
  'SKU-002': '/productos/sku-002.svg',
  'SKU-003': '/productos/sku-003.svg',
  'SKU-004': '/productos/sku-004.svg',
  'SKU-005': '/productos/sku-005.svg',
  'SKU-006': '/productos/sku-006.svg',
  'SKU-007': '/productos/sku-007.svg',
  'SKU-008': '/productos/sku-008.svg',
  'SKU-009': '/productos/sku-009.svg',
  'SKU-010': '/productos/sku-010.svg',
}

const normalizar = (texto = '') => texto.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase()

// Strategy: escoge el SVG de línea según la categoría y el nombre del artículo.
function tipoIcono(producto) {
  const texto = normalizar(`${producto.categoria} ${producto.nombre}`)
  if (/ques|lacteo|yogur/.test(texto)) return 'cheese'
  if (/cafe/.test(texto)) return 'coffee'
  if (/pasta|fideo/.test(texto)) return 'pasta'
  if (/atun|conserva|enlat|lata/.test(texto)) return 'can'
  if (/leche|bebida|lactea/.test(texto)) return 'carton'
  if (/aceite|botella|limpieza|detergente/.test(texto)) return 'bottle'
  if (/arroz|azucar|harina|grano|legumbre/.test(texto)) return 'sack'
  return 'bag'
}

function IconoProducto({ producto }) {
  return (
    <svg aria-hidden="true" viewBox="0 0 64 64" fill="none" stroke="currentColor"
      strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round">
      {ICONS[tipoIcono(producto)]}
    </svg>
  )
}

function ImagenProducto({ producto }) {
  const imagen = IMAGENES_PRODUCTO[producto.productoId]
  return imagen
    ? <img src={imagen} alt={producto.nombre} loading="lazy" />
    : <IconoProducto producto={producto} />
}

// Observer: este hook mantiene las vistas suscritas al catálogo real.
function useCatalogo() {
  const [productos, setProductos] = useState([])
  const [sucursales, setSucursales] = useState([])
  const [cargando, setCargando] = useState(true)
  const [error, setError] = useState('')

  const recargar = useCallback(async () => {
    try {
      const [listaProductos, listaSucursales] = await Promise.all([
        catalogo('productos'),
        catalogo('sucursales'),
      ])
      setProductos(listaProductos.filter((producto) => producto.activo))
      setSucursales(listaSucursales.filter((sucursal) => sucursal.activa))
      setError('')
    } catch (e) {
      setError(`No se pudo cargar el catálogo: ${e.message}`)
    } finally {
      setCargando(false)
    }
  }, [])

  useEffect(() => { recargar() }, [recargar])
  return { productos, sucursales, cargando, error, recargar }
}

async function consultarStock(productoId, sucursalId) {
  try {
    const stock = await inventario(`stock/${encodeURIComponent(productoId)}/${encodeURIComponent(sucursalId)}`)
    return stock.stock
  } catch (e) {
    if (e.estado === 404) return null
    throw e
  }
}

// Observer: consulta existencias periódicamente y publica cada nueva fotografía en React.
function useExistencias(productos, sucursales) {
  const [existencias, setExistencias] = useState({})
  const [cargando, setCargando] = useState(true)
  const [error, setError] = useState('')
  const claves = useMemo(
    () => productos.flatMap((producto) => sucursales.map((sucursal) => [producto.productoId, sucursal.sucursalId])),
    [productos, sucursales],
  )

  const recargar = useCallback(async () => {
    if (!claves.length) {
      setExistencias({})
      setCargando(false)
      return
    }
    try {
      const pares = await Promise.all(claves.map(async ([productoId, sucursalId]) => [
        `${productoId}:${sucursalId}`,
        await consultarStock(productoId, sucursalId),
      ]))
      setExistencias(Object.fromEntries(pares))
      setError('')
    } catch (e) {
      setError(`No se pudieron consultar todas las existencias: ${e.message}`)
    } finally {
      setCargando(false)
    }
  }, [claves])

  useEffect(() => {
    recargar()
    const intervalo = setInterval(recargar, 5000)
    return () => clearInterval(intervalo)
  }, [recargar])

  return { existencias, cargando, error, recargar }
}

// Observer: reloj virtual por nodo, separado de los datos de elección y mensajería.
function useRelojes() {
  const [relojes, setRelojes] = useState({})
  const [errores, setErrores] = useState({})

  const recargar = useCallback(async () => {
    const resultados = await Promise.all(NODOS.map(async (n) => {
      try {
        return [n, { reloj: await nodo(n, 'reloj'), error: '' }]
      } catch (e) {
        return [n, { reloj: null, error: `N${n}: ${e.message}` }]
      }
    }))
    setRelojes(Object.fromEntries(resultados.map(([n, valor]) => [n, valor.reloj])))
    setErrores(Object.fromEntries(resultados.filter(([, valor]) => valor.error).map(([n, valor]) => [n, valor.error])))
  }, [])

  useEffect(() => {
    recargar()
    const intervalo = setInterval(recargar, 2000)
    return () => clearInterval(intervalo)
  }, [recargar])
  return { relojes, errores, recargar }
}

const claveStock = (producto, sucursal) => `${producto}:${sucursal}`
const hora = (ms = Date.now()) => new Date(ms).toLocaleTimeString('es-EC', { hour12: false })
const errorTexto = (e) => e?.message ?? 'Error inesperado'

// Observer: carga el historial persistente y permite refrescarlo tras cada venta.
function useHistorialVentas() {
  const [historial, setHistorial] = useState([])
  const [error, setError] = useState('')

  const recargar = useCallback(async () => {
    try {
      const lista = await consultarVentas()
      if (!Array.isArray(lista)) throw new Error('El historial devolvió un formato inválido.')
      setHistorial(lista)
      setError('')
    } catch (e) {
      setError(`No se pudo cargar el historial de ventas: ${errorTexto(e)}`)
    }
  }, [])

  useEffect(() => { recargar() }, [recargar])
  return { historial, error, recargar }
}

function Precio({ valor }) {
  const [entero, centavos] = Number(valor).toFixed(2).split('.')
  return <div className="precio">$ {entero}<sup>{centavos}</sup></div>
}

function Cabecera({ activos, busqueda, setBusqueda, vista, setVista }) {
  const vistas = ['Resumen', 'Catálogo y venta', 'Inventario', 'Sistema distribuido']
  return (
    <header className="cabecera">
      <div className="barra-superior">
        <a href="#" className="marca" onClick={(e) => { e.preventDefault(); setVista('Resumen') }}>
          NEXO <span>Market</span>
        </a>
        <form className="buscador" role="search" onSubmit={(e) => { e.preventDefault(); setVista('Catálogo y venta') }}>
          <input value={busqueda} onChange={(e) => { setBusqueda(e.target.value); setVista('Catálogo y venta') }}
            placeholder="Buscar productos" aria-label="Buscar productos" />
          <button type="submit" aria-label="Buscar">
            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8">
              <circle cx="11" cy="11" r="7" /><path d="m20 20-4-4" />
            </svg>
          </button>
        </form>
        <div className="estado-cabecera">
          <i className={`punto ${activos === 4 ? 'correcto' : 'fallo'}`} />
          <span>{activos} de 4 nodos activos</span>
        </div>
      </div>
      <nav className="navegacion" aria-label="Secciones">
        {vistas.map((nombre) => (
          <button key={nombre} className={vista === nombre ? 'activo' : ''}
            aria-current={vista === nombre ? 'page' : undefined} onClick={() => setVista(nombre)}>
            {nombre}
          </button>
        ))}
      </nav>
    </header>
  )
}

function Titulo({ titulo, descripcion, enlace, onEnlace }) {
  return (
    <div className="encabezado-vista">
      <div><h1>{titulo}</h1>{descripcion && <p className="bajada">{descripcion}</p>}</div>
      {enlace && <button className="enlace" onClick={onEnlace}>{enlace}</button>}
    </div>
  )
}

// Componente por vista: cifras tomadas de catálogo, inventario y los cuatro nodos.
function VistaResumen({ activos, productos, sucursales, irCatalogo, irSistema }) {
  const algoritmos = [
    ['reloj', 'Lamport', 'Relojes lógicos para ordenar los eventos de todos los nodos.'],
    ['sincronizar', 'Berkeley', 'El coordinador promedia los relojes físicos y los ajusta.'],
    ['candado', 'Servidor centralizado', 'Una sola caja a la vez vende el mismo producto.'],
    ['bully', 'Bully', 'Si cae el coordinador, el nodo de mayor ID toma su lugar.'],
    ['escudo', 'OM(1)', 'Acuerdo sobre un ajuste aunque un nodo mienta.'],
  ]
  return (
    <section className="vista">
      <div className="caja">
        <div className="intro">
          <small>Proyecto integrador · Sistemas Distribuidos · UNL</small>
          <h1>Un inventario, cuatro sucursales, cuatro nodos que se ponen de acuerdo.</h1>
          <p>NEXO mantiene consistentes el catálogo, las existencias y las ventas de una cadena de supermercados, aunque las operaciones ocurran al mismo tiempo o falle un nodo.</p>
          <div className="acciones">
            <button className="boton" onClick={irCatalogo}>Entrar al catálogo</button>
            <button className="boton contorno" onClick={irSistema}>Ver el sistema distribuido</button>
          </div>
        </div>
        <div className="cifras">
          <div><b>{sucursales.length}</b><span>Sucursales</span></div>
          <div><b>{activos} / 4</b><span>Nodos activos</span></div>
          <div><b>{productos.length}</b><span>Productos</span></div>
          <div><b>5</b><span>Algoritmos distribuidos</span></div>
        </div>
      </div>
      <section className="bloque">
        <div className="encabezado-vista"><h2>Algoritmos del sistema</h2>
          <button className="enlace" onClick={irSistema}>Verlos en funcionamiento</button></div>
        <div className="mosaico">
          {algoritmos.map(([icono, titulo, texto]) => (
            <article className="mosaico-tile" key={titulo}>
              <IconoSistema tipo={icono} />
              <b>{titulo}</b><p>{texto}</p>
            </article>
          ))}
        </div>
      </section>
      <section className="bloque">
        <div className="encabezado-vista"><h2>Arquitectura</h2></div>
        <div className="caja flujo">
          <span>Panel React</span><i>—</i><span>APIs REST</span><i>—</i><span>Nodos N1–N4</span>
          <i>—</i><span>RabbitMQ</span><i>—</i><span>Inventario y catálogo</span><i>—</i><span>PostgreSQL</span>
        </div>
      </section>
    </section>
  )
}

function IconoSistema({ tipo }) {
  const iconos = {
    reloj: <><circle cx="12" cy="12" r="9" /><path d="M12 7v5l3 2" /></>,
    sincronizar: <><path d="M20 11a8 8 0 0 0-14.3-4.9L4 8" /><path d="M4 4v4h4" /><path d="M4 13a8 8 0 0 0 14.3 4.9L20 16" /><path d="M20 20v-4h-4" /></>,
    candado: <><rect x="5" y="11" width="14" height="9" rx="1.5" /><path d="M8 11V8a4 4 0 0 1 8 0v3" /></>,
    bully: <path d="M3 18h18L19 8l-4.5 4L12 5l-2.5 7L5 8z" />,
    escudo: <><path d="M12 3l8 3v6c0 4.5-3.4 8-8 9-4.6-1-8-4.5-8-9V6z" /><path d="m8.5 12 2.5 2.5 4.5-5" /></>,
  }
  return <svg className="icono-sistema" width="28" height="28" viewBox="0 0 24 24" fill="none"
    stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    {iconos[tipo]}
  </svg>
}

function VistaCatalogo({
  productos, sucursales, existencias, cargando, errorCatalogo, errorStock,
  filtroSucursal, setFiltroSucursal, sucursalVenta, setSucursalVenta,
  nodoVenta, setNodoVenta, busqueda, ocupado, vender, simular, resultadoSimulacion,
  simBusy, irInventario,
}) {
  const visibles = productos.filter((producto) => normalizar(`${producto.nombre} ${producto.categoria} ${producto.productoId}`)
    .includes(normalizar(busqueda)))
  return (
    <section className="vista">
      <Titulo titulo="Catálogo y venta" descripcion="Existencias por sucursal y ventas de prueba."
        enlace="Ver inventario completo" onEnlace={irInventario} />
      {errorCatalogo && <p className="aviso error" role="alert">{errorCatalogo}</p>}
      {errorStock && <p className="aviso error" role="alert">{errorStock}</p>}
      <div className="filtros" role="tablist" aria-label="Sucursal">
        <button role="tab" aria-selected={filtroSucursal === ''} className={filtroSucursal === '' ? 'activo' : ''}
          onClick={() => setFiltroSucursal('')}>Todas</button>
        {sucursales.map((sucursal) => (
          <button key={sucursal.sucursalId} role="tab" aria-selected={filtroSucursal === sucursal.sucursalId}
            className={filtroSucursal === sucursal.sucursalId ? 'activo' : ''}
            onClick={() => setFiltroSucursal(sucursal.sucursalId)}>{sucursal.nombre}</button>
        ))}
      </div>
      <div className="controles-venta">
        <label>Vender desde
          <select value={nodoVenta} onChange={(e) => setNodoVenta(Number(e.target.value))}>
            {NODOS.map((n) => <option key={n} value={n}>N{n}</option>)}
          </select>
        </label>
        <label>Sucursal de venta
          <select value={sucursalVenta} onChange={(e) => setSucursalVenta(e.target.value)}>
            {sucursales.map((s) => <option key={s.sucursalId} value={s.sucursalId}>{s.nombre}</option>)}
          </select>
        </label>
      </div>
      {cargando && <p className="nota">Consultando existencias…</p>}
      {!cargando && !errorCatalogo && productos.length === 0 && <p className="nota">El catálogo no tiene productos activos.</p>}
      <div className="productos">
        {visibles.map((producto) => {
          const cantidadDisponible = sucursales.filter((s) => (existencias[claveStock(producto.productoId, s.sucursalId)] ?? 0) > 0).length
          const sucursalesVisibles = filtroSucursal
            ? sucursales.filter((s) => s.sucursalId === filtroSucursal)
            : sucursales
          const elegido = sucursales.find((s) => s.sucursalId === sucursalVenta)
          const valorStock = elegido ? existencias[claveStock(producto.productoId, elegido.sucursalId)] : null
          return (
            <article className="caja producto" key={producto.productoId}>
              <div className="arte"><ImagenProducto producto={producto} /></div>
              <div className="info-producto">
                <span className="nombre">{producto.nombre}</span>
                <span className="categoria">{producto.categoria}</span>
                <Precio valor={producto.precio} />
                <div className={`disponible ${cantidadDisponible === 0 ? 'agotado' : ''}`}>
                  {cantidadDisponible ? `Disponible en ${cantidadDisponible} de ${sucursales.length} sucursales` : 'Agotado'}
                </div>
                <div className="lista-stock">
                  {sucursalesVisibles.map((sucursal) => {
                    const stock = existencias[claveStock(producto.productoId, sucursal.sucursalId)]
                    return <Fragment key={sucursal.sucursalId}>
                      <span>{sucursal.nombre}</span>
                      <b className={stock === 0 ? 'agotado' : ''}>{stock === null || stock === undefined ? 'Sin registro' : stock === 0 ? 'Agotado' : `${stock} u.`}</b>
                    </Fragment>
                  })}
                </div>
                <button className="boton contorno boton-vender" disabled={ocupado || !elegido || valorStock === 0}
                  onClick={() => vender(producto, elegido)}>
                  Vender en {elegido?.nombre ?? 'sucursal'}
                </button>
              </div>
            </article>
          )
        })}
      </div>
      {!cargando && visibles.length === 0 && <p className="nota">No hay productos con ese nombre.</p>}
      <SimulacionConcurrente busy={simBusy} resultado={resultadoSimulacion} onSimular={simular} />
    </section>
  )
}

function VistaInventario({ productos, sucursales, existencias, movimientos, errorStock, errorVentas, onCargarStock, cargandoDemo }) {
  const claves = productos.flatMap((p) => sucursales.map((s) => existencias[claveStock(p.productoId, s.sucursalId)]))
  const registradas = claves.filter((valor) => valor !== null && valor !== undefined)
  const unidades = registradas.reduce((suma, cantidad) => suma + cantidad, 0)
  const bajo = registradas.filter((cantidad) => cantidad > 0 && cantidad <= 7).length
  const agotados = registradas.filter((cantidad) => cantidad === 0).length
  return (
    <section className="vista">
      <Titulo titulo="Inventario por sucursal" descripcion="Cantidades actuales y últimos movimientos." />
      <div className="acciones-inventario">
        <p className="nota">Los valores se consultan en ms-inventario; “Sin registro” indica un 404 de stock.</p>
        <button className="boton contorno" disabled={cargandoDemo || !productos.length || !sucursales.length}
          onClick={onCargarStock}>
          {cargandoDemo ? 'Cargando…' : 'Cargar stock de demostración'}
        </button>
      </div>
      {errorStock && <p className="aviso error" role="alert">{errorStock}</p>}
      {errorVentas && <p className="aviso error" role="alert">{errorVentas}</p>}
      <div className="caja resumen-stock">
        <div><b>{unidades}</b><span>Unidades en total</span></div>
        <div><b>{bajo}</b><span>Ubicaciones con stock bajo (≤ 7)</span></div>
        <div><b>{agotados}</b><span>Ubicaciones agotadas</span></div>
        <div><b>{movimientos.length}</b><span>Movimientos registrados</span></div>
      </div>
      <div className="bloque caja tabla-contenedor">
        <table>
          <thead><tr><th>Producto</th>{sucursales.map((s) => <th className="numero" key={s.sucursalId}>{s.nombre}</th>)}<th>Estado</th></tr></thead>
          <tbody>{productos.map((producto) => {
            const cantidades = sucursales.map((s) => existencias[claveStock(producto.productoId, s.sucursalId)])
            const registradasProducto = cantidades.filter((c) => c !== null && c !== undefined)
            const estadoProducto = registradasProducto.includes(0) ? 'Agotado'
              : registradasProducto.some((c) => c <= 7) ? 'Stock bajo'
                : registradasProducto.length ? 'Normal' : 'Sin registro'
            return <tr key={producto.productoId}>
              <td>{producto.nombre}<small className="detalle">{producto.productoId}</small></td>
              {cantidades.map((cantidad, indice) => (
                <td key={sucursales[indice].sucursalId}
                  className={`numero ${cantidad === 0 ? 'agotado' : cantidad > 0 && cantidad <= 7 ? 'bajo' : ''}`}>
                  {cantidad === null || cantidad === undefined ? 'Sin registro' : cantidad}
                </td>
              ))}
              <td><span className={`estado-stock ${estadoProducto === 'Agotado' ? 'agotado' : estadoProducto === 'Stock bajo' ? 'bajo' : ''}`}>
                {estadoProducto}
              </span></td>
            </tr>
          })}</tbody>
        </table>
      </div>
      <section className="bloque">
        <div className="encabezado-vista"><h2>Movimientos</h2></div>
        <div className="caja tabla-contenedor">
          <table>
            <thead><tr><th>Hora</th><th>Tipo</th><th>Producto</th><th>Sucursal</th><th className="numero">Cantidad</th><th>Origen</th></tr></thead>
            <tbody>{movimientos.length ? movimientos.map((m) => (
              <tr key={m.id}><td>{m.hora}</td><td>{m.tipo}</td><td>{m.producto}</td><td>{m.sucursal}</td>
                <td className="numero">{m.cantidad}</td><td>Caja N{m.nodo}</td></tr>
            )) : <tr><td colSpan={6} className="vacio-tabla">Todavía no hay ventas registradas.</td></tr>}</tbody>
          </table>
        </div>
      </section>
    </section>
  )
}

function aislado(datos) {
  return datos?.fallos?.some((regla) => regla.accion === 'DESCARTAR' && regla.sentido === 'AMBOS'
    && regla.origen === null && regla.destino === null && regla.tipo === null) ?? false
}

function coordinadorActual(estado) {
  const delControl = estado.control?.coordinadorId
  if (NODOS.includes(delControl)) return delControl
  const conteo = new Map()
  for (const n of NODOS) {
    const eleccion = estado.nodos[n]?.eleccion
    if (estado.nodos[n]?.activo && eleccion?.coordinador) {
      const cantidad = conteo.get(eleccion.coordinador) ?? 0
      conteo.set(eleccion.coordinador, cantidad + 1)
    }
  }
  return [...conteo.entries()].sort((a, b) => b[1] - a[1])[0]?.[0] ?? null
}

function FichaNodo({ numero, datos, reloj, esCoordinador, traidor }) {
  const activo = datos?.activo === true
  const estaAislado = activo && aislado(datos)
  const rol = !activo ? 'Sin respuesta' : estaAislado ? 'Aislado' : esCoordinador ? 'Coordinador' : traidor ? 'Traidor' : 'Participante'
  return (
    <article className={`nodo caja ${esCoordinador ? 'coordinador' : ''} ${!activo || estaAislado ? 'atenuado' : ''} ${traidor ? 'traidor' : ''}`}>
      <h3>N{numero}</h3>
      <div className="rol">{rol}</div>
      <dl>
        <dt>Época</dt><dd>{datos?.eleccion?.epoca ?? '—'}</dd>
        <dt>Lamport</dt><dd>{reloj?.lamport ?? datos?.lamport ?? '—'}</dd>
        <dt>Desfase Berkeley</dt><dd>{reloj ? `${reloj.desfaseMs > 0 ? '+' : ''}${reloj.desfaseMs} ms` : '—'}</dd>
      </dl>
    </article>
  )
}

function textoAplicacionConsenso(resultado) {
  const aplicacion = resultado.aplicacion
  if (aplicacion.estado === 'CONFIRMADA' && aplicacion.stockResultante !== null) {
    const stockAnterior = aplicacion.stockResultante - resultado.ajuste
    return `Aplicado al inventario: stock ${stockAnterior} → ${aplicacion.stockResultante}`
  }
  if (aplicacion.estado === 'NO_APLICA') {
    return resultado.decisiones.every(([, ronda]) => ronda.decision === 0)
      ? 'Sin ajuste: el comandante fue traidor'
      : 'Sin ajuste: no se aplicó una merma acordada.'
  }
  if (aplicacion.estado === 'SIN_STOCK') return 'Sin ajuste: stock insuficiente.'
  if (aplicacion.estado === 'PENDIENTE') return 'Aplicación al inventario pendiente.'
  return 'No se pudo aplicar el ajuste al inventario (ERROR).'
}

function VistaSistema({
  estado, relojes, erroresRelojes, activos, traidores, busy, onDetener,
  onReiniciar, onTraidor, onBerkeley, resultadoBerkeley, onConsenso,
  resultadoConsenso, mensajes, conectado, limpiarMensajes,
}) {
  const coordinador = coordinadorActual(estado)
  const nodosConsenso = NODOS.filter((n) => estado.nodos[n]?.activo && !aislado(estado.nodos[n])).length
  const deshabilitarConsenso = nodosConsenso < 4 || busy || !coordinador
  return (
    <section className="vista">
      <Titulo titulo="Sistema distribuido" descripcion="Coordinador, relojes y mensajes entre nodos." />
      <div className="nodos">
        {NODOS.map((n) => <FichaNodo key={n} numero={n} datos={estado.nodos[n]} reloj={relojes[n]}
          esCoordinador={n === coordinador} traidor={traidores[n] === true} />)}
      </div>
      {Object.values(erroresRelojes).length > 0 && <p className="aviso error" role="status">{Object.values(erroresRelojes).join(' · ')}</p>}
      <div className="columnas">
        <section className="caja relleno">
          <h2>Acciones de la demostración</h2>
          <p>Las acciones llaman los endpoints reales de los nodos y ms-inventario.</p>
          <div className="botones-accion">
            <button className="boton fallo-contorno" disabled={busy || !coordinador} onClick={onDetener}>Detener coordinador</button>
            <button className="boton contorno" disabled={busy} onClick={onTraidor}>
              {traidores[2] ? 'Volver leal a N2' : 'Volver traidor a N2'}
            </button>
            <button className="boton contorno" disabled={busy || !coordinador} onClick={onBerkeley}>Sincronizar relojes</button>
            <button className="boton" disabled={deshabilitarConsenso} onClick={onConsenso}>Proponer ajuste OM(1)</button>
            <button className="boton contorno" disabled={busy} onClick={onReiniciar}>Reiniciar</button>
          </div>
          {nodosConsenso < 4 && <p className="aviso">OM(1) necesita 4 nodos activos para tolerar un traidor (N ≥ 3f + 1).</p>}
        </section>
        <section className="caja relleno">
          <h2>Protocolos</h2><p>Secuencia y último resultado observado.</p>
          <div className="secuencia"><span>REQUEST</span><i>→</i><span>GRANT</span><i>→</i><span>RELEASE</span></div>
          <div className="secuencia"><span>ORDEN</span><i>→</i><span>REENVIO</span><i>→</i><span>Mayoría</span></div>
          <div className="resultado-protocolo" role="status">
            {resultadoConsenso && typeof resultadoConsenso === 'object'
              ? <>
                <b>{`OM(1) · ajuste ${resultadoConsenso.ajuste} · ${resultadoConsenso.recurso}`}</b>
                <ul className="decisiones">
                  {resultadoConsenso.decisiones.map(([n, ronda]) => (
                    <li key={n}>{`N${n} recibió ${Object.entries(ronda.valoresRecibidos)
                      .map(([origen, valor]) => `N${origen}: ${valor}`).join(', ')} · decide ${ronda.decision}`}</li>
                  ))}
                </ul>
                {resultadoConsenso.aplicacion && <p className="resultado-secundario">
                  {textoAplicacionConsenso(resultadoConsenso)}
                </p>}
              </>
              : resultadoConsenso || `Coordinador N${coordinador ?? '—'} · ${conectado ? 'mensajería conectada' : 'mensajería sin conexión'}`}
          </div>
          {resultadoBerkeley && <p className="resultado-secundario">Berkeley: promedio {resultadoBerkeley.promedio} ms · {resultadoBerkeley.mensajes} mensajes.</p>}
        </section>
      </div>
      <Diagrama mensajes={mensajes} conectado={conectado} limpiar={limpiarMensajes} />
    </section>
  )
}

export default function App() {
  const [estado, refrescarEstado] = useEstado()
  const { mensajes, conectado, limpiar } = useMensajes()
  const { productos, sucursales, cargando: cargandoCatalogo, error: errorCatalogo } = useCatalogo()
  const { existencias, cargando: cargandoStock, error: errorStock, recargar: recargarStocks } = useExistencias(productos, sucursales)
  const { historial: historialVentas, error: errorVentas, recargar: recargarVentas } = useHistorialVentas()
  const { relojes, errores: erroresRelojes, recargar: recargarRelojes } = useRelojes()
  const [vista, setVista] = useState('Resumen')
  const [busqueda, setBusqueda] = useState('')
  const [filtroSucursal, setFiltroSucursal] = useState('')
  const [sucursalVenta, setSucursalVenta] = useState('')
  const [nodoVenta, setNodoVenta] = useState(1)
  const [traidores, setTraidores] = useState({})
  const [resultadoAccion, setResultadoAccion] = useState('')
  const [resultadoBerkeley, setResultadoBerkeley] = useState(null)
  const [resultadoConsenso, setResultadoConsenso] = useState('')
  const [resultadoSimulacion, setResultadoSimulacion] = useState(null)
  const [busy, setBusy] = useState(false)
  const [simBusy, setSimBusy] = useState(false)
  const activos = NODOS.filter((n) => estado.nodos[n]?.activo).length
  const productosActivos = productos
  const branchesActivas = sucursales
  const movimientos = historialVentas.map((venta) => ({
    id: venta.ventaId,
    hora: venta.creadaEn ? hora(Date.parse(venta.creadaEn)) : '—',
    tipo: venta.estado === 'CONFIRMADA' ? 'Venta confirmada' : venta.estado,
    producto: productos.find((producto) => producto.productoId === venta.productoId)?.nombre ?? venta.productoId,
    sucursal: sucursales.find((sucursal) => sucursal.sucursalId === venta.sucursalId)?.nombre ?? venta.sucursalId,
    cantidad: venta.estado === 'CONFIRMADA' ? `-${venta.cantidad}` : '—',
    nodo: venta.nodoOrigen,
  }))

  useEffect(() => {
    if (!sucursales.length) return
    setSucursalVenta((anterior) => sucursales.some((s) => s.sucursalId === anterior) ? anterior : sucursales[0].sucursalId)
    setFiltroSucursal((anterior) => anterior && !sucursales.some((s) => s.sucursalId === anterior) ? '' : anterior)
  }, [sucursales])

  const vender = async (producto, sucursal) => {
    if (!sucursal || busy) return
    setBusy(true)
    setResultadoAccion(`N${nodoVenta} solicita acceso para ${producto.nombre} en ${sucursal.nombre}.`)
    try {
      const venta = await enviarVenta(nodoVenta, producto.productoId, sucursal.sucursalId)
      const estado = venta.estado === 'CONFIRMADA' ? 'Venta confirmada'
        : venta.estado === 'PENDIENTE' ? 'Venta pendiente de resolución' : venta.estado
      setResultadoAccion(`${estado} · ${producto.nombre} · ${sucursal.nombre}.`)
      await Promise.all([recargarStocks(), refrescarEstado(), recargarVentas()])
    } catch (e) {
      setResultadoAccion(`No se completó la venta: ${errorTexto(e)}`)
    } finally {
      setBusy(false)
    }
  }

  const cargarStockDemostracion = async () => {
    setBusy(true)
    let creados = 0
    let existentes = 0
    const errores = []
    let indice = 0
    for (const producto of productos) {
      for (const sucursal of sucursales) {
        try {
          const stockActual = await consultarStock(producto.productoId, sucursal.sucursalId)
          if (stockActual !== null) {
            existentes += 1
            indice += 1
            continue
          }
          const cantidad = 1 + ((indice * 7 + Math.floor(Date.now() / 1000)) % 30)
          try {
            await inventario('pruebas/stock', {
              productoId: producto.productoId,
              sucursalId: sucursal.sucursalId,
              stock: cantidad,
            })
            creados += 1
          } catch (error) {
            if (error.estado === 409) {
              const stockExistente = await consultarStock(producto.productoId, sucursal.sucursalId)
              if (stockExistente === null) {
                errores.push(`${producto.productoId}/${sucursal.sucursalId}: conflicto al crear y sin stock consultable.`)
              } else {
                existentes += 1
              }
            } else {
              errores.push(`${producto.productoId}/${sucursal.sucursalId}: ${errorTexto(error)}`)
            }
          }
        } catch (e) {
          errores.push(`${producto.productoId}/${sucursal.sucursalId}: ${errorTexto(e)}`)
        }
        indice += 1
      }
    }
    await recargarStocks()
    setResultadoAccion(errores.length
      ? `Stock de demostración parcial: ${creados} creados, ${existentes} existentes. ${errores.join(' · ')}`
      : `Stock de demostración listo: ${creados} creados, ${existentes} ya existían.`)
    setBusy(false)
  }

  const simularVentaConcurrente = async () => {
    if (!productos.length || !sucursales.length || simBusy) return
    setSimBusy(true)
    setResultadoSimulacion({ cargando: true, pasos: [], resultados: [] })
    const producto = productos.find((p) => p.productoId === 'SKU-001') ?? productos[0]
    const sucursalId = `S1-demo-${Date.now().toString(36)}`
    const recurso = `${producto.productoId}:${sucursalId}`
    try {
      await inventario('pruebas/stock', { productoId: producto.productoId, sucursalId, stock: 1 })
      const resultados = await Promise.all([1, 2].map((n) => enviarVenta(n, producto.productoId, sucursalId)))
      const coordinador = coordinadorActual(estado)
      if (!coordinador) throw new Error('No se pudo determinar el coordinador para consultar la auditoría.')
      const consulta = `centralizado/auditoria?recurso=${encodeURIComponent(recurso)}`
      const eventos = await nodo(coordinador, consulta)
      const esperados = resultados.map((op) => ({
        nodo: op.nodoOrigen,
        estado: op.estado,
        operacionId: op.operacionId ?? op.ventaId,
      }))
      const correctos = esperados.filter((r) => r.estado === 'CONFIRMADA').length === 1
        && esperados.filter((r) => r.estado === 'SIN_STOCK').length === 1
      setResultadoSimulacion({
        recurso,
        pasos: eventos.sort((a, b) => a.secuencia - b.secuencia),
        resultados: esperados,
        correcto: correctos,
        error: correctos ? '' : 'El clúster no produjo exactamente una CONFIRMADA y una SIN_STOCK.',
      })
      await Promise.all([refrescarEstado(), recargarStocks(), recargarVentas()])
    } catch (e) {
      setResultadoSimulacion({ error: `No se completó la simulación: ${errorTexto(e)}`, pasos: [], resultados: [] })
    } finally {
      setSimBusy(false)
    }
  }

  const sincronizarBerkeley = async () => {
    const coordinador = coordinadorActual(estado)
    if (!coordinador || busy) return
    setBusy(true)
    setResultadoAccion('')
    try {
      const resultado = await nodo(coordinador, 'berkeley/sincronizar', undefined, 'POST')
      setResultadoBerkeley(resultado)
      setResultadoAccion(`Berkeley completó la ronda ${resultado.operacionId} con N${resultado.coordinador}.`)
      await recargarRelojes()
    } catch (e) {
      setResultadoAccion(`No se completó Berkeley: ${errorTexto(e)}`)
    } finally {
      setBusy(false)
    }
  }

  const detenerCoordinador = async () => {
    const coordinador = coordinadorActual(estado)
    if (!coordinador || busy) return
    setBusy(true)
    setResultadoAccion(`Aislando N${coordinador}; esperando la elección Bully.`)
    try {
      await nodo(coordinador, 'fallos/aislar', undefined, 'POST')
      let elegido = null
      for (let intento = 0; intento < 30; intento += 1) {
        const informes = await Promise.all(NODOS.map(async (n) => {
          try {
            const [eleccion, reglas] = await Promise.all([nodo(n, 'eleccion'), nodo(n, 'fallos')])
            if (aislado({ fallos: reglas })) return null
            if (eleccion.fase !== 'INACTIVO' || eleccion.cambiandoEpoca || eleccion.coordinador === null) return null
            return `${eleccion.coordinador}/${eleccion.epoca}`
          } catch {
            return null
          }
        }))
        const grupos = new Map()
        for (const informe of informes.filter(Boolean)) grupos.set(informe, (grupos.get(informe) ?? 0) + 1)
        const consenso = [...grupos.entries()].sort((a, b) => b[1] - a[1])[0]
        if (consenso && consenso[1] >= 3 && Number(consenso[0].split('/')[0]) !== coordinador) {
          elegido = consenso[0]
          break
        }
        await new Promise((resolve) => setTimeout(resolve, 500))
      }
      if (!elegido) throw new Error('La elección no convergió en 15 segundos; revise el estado del clúster.')
      setResultadoAccion(`N${coordinador} aislado. Bully eligió N${elegido.split('/')[0]} en época ${elegido.split('/')[1]}.`)
      await refrescarEstado()
    } catch (e) {
      setResultadoAccion(`No se pudo completar la elección: ${errorTexto(e)}`)
    } finally {
      setBusy(false)
    }
  }

  const reiniciarFallos = async () => {
    setBusy(true)
    try {
      await Promise.all(NODOS.map((n) => nodo(n, 'fallos', undefined, 'DELETE')))
      setResultadoAccion('Fallos retirados en los cuatro nodos.')
      await Promise.all([refrescarEstado(), recargarRelojes()])
    } catch (e) {
      setResultadoAccion(`No se pudieron retirar todos los fallos: ${errorTexto(e)}`)
    } finally {
      setBusy(false)
    }
  }

  const cambiarTraidor = async () => {
    const activar = traidores[2] !== true
    setBusy(true)
    try {
      await nodo(2, `consenso/traidor?activo=${activar}`, undefined, 'PUT')
      setTraidores((actual) => ({ ...actual, 2: activar }))
      setResultadoAccion(`N2 ahora es ${activar ? 'traidor' : 'leal'}.`)
    } catch (e) {
      setResultadoAccion(`No se pudo cambiar el comportamiento de N2: ${errorTexto(e)}`)
    } finally {
      setBusy(false)
    }
  }

  const proponerOM1 = async () => {
    const disponibles = NODOS.filter((n) => estado.nodos[n]?.activo && !aislado(estado.nodos[n]))
    if (disponibles.length < 4) {
      setResultadoConsenso('OM(1) requiere N ≥ 3f + 1: con f = 1 deben estar activos los cuatro nodos.')
      return
    }
    const coordinador = coordinadorActual(estado)
    if (!coordinador || !productos.length || !sucursales.length || busy) return
    setBusy(true)
    setResultadoConsenso('Enviando ORDEN y esperando las decisiones de los tenientes…')
    try {
      const recurso = `${productos[0].productoId}:${sucursales[0].sucursalId}`
      const propuesta = await nodo(coordinador, 'consenso/ajustes', { recurso, ajuste: -3 })
      const id = propuesta.operacionId
      const tenientes = NODOS.filter((n) => n !== coordinador)
      const limite = Date.now() + 10000
      let decisiones = []
      while (Date.now() < limite) {
        decisiones = await Promise.all(tenientes.map(async (n) => {
          try {
            return [n, await nodo(n, `consenso/ajustes/${id}`)]
          } catch (e) {
            if (e.estado === 404) return [n, null]
            throw e
          }
        }))
        if (decisiones.every(([, estadoNodo]) => estadoNodo?.decision !== null && estadoNodo?.decision !== undefined)) break
        await new Promise((resolve) => setTimeout(resolve, 300))
      }
      if (decisiones.some(([, estadoNodo]) => !estadoNodo || estadoNodo.decision === null)) {
        throw new Error('No todos los tenientes publicaron una decisión dentro de 10 segundos.')
      }
      let rondaComandante
      while (Date.now() < limite) {
        rondaComandante = await nodo(coordinador, `consenso/ajustes/${id}`)
        if (rondaComandante.aplicacion?.estado !== 'PENDIENTE') break
        await new Promise((resolve) => setTimeout(resolve, 300))
      }
      if (!rondaComandante?.aplicacion) {
        throw new Error('El coordinador no publicó el estado de aplicación del ajuste.')
      }
      setResultadoConsenso({
        operacionId: id,
        recurso,
        ajuste: -3,
        decisiones,
        aplicacion: rondaComandante.aplicacion,
      })
      await recargarStocks()
    } catch (e) {
      setResultadoConsenso(`No se completó OM(1): ${errorTexto(e)}`)
    } finally {
      setBusy(false)
    }
  }

  return (
    <>
      <Cabecera activos={activos} busqueda={busqueda} setBusqueda={setBusqueda} vista={vista} setVista={setVista} />
      <main className="contenido">
        {resultadoAccion && <p className={`aviso ${/No se|ERROR|no se|parcial/i.test(resultadoAccion) ? 'error' : ''}`}
          role="status">{resultadoAccion}</p>}
        {vista === 'Resumen' && <VistaResumen activos={activos} productos={productosActivos} sucursales={branchesActivas}
          irCatalogo={() => setVista('Catálogo y venta')} irSistema={() => setVista('Sistema distribuido')} />}
        {vista === 'Catálogo y venta' && <VistaCatalogo productos={productos} sucursales={sucursales}
          existencias={existencias} cargando={cargandoCatalogo || cargandoStock} errorCatalogo={errorCatalogo}
          errorStock={errorStock} filtroSucursal={filtroSucursal} setFiltroSucursal={setFiltroSucursal}
          sucursalVenta={sucursalVenta} setSucursalVenta={setSucursalVenta} nodoVenta={nodoVenta}
          setNodoVenta={setNodoVenta} busqueda={busqueda} ocupado={busy} vender={vender}
          simular={simularVentaConcurrente} resultadoSimulacion={resultadoSimulacion} simBusy={simBusy}
          irInventario={() => setVista('Inventario')} />}
        {vista === 'Inventario' && <VistaInventario productos={productos} sucursales={sucursales}
          existencias={existencias} movimientos={movimientos} errorStock={errorStock}
          errorVentas={errorVentas}
          onCargarStock={cargarStockDemostracion} cargandoDemo={busy} />}
        {vista === 'Sistema distribuido' && <VistaSistema estado={estado} relojes={relojes}
          erroresRelojes={erroresRelojes} activos={activos} traidores={traidores} busy={busy}
          onDetener={detenerCoordinador} onReiniciar={reiniciarFallos} onTraidor={cambiarTraidor}
          onBerkeley={sincronizarBerkeley} resultadoBerkeley={resultadoBerkeley}
          onConsenso={proponerOM1} resultadoConsenso={resultadoConsenso}
          mensajes={mensajes} conectado={conectado} limpiarMensajes={limpiar} />}
      </main>
      <footer>NEXO · Prototipo académico · Universidad Nacional de Loja · Datos del clúster.</footer>
    </>
  )
}
