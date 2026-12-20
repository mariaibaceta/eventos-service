import { useEffect, useRef, type ReactNode } from 'react'

export function Dialogo({ titulo, cerrar, children }: { titulo: string; cerrar: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null)

  useEffect(() => {
    const dialogo = ref.current
    dialogo?.showModal?.()
    return () => dialogo?.close?.()
  }, [])

  return (
    <dialog ref={ref} aria-label={titulo} onCancel={(e) => { e.preventDefault(); cerrar() }}>
      <header className="dialogo-titulo">
        <h2>{titulo}</h2>
        <button className="cerrar" onClick={cerrar} aria-label="Cerrar">
          ×
        </button>
      </header>
      {children}
    </dialog>
  )
}
