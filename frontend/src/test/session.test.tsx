import { render, screen, waitFor } from '@testing-library/react'
import { Provider } from 'react-redux'
import { beforeEach, expect, test, vi } from 'vitest'
import SessionGate from '../features/auth/SessionGate'
import { sessionCleared } from '../state/sessionSlice'
import { store } from '../state/store'

beforeEach(() => { store.dispatch(sessionCleared()) })

test('starts anonymous with no token', async () => {
  render(<Provider store={store}><SessionGate><p>Protected board</p></SessionGate></Provider>)
  await screen.findByRole('button', { name: 'First-time setup' })
  expect(screen.queryByText('Protected board')).not.toBeInTheDocument()
})

test('holds restored data until protected verification succeeds', async () => {
  sessionStorage.setItem('kanban.token', 'saved-token')
  let complete!: (value: Response) => void
  const pending = new Promise<Response>(resolve => { complete = resolve })
  vi.stubGlobal('fetch', vi.fn(() => pending))
  render(<Provider store={store}><SessionGate><p>Protected board</p></SessionGate></Provider>)
  expect(screen.queryByText('Protected board')).not.toBeInTheDocument()
  complete(Response.json([]))
  await screen.findByText('Protected board')
  expect(store.getState().session.status).toBe('authenticated')
})

test('a protected 401 clears the restored token and stays anonymous', async () => {
  sessionStorage.setItem('kanban.token', 'expired-token')
  vi.stubGlobal('fetch', vi.fn(async () => Response.json({ error: { code: 'UNAUTHENTICATED', message: 'Authentication required', details: {} } }, { status: 401 })))
  render(<Provider store={store}><SessionGate><p>Protected board</p></SessionGate></Provider>)
  await screen.findByRole('button', { name: 'First-time setup' })
  expect(sessionStorage.getItem('kanban.token')).toBeNull()
  expect(screen.queryByText('Protected board')).not.toBeInTheDocument()
})

test('a recoverable verification failure remains gated and can retry', async () => {
  sessionStorage.setItem('kanban.token', 'saved-token')
  const fetch = vi.fn()
    .mockResolvedValueOnce(Response.json({ error: { code: 'SERVICE_UNAVAILABLE', message: 'Retry later', details: {} } }, { status: 503 }))
    .mockResolvedValueOnce(Response.json([]))
  vi.stubGlobal('fetch', fetch)
  render(<Provider store={store}><SessionGate><p>Protected board</p></SessionGate></Provider>)
  await screen.findByRole('button', { name: 'Retry' })
  expect(screen.queryByText('Protected board')).not.toBeInTheDocument()
  screen.getByRole('button', { name: 'Retry' }).click()
  await waitFor(() => expect(screen.getByText('Protected board')).toBeInTheDocument())
  expect(fetch).toHaveBeenCalledTimes(2)
})
