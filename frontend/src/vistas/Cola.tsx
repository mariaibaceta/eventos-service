import { useState } from 'react'
import { api } from '../api'
import { AvisoError } from '../componentes/Aviso'
import { dinero, entradas } from '../formato'
import type { ResultadoProceso } from '../tipos'
import { useDatos } from '../useDatos'

const RESULTADOS = {
  COMPLETADA: 'Ticket emitido',
  REPETIDA: 'Ya procesada',
  ENVIADA_A_ERRORES: 'Enviada a errores',
}

const cargar = () => Promise.all([api.solicitudes(), api.erroresCola()])

/** Solo para el admin: consume la cola de solicitudes y muestra la de errores. */
export function Cola() {
  const { datos, error, recargar } = useDatos(cargar)
  const [resultado, setResultado] = useState<ResultadoProceso>()
  const [errorProceso, setErrorProceso] = useState<Error>()
  const [procesando, setProcesando] = useState(false)
  const pendientes = datos?.[0].filter((s) => s.estado === 'PENDIENTE').reverse()
  const errores = datos?.[1]

  const procesar = async () => {
    setProcesando(true)
    setErrorProceso(undefined)
    try {
      setResultado(await api.procesarCola())
    } catch (e) {
      setErrorProceso(e as Error)
    } finally {
      setProcesando(false)
      void recargar()
    }
  }

  return (
    <>
      <header className="titulo">
        <h1>Cola de compras</h1>
        <button className="boton" onClick={procesar} disabled={procesando || !pendientes?.length}>
          {procesando ? 'Procesando…' : 'Procesar solicitudes'}
        </button>
      </header>
      <AvisoError error={error ?? errorProceso} />

      {resultado && (
        <section className="proceso" role="status">
          <h2>
            {resultado.leidas === 1 ? 'Se leyó 1 solicitud' : `Se leyeron ${resultado.leidas} solicitudes`}
            {': '}
            {resultado.completadas} con ticket, {resultado.enviadasAErrores} con error
          </h2>
          {resultado.aviso && <p className="motivo">{resultado.aviso}</p>}
          <ul className="filas">
            {resultado.solicitudes.map((s) => (
              <li key={s.solicitudId}>
                <div>
                  <strong>{s.usuario ?? 'Mensaje sin usuario'}</strong>
                  <p>
                    Solicitud {s.solicitudId?.slice(0, 8)}
                    {s.compraId && ` · compra ${s.compraId} · ticket ${s.ticketId}`}
                  </p>
                  {s.motivo && <p className="motivo">{s.motivo}</p>}
                </div>
                <span className={`estado estado-${s.resultado === 'ENVIADA_A_ERRORES' ? 'rechazada' : 'completada'}`}>
                  {RESULTADOS[s.resultado]}
                </span>
              </li>
            ))}
          </ul>
        </section>
      )}

      <section>
        <h2>Pendientes{pendientes && ` (${pendientes.length})`}</h2>
        {pendientes?.length === 0 && <p className="vacio">No hay solicitudes por procesar.</p>}
        <ul className="filas">
          {pendientes?.map((s) => (
            <li key={s.id}>
              <div>
                <strong>{s.evento}</strong>
                <p>
                  {s.usuario} · {entradas(s.cantidad)} · {dinero(s.precioTotal)}
                </p>
              </div>
              <span className="estado estado-pendiente">En espera</span>
            </li>
          ))}
        </ul>
      </section>

      <section>
        <h2>Cola de errores{errores && ` (${errores.total})`}</h2>
        {errores?.total === 0 && <p className="vacio">Ninguna solicitud ha fallado.</p>}
        <ul className="filas">
          {errores?.mensajes.map((m, i) => (
            <li key={`${m.mensajeId}-${i}`}>
              <div>
                <strong>{typeof m.contenido === 'string' ? 'Mensaje ilegible' : (m.contenido.evento ?? 'Solicitud')}</strong>
                {typeof m.contenido !== 'string' && m.contenido.cantidad && (
                  <p>
                    {m.contenido.usuario} · {entradas(m.contenido.cantidad)}
                  </p>
                )}
                <p className="motivo">{m.motivo}</p>
              </div>
            </li>
          ))}
        </ul>
      </section>
    </>
  )
}
