import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Provider } from 'react-redux'
import { beforeEach, expect, test, vi } from 'vitest'
import ProjectWorkspace from '../features/projects/ProjectWorkspace'
import { initializeSession, sessionCleared } from '../state/sessionSlice'
import { store } from '../state/store'

beforeEach(() => {
  store.dispatch(sessionCleared())
  store.dispatch(initializeSession.fulfilled({ token: 'token', projects: [] }, 'init', undefined))
})

test('creates an authoritative project, opens it, and confirms deletion', async () => {
  const project = { id: 4, name: 'Work', createdAt: '2026-11-07T00:00:00Z', updatedAt: '2026-11-07T00:00:00Z' }
  const fetch = vi.fn(async (url: string, options: RequestInit) => {
    if (url === '/api/projects' && options.method === 'POST') return Response.json(project, { status: 201 })
    if (url === '/api/projects/4' && options.method === 'DELETE') return new Response(null, { status: 204 })
    throw new Error('unexpected request')
  })
  vi.stubGlobal('fetch', fetch)
  const openBoard = vi.fn()
  const user = userEvent.setup()
  render(<Provider store={store}><ProjectWorkspace openBoard={openBoard} /></Provider>)
  expect(screen.getByText(/No projects yet/)).toBeInTheDocument()
  await user.type(screen.getByPlaceholderText('New project name'), 'Work')
  await user.click(screen.getByRole('button', { name: 'Create project' }))
  await screen.findByRole('button', { name: 'Work' })
  expect(openBoard).toHaveBeenCalledWith(4)
  const confirm = vi.spyOn(window, 'confirm').mockReturnValue(true)
  await user.click(screen.getByRole('button', { name: 'Delete' }))
  await screen.findByText(/No projects yet/)
  expect(confirm).toHaveBeenCalledOnce()
  confirm.mockRestore()
})
