export type Rol = 'admin' | 'cliente'

export interface Perfil {
  usuario: string
  rol: Rol
}

export interface Evento {
  id: number
  nombre: string
  fecha: string
  lugar: string | null
  precio: number
  capacidad: number
  entradasDisponibles: number
}

export interface EventoNuevo {
  nombre: string
  fecha: string
  lugar: string
  precio: number
  capacidad: number
}

export interface CompraNueva {
  eventoId: number
  cantidad: number
  nombreAsistente: string
  correoAsistente: string
}

export interface CompraAceptada {
  solicitudId: string
  estado: EstadoSolicitud
  cola: string
  resumen: {
    eventoId: number
    evento: string
    fecha: string
    lugar: string | null
    cantidad: number
    precioUnitario: number
    precioTotal: number
  }
}

export type EstadoSolicitud = 'PENDIENTE' | 'PROCESANDO' | 'COMPRADA' | 'COMPLETADA' | 'RECHAZADA'

export interface Solicitud {
  id: string
  usuario: string
  eventoId: number
  evento: string
  cantidad: number
  precioTotal: number
  estado: EstadoSolicitud
  compraId?: number
  ticketId?: number
  motivo?: string
  fechaSolicitud: string
}

export interface Ticket {
  id: number
  numero: string
  eventoId: number
  evento: string
  usuario: string
  nombreAsistente: string
  cantidad: number
  precioTotal: number
  estado: 'GENERADO' | 'SUBIDO' | 'ELIMINADO'
  fechaCreacion: string
}

export interface ResultadoProceso {
  leidas: number
  completadas: number
  repetidas: number
  enviadasAErrores: number
  pendientes: number
  aviso?: string
  solicitudes: {
    solicitudId: string
    usuario?: string
    resultado: 'COMPLETADA' | 'REPETIDA' | 'ENVIADA_A_ERRORES'
    compraId?: number
    ticketId?: number
    motivo?: string
  }[]
}

export interface ErroresCola {
  cola: string
  total: number
  mensajes: {
    mensajeId: string
    motivo: string
    contenido: { usuario?: string; evento?: string; cantidad?: number } | string
  }[]
}
