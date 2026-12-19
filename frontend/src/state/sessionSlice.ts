import { createAction, createAsyncThunk, createSlice } from '@reduxjs/toolkit'
import { ApiFailure, apiRequest } from '../api/client'
import type { CredentialsRequest, Owner, Project, TokenResponse } from '../api/contracts'

const tokenKey = 'kanban.token'
type Status = 'uninitialized' | 'anonymous' | 'authenticated' | 'expired'
interface SessionState { status: Status; token: string | null; error: string | null }
const initialState: SessionState = { status: 'uninitialized', token: null, error: null }

export const sessionExpired = createAction('session/expired')
export const sessionCleared = createAction('session/cleared')

export const initializeSession = createAsyncThunk('session/initialize', async () => {
  const token = sessionStorage.getItem(tokenKey)
  if (!token) return { token: null, projects: [] as Project[] }
  const projects = await apiRequest<Project[]>('GET', '/projects', undefined, token)
  return { token, projects }
})

export const setupOwner = createAsyncThunk('session/setup',
  async (credentials: CredentialsRequest) => apiRequest<Owner>('POST', '/auth/setup', credentials))

export const loginOwner = createAsyncThunk('session/login', async (credentials: CredentialsRequest) => {
  const response = await apiRequest<TokenResponse>('POST', '/auth/login', credentials)
  sessionStorage.setItem(tokenKey, response.token)
  const projects = await apiRequest<Project[]>('GET', '/projects', undefined, response.token)
  return { token: response.token, projects }
})

export const logout = () => (dispatch: (action: ReturnType<typeof sessionCleared>) => void) => {
  sessionStorage.removeItem(tokenKey)
  dispatch(sessionCleared())
}

export const expireSession = () => (dispatch: (action: ReturnType<typeof sessionExpired> | ReturnType<typeof sessionCleared>) => void) => {
  sessionStorage.removeItem(tokenKey)
  dispatch(sessionExpired())
  dispatch(sessionCleared())
}

const sessionSlice = createSlice({
  name: 'session', initialState, reducers: {},
  extraReducers(builder) {
    builder.addCase(initializeSession.pending, state => { state.status = 'uninitialized'; state.error = null })
    builder.addCase(initializeSession.fulfilled, (state, action) => {
      state.token = action.payload.token
      state.status = action.payload.token ? 'authenticated' : 'anonymous'
      state.error = null
    })
    builder.addCase(initializeSession.rejected, (state, action) => {
      const reason = action.error
      if (state.status !== 'anonymous') {
        state.status = 'uninitialized'
        state.error = reason.message ?? 'Could not verify session'
      }
    })
    builder.addCase(loginOwner.fulfilled, (state, action) => {
      state.token = action.payload.token
      state.status = 'authenticated'
      state.error = null
    })
    builder.addCase(loginOwner.rejected, (state, action) => {
      state.status = sessionStorage.getItem(tokenKey) ? 'uninitialized' : 'anonymous'
      state.error = action.error.message ?? 'Login failed'
    })
    builder.addCase(sessionExpired, state => { state.status = 'expired'; state.token = null; state.error = null })
    builder.addCase(sessionCleared, state => { state.status = 'anonymous'; state.token = null; state.error = null })
  },
})

export function sessionError(error: unknown): string {
  return error instanceof ApiFailure ? error.message : 'Request failed'
}

export default sessionSlice.reducer
