import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from './App'
import * as sesion from './sesion'

vi.mock('./sesion', () => ({
  iniciar: vi.fn(),
  iniciarSesion: vi.fn(),
  cerrarSesion: vi.fn(),
  obtenerToken: vi.fn(async () => 'token-de-prueba'),
}))

const EVENTO = {
  id: 1, nombre: 'Festival', fecha: '2027-03-20T20:00:00', lugar: 'Viña del Mar', precio: 25000, capacidad: 100,
  entradasDisponibles: 40,
}

// jsdom no implementa los diálogos modales
HTMLDialogElement.prototype.showModal = function () {
  this.open = true
}
HTMLDialogElement.prototype.close = function () {
  this.open = false
}

/** Respuestas del BFF por método y ruta: [código, cuerpo]. */
let respuestas: Record<string, [number, unknown]>
const llamadas = vi.fn()

beforeEach(() => {
  vi.mocked(sesion.iniciar).mockResolvedValue({} as never)
  respuestas = {
    'GET /bff/perfil': [200, { usuario: 'ana', rol: 'cliente' }],
    'GET /bff/eventos': [200, [EVENTO]],
    'GET /bff/tickets': [200, []],
    'GET /bff/compras': [200, []],
  }
  vi.stubGlobal('fetch', async (ruta: string, opciones: RequestInit) => {
    const clave = `${opciones.method ?? 'GET'} ${ruta}`
    llamadas(clave, opciones)
    const [estado, cuerpo] = respuestas[clave]
    return new Response(JSON.stringify(cuerpo), { status: estado })
  })
})

afterEach(() => {
  cleanup()
  llamadas.mockClear()
})

test('sin sesión solo ofrece iniciar sesión con Microsoft', async () => {
  vi.mocked(sesion.iniciar).mockResolvedValue(null)
  render(<App />)
  await userEvent.click(await screen.findByRole('button', { name: 'Iniciar sesión con Microsoft' }))
  expect(sesion.iniciarSesion).toHaveBeenCalled()
  expect(llamadas).not.toHaveBeenCalled()
})

test('el cliente ve los eventos, pero no las opciones del administrador', async () => {
  render(<App />)
  expect(await screen.findByRole('heading', { name: 'Festival' })).toBeTruthy()
  expect(screen.getByText('$25.000')).toBeTruthy()
  expect(screen.getByText('Cliente')).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Agregar evento' })).toBeNull()
  expect(screen.queryByRole('button', { name: 'Cola de compras' })).toBeNull()
  expect(llamadas.mock.calls[0][1].headers.Authorization).toBe('Bearer token-de-prueba')
})

test('el administrador puede agregar eventos y abrir la cola', async () => {
  respuestas['GET /bff/perfil'] = [200, { usuario: 'organizador', rol: 'admin' }]
  render(<App />)
  expect(await screen.findByRole('button', { name: 'Agregar evento' })).toBeTruthy()
  expect(screen.getByRole('button', { name: 'Cola de compras' })).toBeTruthy()
})

test('comprar envía la cantidad elegida y muestra el resumen que responde el BFF', async () => {
  respuestas['POST /bff/compras'] = [202, {
    solicitudId: 'a1b2c3d4-0000', estado: 'PENDIENTE', cola: 'compras.solicitudes',
    resumen: { eventoId: 1, evento: 'Festival', fecha: EVENTO.fecha, lugar: EVENTO.lugar, cantidad: 3, precioUnitario: 25000, precioTotal: 75000 },
  }]
  render(<App />)
  await userEvent.click(await screen.findByRole('button', { name: 'Comprar entradas para Festival' }))
  const mas = screen.getByRole('button', { name: 'Agregar una' })
  await userEvent.click(mas)
  await userEvent.click(mas)
  await userEvent.type(screen.getByLabelText('Nombre del asistente'), 'Ana Pérez')
  await userEvent.type(screen.getByLabelText('Correo del asistente'), 'ana@correo.cl')
  await userEvent.click(screen.getByText('Confirmar compra'))

  const resumen = within(await screen.findByLabelText('Resumen de su compra'))
  expect(resumen.getByText('$75.000')).toBeTruthy()
  expect(resumen.getByText('$25.000')).toBeTruthy()
  const envio = llamadas.mock.calls.find(([clave]) => clave === 'POST /bff/compras')!
  expect(JSON.parse(envio[1].body)).toEqual({
    eventoId: 1, cantidad: 3, nombreAsistente: 'Ana Pérez', correoAsistente: 'ana@correo.cl',
  })
})

test('muestra el código y el mensaje cuando el BFF rechaza la llamada', async () => {
  respuestas['GET /bff/perfil'] = [403, { mensaje: 'Su rol no tiene permiso para esta operación' }]
  render(<App />)
  const aviso = await screen.findByRole('alert')
  expect(aviso.textContent).toContain('Error 403. Su rol no tiene permiso')
})
