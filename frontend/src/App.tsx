import { useEffect, useState } from 'react'
import { api } from './api'
import { AvisoError } from './componentes/Aviso'
import { cerrarSesion, iniciar } from './sesion'
import type { Perfil } from './tipos'
import { Cola } from './vistas/Cola'
import { Eventos } from './vistas/Eventos'
import { Ingreso } from './vistas/Ingreso'
import { Tickets } from './vistas/Tickets'

type Vista = 'eventos' | 'tickets' | 'cola'
type Sesion =
  | { estado: 'cargando' }
  | { estado: 'fuera'; error?: Error }
  | { estado: 'error'; error: Error }
  | { estado: 'dentro'; perfil: Perfil }

export function App() {
  const [sesion, setSesion] = useState<Sesion>({ estado: 'cargando' })
  const [vista, setVista] = useState<Vista>('eventos')

  useEffect(() => {
    let vigente = true
    const cargar = async (): Promise<Sesion> => {
      try {
        if (!(await iniciar())) return { estado: 'fuera' }
      } catch (e) {
        return { estado: 'fuera', error: e as Error }
      }
      try {
        return { estado: 'dentro', perfil: await api.perfil() }
      } catch (e) {
        return { estado: 'error', error: e as Error }
      }
    }
    void cargar().then((s) => vigente && setSesion(s))
    return () => {
      vigente = false
    }
  }, [])

  if (sesion.estado === 'cargando') return <p className="cargando cargando-pagina">Cargando…</p>
  if (sesion.estado === 'fuera') return <Ingreso error={sesion.error} />
  if (sesion.estado === 'error') {
    return (
      <main className="pagina">
        <h1>No pudimos abrir su cuenta</h1>
        <AvisoError error={sesion.error} />
        <button className="boton" onClick={cerrarSesion}>
          Cerrar sesión
        </button>
      </main>
    )
  }

  const { usuario, rol } = sesion.perfil
  const opciones: [Vista, string][] = [
    ['eventos', 'Eventos'],
    ['tickets', rol === 'admin' ? 'Tickets' : 'Mis tickets'],
    ...(rol === 'admin' ? ([['cola', 'Cola de compras']] as [Vista, string][]) : []),
  ]

  return (
    <>
      <div className="barra">
        <span className="marca">Boletería</span>
        <nav aria-label="Secciones">
          {opciones.map(([id, texto]) => (
            <button key={id} onClick={() => setVista(id)} aria-current={vista === id ? 'page' : undefined}>
              {texto}
            </button>
          ))}
        </nav>
        <div className="cuenta">
          <span>
            {usuario} <span className={`rol rol-${rol}`}>{rol === 'admin' ? 'Administrador' : 'Cliente'}</span>
          </span>
          <button onClick={cerrarSesion}>Cerrar sesión</button>
        </div>
      </div>
      <main className="pagina">
        {vista === 'eventos' && <Eventos rol={rol} verTickets={() => setVista('tickets')} />}
        {vista === 'tickets' && <Tickets rol={rol} />}
        {vista === 'cola' && <Cola />}
      </main>
    </>
  )
}
