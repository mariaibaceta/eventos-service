import { ErrorApi } from '../api'

export function AvisoError({ error }: { error?: Error }) {
  if (!error) return null
  const estado = error instanceof ErrorApi && error.estado > 0 ? error.estado : null
  const detalles = error instanceof ErrorApi ? error.detalles : []
  return (
    <div className="aviso aviso-error" role="alert">
      <p>
        {estado && <strong>Error {estado}. </strong>}
        {error.message}
      </p>
      {detalles.length > 0 && (
        <ul>
          {detalles.map((d) => (
            <li key={d}>{d}</li>
          ))}
        </ul>
      )}
    </div>
  )
}
