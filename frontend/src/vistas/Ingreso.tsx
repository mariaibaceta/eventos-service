import { useState } from 'react'
import { AvisoError } from '../componentes/Aviso'
import { iniciarSesion } from '../sesion'

export function Ingreso({ error: inicial }: { error?: Error }) {
  const [error, setError] = useState(inicial)
  const [abriendo, setAbriendo] = useState(false)

  const ingresar = async () => {
    setAbriendo(true)
    try {
      await iniciarSesion()
    } catch (e) {
      setError(e as Error)
      setAbriendo(false)
    }
  }

  return (
    <main className="ingreso">
      <div className="entrada entrada-ingreso">
        <div className="ingreso-cuerpo">
          <h1>Su entrada parte aquí</h1>
          <p>Elija un evento, indique cuántas entradas quiere y descargue su ticket.</p>
          <AvisoError error={error} />
          <button className="boton" onClick={ingresar} disabled={abriendo}>
            {abriendo ? 'Abriendo Microsoft…' : 'Iniciar sesión con Microsoft'}
          </button>
        </div>
        <div className="talon ingreso-talon" aria-hidden="true">
          <span>Boletería</span>
        </div>
      </div>
    </main>
  )
}
