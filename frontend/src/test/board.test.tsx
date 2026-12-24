import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Provider } from 'react-redux'
import { beforeEach, expect, test, vi } from 'vitest'
import BoardWorkspace from '../features/board/BoardWorkspace'
import { initializeSession, sessionCleared } from '../state/sessionSlice'
import { store } from '../state/store'
import type { Board } from '../api/contracts'

const board: Board = {
  id: 2,
  projectId: 1,
  lists: [
    {
      id: 3,
      boardId: 2,
      name: 'To Do',
      position: 0,
      cards: [
        { id: 7, listId: 3, title: 'First', description: null, position: 0, createdAt: '', updatedAt: '' },
        { id: 8, listId: 3, title: 'Second', description: null, position: 1, createdAt: '', updatedAt: '' },
      ],
    },
    { id: 4, boardId: 2, name: 'Done', position: 1, cards: [] },
  ],
}

beforeEach(() => {
  store.dispatch(sessionCleared())
  store.dispatch(
    initializeSession.fulfilled(
      { token: 'token', projects: [{ id: 1, name: 'Work', createdAt: '', updatedAt: '' }] },
      'init',
      undefined,
    ),
  )
})

test('loads persisted board and submits keyboard and drag moves with final indexes', async () => {
  const fetch = vi.fn(async (url: string, options: RequestInit) => {
    if (url === '/api/projects/1/board') return Response.json(board)
    if (url === '/api/cards/7/move' && options.method === 'PUT')
      return Response.json({ sourceList: board.lists[0], destinationList: board.lists[1] })
    throw new Error('unexpected request')
  })
  vi.stubGlobal('fetch', fetch)
  const user = userEvent.setup()
  render(
    <Provider store={store}>
      <BoardWorkspace projectId={1} back={() => undefined} />
    </Provider>,
  )
  await screen.findByText('First')
  await user.click(screen.getByRole('button', { name: 'Actions for First' }))
  const moveDown = screen.getByRole('button', { name: 'Move First down' })
  moveDown.focus()
  expect(moveDown).toHaveFocus()
  await user.keyboard('{Enter}')
  await waitFor(() =>
    expect(fetch).toHaveBeenCalledWith(
      '/api/cards/7/move',
      expect.objectContaining({
        body: JSON.stringify({ targetListId: 3, targetPosition: 1 }),
      }),
    ),
  )
  const first = screen.getByText('First').closest('article')!
  const destination = screen.getByRole('region', { name: 'Done list' })
  const transfer = { getData: () => '7', setData: vi.fn() }
  fireEvent.dragStart(first, { dataTransfer: transfer })
  fireEvent.dragOver(destination, { dataTransfer: transfer })
  fireEvent.drop(destination, { dataTransfer: transfer })
  await waitFor(() =>
    expect(fetch).toHaveBeenCalledWith(
      '/api/cards/7/move',
      expect.objectContaining({
        body: JSON.stringify({ targetListId: 4, targetPosition: 0 }),
      }),
    ),
  )
})

test('a committed add survives a failed refresh without repeating the POST', async () => {
  const requests: string[] = []
  const added = { ...board.lists[1], id: 5, name: 'Release', position: 2 }
  vi.stubGlobal(
    'fetch',
    vi.fn(async (_url: string, options: RequestInit) => {
      requests.push(options.method!)
      if (requests.length === 1) return Response.json(board)
      if (options.method === 'POST') return Response.json(added, { status: 201 })
      if (requests.length === 3) return new Response(null, { status: 503 })
      return Response.json({ ...board, lists: [...board.lists, added] })
    }),
  )
  const user = userEvent.setup()
  render(
    <Provider store={store}>
      <BoardWorkspace projectId={1} back={() => undefined} />
    </Provider>,
  )
  const name = await screen.findByLabelText('List name')
  await user.type(name, 'Release')
  const add = screen.getByRole('button', { name: 'Add list' })
  await user.click(add)
  expect(await screen.findByRole('alert')).toHaveTextContent(/saved/i)
  expect(name).toHaveValue('')
  expect(add).toBeDisabled()
  await user.click(screen.getByRole('button', { name: 'Refresh' }))
  expect(await screen.findByRole('region', { name: 'Release list' })).toBeVisible()
  expect(add).toBeEnabled()
  expect(screen.queryByRole('alert')).toBeNull()
  expect(requests).toEqual(['GET', 'POST', 'GET', 'GET'])
})

test('a lost write response keeps the draft and requires a fresh read', async () => {
  const requests: string[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn(async (_url: string, options: RequestInit) => {
      requests.push(options.method!)
      if (options.method === 'POST') return new Response(null, { status: 502 })
      if (requests.length === 3) throw new Error('offline')
      return Response.json(board)
    }),
  )
  const user = userEvent.setup()
  render(
    <Provider store={store}>
      <BoardWorkspace projectId={1} back={() => undefined} />
    </Provider>,
  )
  const name = await screen.findByLabelText('List name')
  await user.type(name, 'Review')
  const add = screen.getByRole('button', { name: 'Add list' })
  await user.click(add)
  expect(await screen.findByRole('alert')).toHaveTextContent(/could not confirm/i)
  const refresh = screen.getByRole('button', { name: 'Refresh' })
  await user.click(refresh)
  expect(add).toBeDisabled()
  await user.click(refresh)
  await waitFor(() => expect(add).toBeEnabled())
  expect(name).toHaveValue('Review')
  expect(requests).toEqual(['GET', 'POST', 'GET', 'GET'])
})
