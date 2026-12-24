import { beforeEach, expect, test, vi } from 'vitest'
import { ApiFailure, apiRequest } from '../api/client'
import { initializeSession, sessionCleared } from '../state/sessionSlice'
import { store } from '../state/store'
import { fetchBoard, mutateBoard } from '../state/boardSlice'
import { createProject, fetchProjects } from '../state/projectsSlice'
import type { Board } from '../api/contracts'

beforeEach(() => { store.dispatch(sessionCleared()) })

test('client uses relative API and Bearer and handles empty 204', async () => {
  const fetch = vi.fn(async () => new Response(null, { status: 204 }))
  vi.stubGlobal('fetch', fetch)
  expect(await apiRequest<void>('DELETE', '/projects/1', undefined, 'token')).toBeUndefined()
  expect(fetch).toHaveBeenCalledWith('/api/projects/1', expect.objectContaining({
    method: 'DELETE', headers: expect.objectContaining({ Authorization: 'Bearer token' }),
  }))
})

test('protected 401 clears session and protected snapshots even with a non-JSON gateway response', async () => {
  store.dispatch(initializeSession.fulfilled({ token: 'token', projects: [{ id: 1, name: 'Private', createdAt: '', updatedAt: '' }] }, 'init', undefined))
  sessionStorage.setItem('kanban.token', 'token')
  vi.stubGlobal('fetch', vi.fn(async () => new Response('not JSON', { status: 401 })))
  await expect(apiRequest('GET', '/projects', undefined, 'token')).rejects.toMatchObject({ status: 401 })
  expect(store.getState().session.status).toBe('anonymous')
  expect(store.getState().projects.items).toEqual([])
  expect(sessionStorage.getItem('kanban.token')).toBeNull()
})

test('structured failures preserve status and code; network failure is explicit', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => Response.json({ error: { code: 'CONFLICT', message: 'Retry', details: {} } }, { status: 409 })))
  await expect(apiRequest('PUT', '/boards/1/lists/order', { listIds: [] }, 'token'))
    .rejects.toMatchObject({ status: 409, code: 'CONFLICT', message: 'Retry' })
  vi.stubGlobal('fetch', vi.fn(async () => { throw new Error('offline') }))
  await expect(apiRequest('GET', '/projects')).rejects.toMatchObject({ status: 0, code: 'NETWORK_ERROR' } satisfies Partial<ApiFailure>)
})

test('board writes serialize and an older read cannot overwrite the confirmed mutation', async () => {
  store.dispatch(initializeSession.fulfilled({ token: 'token', projects: [] }, 'init', undefined))
  const oldBoard: Board = { id: 2, projectId: 1, lists: [] }
  const newBoard: Board = { id: 2, projectId: 1, lists: [{ id: 3, boardId: 2, name: 'New', position: 0, cards: [] }] }
  let finishOld!: (response: Response) => void
  const oldRead = new Promise<Response>(resolve => { finishOld = resolve })
  const calls: string[] = []
  let reads = 0
  vi.stubGlobal('fetch', vi.fn(async (url: string, options: RequestInit) => {
    calls.push(`${options.method} ${url}`)
    if (options.method === 'GET') return ++reads === 1 ? oldRead : Response.json(newBoard)
    return Response.json(newBoard)
  }))
  const stale = store.dispatch(fetchBoard(1))
  const first = store.dispatch(mutateBoard({ projectId: 1, boardId: 2, method: 'POST', path: '/boards/2/lists', body: { name: 'New' } }))
  const second = store.dispatch(mutateBoard({ projectId: 1, boardId: 2, method: 'PATCH', path: '/lists/3', body: { name: 'New' } }))
  await Promise.all([first, second])
  finishOld(Response.json(oldBoard))
  await stale
  expect(calls).toEqual([
    'GET /api/projects/1/board', 'POST /api/boards/2/lists', 'GET /api/projects/1/board',
    'PATCH /api/lists/3', 'GET /api/projects/1/board',
  ])
  expect(store.getState().board.board).toEqual(newBoard)
})

