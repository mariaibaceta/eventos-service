import { partesFecha } from '../formato'

/** Talón de la entrada con la fecha. El color depende del evento, como las tiras impresas de una boletería. */
export function Talon({ fecha, eventoId }: { fecha: string; eventoId: number }) {
  const { dia, mes, anio } = partesFecha(fecha)
  return (
    <div className={`talon tinta-${eventoId % 4}`}>
      <span className="talon-dia">{dia}</span>
      <span className="talon-mes">
        {mes} {anio}
      </span>
    </div>
  )
}
