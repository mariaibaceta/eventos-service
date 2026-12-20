import { useState } from 'react'
import { api } from '../api'
import { AvisoError } from '../componentes/Aviso'
import { dinero, entradas } from '../formato'
import type { EstadoSolicitud, Rol, Ticket } from '../tipos'
import { useDatos } from '../useDatos'

const ESTADOS: Record<EstadoSolicitud, string> = {
  PENDIENTE: 'En espera',
  PROCESANDO: 'En proceso',
  COMPRADA: 'Falta el ticket',
  COMPLETADA: 'Lista',
  RECHAZADA: 'Rechazada',
}

const cargar = () => Promise.all([api.tickets(), api.solicitudes()])

export function Tickets({ rol }: { rol: Rol }) {
  const { datos, error, recargar } = useDatos(cargar)
  const [errorDescarga, setErrorDescarga] = useState<Error>()
  const [descargando, setDescargando] = useState<number>()
  const tickets = datos?.[0].filter((t) => t.estado !== 'ELIMINADO')
  const abiertas = datos?.[1].filter((s) => s.estado !== 'COMPLETADA')
  const admin = rol === 'admin'

  const descargar = async (ticket: Ticket) => {
    setDescargando(ticket.id)
    setErrorDescarga(undefined)
    try {
      const url = URL.createObjectURL(await api.ticketPdf(ticket.id))
      const enlace = Object.assign(document.createElement('a'), { href: url, download: `${ticket.numero}.pdf` })
      enlace.click()
      setTimeout(() => URL.revokeObjectURL(url), 1000)
    } catch (e) {
      setErrorDescarga(e as Error)
    } finally {
      setDescargando(undefined)
    }
  }

  return (
    <>
      <header className="titulo">
        <h1>{admin ? 'Tickets' : 'Mis tickets'}</h1>
        <button className="boton boton-linea" onClick={recargar}>
          Actualizar
        </button>
      </header>
      <AvisoError error={error ?? errorDescarga} />
      {!datos && !error && <p className="cargando">Cargando tickets…</p>}

      {abiertas && abiertas.length > 0 && (
        <section>
          <h2>Solicitudes sin ticket</h2>
          <ul className="filas">
            {abiertas.map((s) => (
              <li key={s.id}>
                <div>
                  <strong>{s.evento}</strong>
                  <p>
                    {entradas(s.cantidad)} · {dinero(s.precioTotal)}
                    {admin && ` · ${s.usuario}`}
                  </p>
                  {s.motivo && <p className="motivo">{s.motivo}</p>}
                </div>
                <span className={`estado estado-${s.estado.toLowerCase()}`}>{ESTADOS[s.estado]}</span>
              </li>
            ))}
          </ul>
        </section>
      )}

      {tickets && (
        <section>
          {abiertas && abiertas.length > 0 && <h2>Tickets emitidos</h2>}
          {tickets.length === 0 ? (
            <p className="vacio">
              {admin ? 'Todavía no se emiten tickets.' : 'Todavía no tiene tickets. Compre entradas en «Eventos».'}
            </p>
          ) : (
            <ul className="filas">
              {tickets.map((t) => (
                <li key={t.id}>
                  <div>
                    <strong>{t.evento}</strong>
                    <p>
                      {t.numero} · {entradas(t.cantidad)} · {dinero(t.precioTotal)} · {t.nombreAsistente}
                      {admin && ` (${t.usuario})`}
                    </p>
                  </div>
                  <button className="boton boton-linea" onClick={() => descargar(t)}
                    disabled={t.estado !== 'SUBIDO' || descargando === t.id} aria-label={`Descargar ${t.numero}`}>
                    {descargando === t.id ? 'Descargando…' : 'Descargar PDF'}
                  </button>
                </li>
              ))}
            </ul>
          )}
        </section>
      )}
    </>
  )
}
