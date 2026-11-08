import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render } from '@testing-library/react'
import type { ReactElement, ReactNode } from 'react'

function crearClientePruebas() {
  return new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  })
}

export function renderConQuery(ui: ReactElement) {
  const cliente = crearClientePruebas()
  return { cliente, ...render(<QueryClientProvider client={cliente}>{ui}</QueryClientProvider>) }
}

export function envolverQuery({ children }: { children: ReactNode }) {
  return <QueryClientProvider client={crearClientePruebas()}>{children}</QueryClientProvider>
}

/** Respuesta mínima para el cliente fetch: solo lee ok, status y json(). */
export function respuesta(status: number, cuerpo: unknown) {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: async () => cuerpo,
  } as unknown as Response
}
