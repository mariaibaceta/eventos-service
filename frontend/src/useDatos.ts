import { useCallback, useEffect, useState } from 'react'

/** Carga datos al mostrar la vista y permite volver a pedirlos. */
export function useDatos<T>(cargar: () => Promise<T>) {
  const [datos, setDatos] = useState<T>()
  const [error, setError] = useState<Error>()

  const recargar = useCallback(async () => {
    try {
      setDatos(await cargar())
      setError(undefined)
    } catch (e) {
      setError(e as Error)
    }
  }, [cargar])

  useEffect(() => {
    void recargar()
  }, [recargar])

  return { datos, error, recargar }
}
