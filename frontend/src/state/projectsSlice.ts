import { createAsyncThunk, createSlice, isAnyOf } from '@reduxjs/toolkit'
import { apiRequest } from '../api/client'
import type { Project } from '../api/contracts'
import { initializeSession, loginOwner, sessionCleared, sessionExpired } from './sessionSlice'

interface ProjectsState { items: Project[]; loading: boolean; error: string | null; activeRead: string | null; writes: string[]; epoch: number }
const initialState: ProjectsState = { items: [], loading: false, error: null, activeRead: null, writes: [], epoch: 0 }
type ContextState = { session: { token: string | null }; projects: { epoch: number } }
const context = (state: ContextState) => ({ token: state.session.token!, epoch: state.projects.epoch })
let previousWrite: Promise<unknown> = Promise.resolve()
function serialize<T>(operation: () => Promise<T>): Promise<T> {
  const current = previousWrite.catch(() => undefined).then(operation)
  previousWrite = current
  return current
}

export const fetchProjects = createAsyncThunk('projects/fetch', async (_, { getState }) => {
  const { token, epoch } = context(getState() as ContextState)
  return { items: await apiRequest<Project[]>('GET', '/projects', undefined, token), epoch }
})
export const createProject = createAsyncThunk('projects/create', async (name: string, { getState }) => {
  const { token, epoch } = context(getState() as ContextState)
  return serialize(async () => {
    const current = context(getState() as ContextState)
    if (current.token !== token || current.epoch !== epoch) throw new Error('Session changed')
    return { item: await apiRequest<Project>('POST', '/projects', { name }, token), epoch }
  })
})
export const renameProject = createAsyncThunk('projects/rename', async (input: { id: number; name: string }, { getState }) => {
  const { token, epoch } = context(getState() as ContextState)
  return serialize(async () => {
    const current = context(getState() as ContextState)
    if (current.token !== token || current.epoch !== epoch) throw new Error('Session changed')
    return { item: await apiRequest<Project>('PATCH', `/projects/${input.id}`, { name: input.name }, token), epoch }
  })
})
export const deleteProject = createAsyncThunk('projects/delete', async (id: number, { getState }) => {
  const { token, epoch } = context(getState() as ContextState)
  return serialize(async () => {
    const current = context(getState() as ContextState)
    if (current.token !== token || current.epoch !== epoch) throw new Error('Session changed')
    await apiRequest<void>('DELETE', `/projects/${id}`, undefined, token)
    return { id, epoch }
  })
})

const slice = createSlice({ name: 'projects', initialState, reducers: {}, extraReducers(builder) {
  builder.addCase(sessionCleared, state => { state.items = []; state.loading = false; state.error = null; state.activeRead = null; state.writes = []; state.epoch++ })
  builder.addCase(sessionExpired, state => { state.items = []; state.loading = false; state.error = null; state.activeRead = null; state.writes = []; state.epoch++ })
  builder.addCase(initializeSession.fulfilled, (state, action) => { state.items = action.payload.projects; state.error = null })
  builder.addCase(loginOwner.fulfilled, (state, action) => { state.items = action.payload.projects; state.error = null })
  builder.addCase(fetchProjects.pending, (state, action) => { state.loading = true; state.error = null; state.activeRead = action.meta.requestId })
  builder.addCase(fetchProjects.fulfilled, (state, action) => {
    if (state.activeRead === action.meta.requestId && state.epoch === action.payload.epoch) state.items = action.payload.items
    if (state.activeRead === action.meta.requestId) state.loading = false
  })
  builder.addCase(fetchProjects.rejected, (state, action) => {
    if (state.activeRead === action.meta.requestId) {
      state.loading = false; state.error = action.error.message ?? 'Could not load projects'
    }
  })
  builder.addCase(createProject.fulfilled, (state, action) => {
    if (!state.writes.includes(action.meta.requestId)) return
    state.writes = state.writes.filter(id => id !== action.meta.requestId)
    if (state.epoch === action.payload.epoch) { state.items.push(action.payload.item); state.activeRead = null; state.loading = false }
  })
  builder.addCase(renameProject.fulfilled, (state, action) => {
    if (!state.writes.includes(action.meta.requestId)) return
    state.writes = state.writes.filter(id => id !== action.meta.requestId)
    if (state.epoch === action.payload.epoch) {
      state.items = state.items.map(item => item.id === action.payload.item.id ? action.payload.item : item)
      state.activeRead = null; state.loading = false
    }
  })
  builder.addCase(deleteProject.fulfilled, (state, action) => {
    if (!state.writes.includes(action.meta.requestId)) return
    state.writes = state.writes.filter(id => id !== action.meta.requestId)
    if (state.epoch === action.payload.epoch) {
      state.items = state.items.filter(item => item.id !== action.payload.id)
      state.activeRead = null; state.loading = false
    }
  })
  builder.addMatcher(isAnyOf(createProject.pending, renameProject.pending, deleteProject.pending), (state, action) => {
    state.writes.push(action.meta.requestId)
    state.activeRead = null; state.loading = false; state.error = null
  })
  builder.addMatcher(isAnyOf(createProject.rejected, renameProject.rejected, deleteProject.rejected), (state, action) => {
    if (!state.writes.includes(action.meta.requestId)) return
    state.writes = state.writes.filter(id => id !== action.meta.requestId)
    state.error = action.error.message ?? 'Project request failed'
  })
} })
export default slice.reducer