test('a read started during a board mutation cannot overwrite its confirmed save', async () => {
  store.dispatch(initializeSession.fulfilled({ token: 'token', projects: [] }, 'init', undefined))
  const oldBoard: Board = { id: 2, projectId: 1, lists: [] }
  const savedBoard: Board = { id: 2, projectId: 1, lists: [{ id: 3, boardId: 2, name: 'Saved', position: 0, cards: [] }] }
  let finishStale!: (response: Response) => void
  const staleResponse = new Promise<Response>(resolve => { finishStale = resolve })
  let reads = 0
  vi.stubGlobal('fetch', vi.fn(async (_url: string, options: RequestInit) => {
    if (options.method === 'GET') return ++reads === 1 ? staleResponse : Response.json(savedBoard)
    return Response.json({ id: 3 })
  }))

  const save = store.dispatch(mutateBoard({ projectId: 1, boardId: 2, method: 'POST', path: '/boards/2/lists', body: { name: 'Saved' } }))
  const stale = store.dispatch(fetchBoard(1))
  await save
  expect(store.getState().board.board).toEqual(savedBoard)
  finishStale(Response.json(oldBoard))
  await stale
  expect(store.getState().board.board).toEqual(savedBoard)
})

test('an older project read cannot replace a confirmed project creation', async () => {
  store.dispatch(initializeSession.fulfilled({ token: 'token', projects: [] }, 'init', undefined))
  const created = { id: 9, name: 'Confirmed', createdAt: '', updatedAt: '' }
  let finishOld!: (response: Response) => void
  const oldRead = new Promise<Response>(resolve => { finishOld = resolve })
  vi.stubGlobal('fetch', vi.fn(async (_url: string, options: RequestInit) =>
    options.method === 'GET' ? oldRead : Response.json(created, { status: 201 })))
  const stale = store.dispatch(fetchProjects())
  await store.dispatch(createProject('Confirmed'))
  finishOld(Response.json([]))
  await stale
  expect(store.getState().projects.items).toEqual([created])
})

test('an old authentication failure cannot expire a newer session', async () => {
  store.dispatch(initializeSession.fulfilled({ token: 'new-token', projects: [] }, 'init', undefined))
  sessionStorage.setItem('kanban.token', 'new-token')
  vi.stubGlobal('fetch', vi.fn(async () => new Response('expired', { status: 401 })))
  await expect(apiRequest('GET', '/projects', undefined, 'old-token')).rejects.toMatchObject({ status: 401 })
  expect(store.getState().session.token).toBe('new-token')
  expect(sessionStorage.getItem('kanban.token')).toBe('new-token')
})

test('a previous board mutation failure does not pollute the next board', async () => {
  store.dispatch(initializeSession.fulfilled({ token: 'token', projects: [] }, 'init', undefined))
  let fail!: (response: Response) => void
  const old = new Promise<Response>(resolve => { fail = resolve })
  vi.stubGlobal('fetch', vi.fn((_url: string, options: RequestInit) =>
    options.method === 'POST' ? old : Promise.resolve(Response.json({ id: 5, projectId: 2, lists: [] }))))
  const save = store.dispatch(mutateBoard({ projectId: 1, boardId: 2, method: 'POST', path: '/boards/2/lists', body: { name: 'Old' } }))
  await Promise.resolve()
  await Promise.resolve()
  const { clearBoard } = await import('../state/boardSlice')
  store.dispatch(clearBoard())
  await store.dispatch(fetchBoard(2))
  fail(new Response('error', { status: 503 }))
  await save
  expect(store.getState().board.board?.projectId).toBe(2)
  expect(store.getState().board.pending).toBe(0)
  expect(store.getState().board.error).toBeNull()
})

test.each(['write', 'refresh'])('queued changes stop after an uncertain %s', async (failure) => {
  store.dispatch(initializeSession.fulfilled({ token: 'token', projects: [] }, 'init', undefined))
  const calls: string[] = []
  vi.stubGlobal('fetch', vi.fn(async (_url: string, options: RequestInit) => {
    calls.push(options.method!)
    if (failure === 'refresh' && options.method === 'POST') return Response.json({}, {status:201})
    throw new Error('connection closed')
  }))
  const save = (name: string) => store.dispatch(mutateBoard({
    projectId: 1, boardId: 2, method: 'POST', path: '/boards/2/lists', body: { name },
  }))
  await Promise.all([save('One'), save('Two')])
  expect(calls).toEqual(failure === 'write' ? ['POST'] : ['POST', 'GET'])
  expect(store.getState().board.stale).toBe(failure === 'write' ? 'unknown' : 'saved')
})
