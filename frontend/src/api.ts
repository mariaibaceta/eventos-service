import { obtenerToken } from './sesion'
import type {
  CompraAceptada,
  CompraNueva,
  ErroresCola,
  Evento,
  EventoNuevo,
  Perfil,
  ResultadoProceso,
  Solicitud,
  Ticket,
} from './tipos'

/** El frontend y el BFF comparten origen: en AWS ambos salen por el API Gateway (/prod/app y /prod/bff). */
const BASE = import.meta.env.BASE_URL.replace(/app\/$/, '') + 'bff'

export class ErrorApi extends Error {
  constructor(
    readonly estado: number,
    mensaje: string,
    readonly detalles: string[] = [],
  ) {
    super(mensaje)
  }
}

async function llamar(ruta: string, opciones: RequestInit = {}): Promise<Response> {
  const token = await obtenerToken()
  let respuesta: Response
  try {
    respuesta = await fetch(BASE + ruta, {
      ...opciones,
      headers: {
        Authorization: `Bearer ${token}`,
        ...(opciones.body ? { 'Content-Type': 'application/json' } : {}),
      },
    })
  } catch {
    throw new ErrorApi(0, 'No hay conexión con el servicio. Revise su internet e intente de nuevo.')
  }
  if (!respuesta.ok) {
    const error = await respuesta.json().catch(() => null)
    throw new ErrorApi(respuesta.status, error?.mensaje ?? mensajePorEstado(respuesta.status), error?.detalles)
  }
  return respuesta
}

function mensajePorEstado(estado: number) {
  if (estado === 401) return 'Su sesión venció. Vuelva a iniciar sesión.'
  if (estado === 403) return 'Su rol no tiene permiso para esta operación.'
  return 'El servicio no está disponible. Intente de nuevo en unos minutos.'
}

const leer = async <T>(ruta: string): Promise<T> => (await llamar(ruta)).json()
const enviar = async <T>(ruta: string, cuerpo?: unknown): Promise<T> =>
  (await llamar(ruta, { method: 'POST', body: cuerpo === undefined ? undefined : JSON.stringify(cuerpo) })).json()

export const api = {
  perfil: () => leer<Perfil>('/perfil'),
  eventos: () => leer<Evento[]>('/eventos'),
  agregarEvento: (evento: EventoNuevo) => enviar<Evento>('/eventos', evento),
  comprar: (compra: CompraNueva) => enviar<CompraAceptada>('/compras', compra),
  solicitudes: () => leer<Solicitud[]>('/compras'),
  procesarCola: () => enviar<ResultadoProceso>('/compras/procesar'),
  erroresCola: () => leer<ErroresCola>('/compras/errores'),
  tickets: () => leer<Ticket[]>('/tickets'),
  ticketPdf: async (id: number) => (await llamar(`/tickets/${id}/descargar`)).blob(),
}
