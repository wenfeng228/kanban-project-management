import { createAsyncThunk, createSlice } from '@reduxjs/toolkit'
import { apiRequest, ApiFailure } from '../api/client'
import type { Board } from '../api/contracts'
import { sessionCleared, sessionExpired } from './sessionSlice'

interface BoardState {
  stale: 'saved' | 'unknown' | null
  board: Board | null
  loading: boolean
  pending: number
  writes: string[]
  error: string | null
  activeRead: string | null
  epoch: number
  writeVersion: number
}
const initialState: BoardState = {
  stale: null,
  board: null,
  loading: false,
  pending: 0,
  writes: [],
  error: null,
  activeRead: null,
  epoch: 0,
  writeVersion: 0,
}
type ContextState = {
  session: { token: string | null }
  board: Pick<BoardState, 'epoch' | 'writeVersion' | 'stale'>
}

export const fetchBoard = createAsyncThunk('board/fetch', async (projectId: number, { getState }) => {
  const state = getState() as ContextState
  const token = state.session.token!
  const epoch = state.board.epoch
  const writeVersion = state.board.writeVersion
  return {
    board: await apiRequest<Board>('GET', `/projects/${projectId}/board`, undefined, token),
    epoch,
    writeVersion,
  }
})

export interface BoardMutation {
  projectId: number
  boardId: number
  method: string
  path: string
  body?: unknown
}
// Redux may not have reduced the previous completion when the next promise resumes.
const queues = new Map<number, Promise<boolean>>()
export const mutateBoard = createAsyncThunk('board/mutate', async (input: BoardMutation, { getState }) => {
  const state = getState() as ContextState
  const token = state.session.token!
  const epoch = state.board.epoch
  const previous = queues.get(input.boardId) ?? Promise.resolve(true)
  const work = previous.then(async (ready) => {
    const current = getState() as ContextState
    if (current.session.token !== token || current.board.epoch !== epoch)
      throw new Error('Board context changed')
    if (!ready || current.board.stale) throw new Error('Previous change failed or needs review')
    try {
      await apiRequest<unknown>(input.method, input.path, input.body, token)
    } catch (error) {
      // A dropped response can follow a successful commit. Keep the draft until reconciliation.
      if (
        error instanceof ApiFailure &&
        (error.status === 0 ||
          error.status >= 500 ||
          error.status === 408 ||
          error.code === 'INVALID_RESPONSE')
      ) {
        throw new ApiFailure(error.status, 'WRITE_UNCONFIRMED', 'Could not confirm the change')
      }
      throw error
    }
    // The write is confirmed. A failed read must never invite a second POST.
    try {
      const board = await apiRequest<Board>('GET', `/projects/${input.projectId}/board`, undefined, token)
      return { board, epoch }
    } catch {
      return { board: null, epoch }
    }
  })
  const ready = work.then(
    (result) => result.board !== null,
    () => false,
  )
  queues.set(input.boardId, ready)
  try {
    return await work
  } finally {
    if (queues.get(input.boardId) === ready) queues.delete(input.boardId)
  }
})

function resetBoard(state: BoardState) {
  state.board = null
  state.stale = null
  state.loading = false
  state.pending = 0
  state.writes = []
  state.error = null
  state.activeRead = null
  state.epoch++
}

const slice = createSlice({
  name: 'board',
  initialState,
  reducers: { clearBoard: resetBoard },
  extraReducers(builder) {
    builder.addCase(sessionCleared, resetBoard)
    builder.addCase(sessionExpired, resetBoard)
    builder.addCase(fetchBoard.pending, (state, action) => {
      state.loading = true
      state.error = null
      state.activeRead = action.meta.requestId
    })
    builder.addCase(fetchBoard.fulfilled, (state, action) => {
      if (state.activeRead === action.meta.requestId) {
        if (state.epoch === action.payload.epoch && state.writeVersion === action.payload.writeVersion) {
          state.board = action.payload.board
          state.stale = null
          state.error = null
        }
        state.loading = false
      }
    })
    builder.addCase(fetchBoard.rejected, (state, action) => {
      if (state.activeRead === action.meta.requestId) {
        state.loading = false
        state.error = action.error.message ?? 'Could not load board'
      }
    })
    builder.addCase(mutateBoard.pending, (state, action) => {
      state.writes.push(action.meta.requestId)
      state.pending++
      state.error = null
      state.activeRead = null
      state.loading = false
    })
    builder.addCase(mutateBoard.fulfilled, (state, action) => {
      if (!state.writes.includes(action.meta.requestId)) return
      state.writes = state.writes.filter((id) => id !== action.meta.requestId)
      state.pending--
      if (state.epoch === action.payload.epoch) {
        state.stale = action.payload.board ? null : 'saved'
        if (action.payload.board) state.board = action.payload.board
        state.error = null
        state.writeVersion++
        state.activeRead = null
        state.loading = false
      }
    })
    builder.addCase(mutateBoard.rejected, (state, action) => {
      if (!state.writes.includes(action.meta.requestId)) return
      state.writes = state.writes.filter((id) => id !== action.meta.requestId)
      state.pending--
      if (action.error.code === 'WRITE_UNCONFIRMED') {
        state.stale = 'unknown'
        state.writeVersion++
        state.activeRead = null
        state.loading = false
      }
      state.error = action.error.message ?? 'Board request failed'
    })
  },
})
export const { clearBoard } = slice.actions
export default slice.reducer
