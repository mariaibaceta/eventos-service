import { useState, type FormEvent } from 'react'
import { api } from '../api'
import { AvisoError } from '../componentes/Aviso'
import { Dialogo } from '../componentes/Dialogo'
import { Talon } from '../componentes/Talon'
import { dinero, fechaLarga } from '../formato'
import type { CompraAceptada, Evento } from '../tipos'

const MAXIMO = 20

interface Props {
  evento: Evento
  cerrar: () => void
  verTickets: () => void
}

export function Comprar({ evento, cerrar, verTickets }: Props) {
  const tope = Math.min(MAXIMO, evento.entradasDisponibles)
  const [cantidad, setCantidad] = useState(1)
  const [nombre, setNombre] = useState('')
  const [correo, setCorreo] = useState('')
  const [error, setError] = useState<Error>()
  const [enviando, setEnviando] = useState(false)
  const [compra, setCompra] = useState<CompraAceptada>()

  const comprar = async (e: FormEvent) => {
    e.preventDefault()
    setEnviando(true)
    setError(undefined)
    try {
      setCompra(await api.comprar({ eventoId: evento.id, cantidad, nombreAsistente: nombre, correoAsistente: correo }))
    } catch (e) {
      setError(e as Error)
    } finally {
      setEnviando(false)
    }
  }

  if (compra) return <Resumen compra={compra} cerrar={cerrar} verTickets={verTickets} />

  return (
    <Dialogo titulo="Comprar entradas" cerrar={cerrar}>
      <form onSubmit={comprar}>
        <p className="dialogo-evento">
          <strong>{evento.nombre}</strong>
          <br />
          {fechaLarga(evento.fecha)}
        </p>

        <div className="cantidad" role="group" aria-label="Cantidad de entradas">
          <button type="button" onClick={() => setCantidad(cantidad - 1)} disabled={cantidad <= 1} aria-label="Quitar una">
            −
          </button>
          <output aria-live="polite">{cantidad}</output>
          <button type="button" onClick={() => setCantidad(cantidad + 1)} disabled={cantidad >= tope} aria-label="Agregar una">
            +
          </button>
          <span>
            × {dinero(evento.precio)} = <strong>{dinero(evento.precio * cantidad)}</strong>
          </span>
        </div>

        <label>
          Nombre del asistente
          <input value={nombre} onChange={(e) => setNombre(e.target.value)} required maxLength={80} autoComplete="name" />
        </label>
        <label>
          Correo del asistente
          <input type="email" value={correo} onChange={(e) => setCorreo(e.target.value)} required maxLength={120}
            autoComplete="email" />
        </label>

        <AvisoError error={error} />
        <button className="boton boton-ancho" disabled={enviando}>
          {enviando ? 'Enviando…' : 'Confirmar compra'}
        </button>
      </form>
    </Dialogo>
  )
}

function Resumen({ compra, cerrar, verTickets }: { compra: CompraAceptada; cerrar: () => void; verTickets: () => void }) {
  const r = compra.resumen
  return (
    <Dialogo titulo="Resumen de su compra" cerrar={cerrar}>
      <div className="entrada entrada-resumen">
        <Talon fecha={r.fecha} eventoId={r.eventoId} />
        <div className="entrada-cuerpo">
          <h3>{r.evento}</h3>
          <p>{fechaLarga(r.fecha)}</p>
          {r.lugar && <p>{r.lugar}</p>}
        </div>
      </div>
      <dl className="resumen">
        <div>
          <dt>Número de entradas</dt>
          <dd>{r.cantidad}</dd>
        </div>
        <div>
          <dt>Precio unitario</dt>
          <dd>{dinero(r.precioUnitario)}</dd>
        </div>
        <div className="resumen-total">
          <dt>Total</dt>
          <dd>{dinero(r.precioTotal)}</dd>
        </div>
      </dl>
      <p className="nota">
        Recibimos su solicitud <code>{compra.solicitudId.slice(0, 8)}</code>. Su ticket aparecerá en «Mis tickets» cuando
        la boletería la procese.
      </p>
      <button className="boton boton-ancho" onClick={verTickets}>
        Ver mis tickets
      </button>
    </Dialogo>
  )
}
