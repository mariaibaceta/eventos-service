import { useState, type FormEvent } from 'react'
import { api } from '../api'
import { AvisoError } from '../componentes/Aviso'
import { Dialogo } from '../componentes/Dialogo'
import type { Evento } from '../tipos'

export function AgregarEvento({ cerrar, alAgregar }: { cerrar: () => void; alAgregar: (evento: Evento) => void }) {
  const [error, setError] = useState<Error>()
  const [enviando, setEnviando] = useState(false)

  const agregar = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault()
    const datos = new FormData(e.currentTarget)
    setEnviando(true)
    setError(undefined)
    try {
      alAgregar(
        await api.agregarEvento({
          nombre: String(datos.get('nombre')),
          fecha: String(datos.get('fecha')),
          lugar: String(datos.get('lugar')),
          precio: Number(datos.get('precio')),
          capacidad: Number(datos.get('capacidad')),
        }),
      )
    } catch (e) {
      setError(e as Error)
      setEnviando(false)
    }
  }

  return (
    <Dialogo titulo="Agregar evento" cerrar={cerrar}>
      <form onSubmit={agregar}>
        <label>
          Nombre
          <input name="nombre" required maxLength={120} />
        </label>
        <label>
          Fecha y hora
          <input name="fecha" type="datetime-local" required />
        </label>
        <label>
          Lugar
          <input name="lugar" maxLength={120} />
        </label>
        <div className="par">
          <label>
            Precio por entrada ($)
            <input name="precio" type="number" min={1} required />
          </label>
          <label>
            Capacidad
            <input name="capacidad" type="number" min={1} max={100000} required />
          </label>
        </div>
        <AvisoError error={error} />
        <button className="boton boton-ancho" disabled={enviando}>
          {enviando ? 'Agregando…' : 'Agregar evento'}
        </button>
      </form>
    </Dialogo>
  )
}
