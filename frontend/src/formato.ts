const pesos = new Intl.NumberFormat('es-CL', { style: 'currency', currency: 'CLP', maximumFractionDigits: 2, minimumFractionDigits: 0 })
const dia = new Intl.DateTimeFormat('es-CL', { day: '2-digit' })
const mes = new Intl.DateTimeFormat('es-CL', { month: 'short' })
const larga = new Intl.DateTimeFormat('es-CL', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' })
const hora = new Intl.DateTimeFormat('es-CL', { hour: '2-digit', minute: '2-digit', hourCycle: 'h23' })

export const dinero = (monto: number) => pesos.format(monto)

/** Partes de la fecha para el talón: día, mes y año por separado. */
export function partesFecha(iso: string) {
  const fecha = new Date(iso)
  return { dia: dia.format(fecha), mes: mes.format(fecha).replace('.', ''), anio: fecha.getFullYear() }
}

export function fechaLarga(iso: string) {
  const fecha = new Date(iso)
  return `${larga.format(fecha)}, ${hora.format(fecha)}\u00a0h`
}

export const entradas = (n: number) => (n === 1 ? '1 entrada' : `${n} entradas`)
