import { useState } from 'react'
import { api } from '../api'
import { AvisoError } from '../componentes/Aviso'
import { Talon } from '../componentes/Talon'
import { dinero, entradas, fechaLarga } from '../formato'
import type { Evento, Rol } from '../tipos'
import { useDatos } from '../useDatos'
import { AgregarEvento } from './AgregarEvento'
import { Comprar } from './Comprar'

export function Eventos({ rol, verTickets }: { rol: Rol; verTickets: () => void }) {
  const { datos, error, recargar } = useDatos(api.eventos)
  const [elegido, setElegido] = useState<Evento>()
  const [agregando, setAgregando] = useState(false)
  const [agregado, setAgregado] = useState<string>()

  return (
    <>
      <header className="titulo">
        <h1>Eventos</h1>
        {rol === 'admin' && (
          <button className="boton" onClick={() => setAgregando(true)}>
            Agregar evento
          </button>
        )}
      </header>

      {agregado && (
        <p className="aviso aviso-ok" role="status">
          Evento agregado: {agregado}
        </p>
      )}
      <AvisoError error={error} />
      {!datos && !error && <p className="cargando">Cargando eventos…</p>}
      {datos?.length === 0 && (
        <p className="vacio">
          {rol === 'admin' ? 'Todavía no hay eventos. Agregue el primero.' : 'Todavía no hay eventos a la venta.'}
        </p>
      )}

      <ul className="lista">
        {datos?.map((e) => {
          const agotado = e.entradasDisponibles === 0
          return (
            <li key={e.id} className="entrada">
              <Talon fecha={e.fecha} eventoId={e.id} />
              <div className="entrada-cuerpo">
                <h2>{e.nombre}</h2>
                <p>{fechaLarga(e.fecha)}</p>
                {e.lugar && <p>{e.lugar}</p>}
              </div>
              <div className="entrada-precio">
                <span className="precio">{dinero(e.precio)}</span>
                <span className="cupo">{agotado ? 'Agotado' : `Quedan ${entradas(e.entradasDisponibles)}`}</span>
                <button className="boton boton-linea" onClick={() => setElegido(e)} disabled={agotado}
                  aria-label={`Comprar entradas para ${e.nombre}`}>
                  Comprar
                </button>
              </div>
            </li>
          )
        })}
      </ul>

      {elegido && <Comprar evento={elegido} cerrar={() => setElegido(undefined)} verTickets={verTickets} />}
      {agregando && (
        <AgregarEvento
          cerrar={() => setAgregando(false)}
          alAgregar={(evento) => {
            setAgregando(false)
            setAgregado(evento.nombre)
            void recargar()
          }}
        />
      )}
    </>
  )
}
