import { configureStore } from '@reduxjs/toolkit'
import { setUnauthorizedHandler } from '../api/client'
import board from './boardSlice'
import projects from './projectsSlice'
import session, { expireSession } from './sessionSlice'

export const store = configureStore({ reducer: { session, projects, board } })
setUnauthorizedHandler(token => {
  const current = store.getState().session.token ?? sessionStorage.getItem('kanban.token')
  if (current === token) store.dispatch(expireSession())
})
export type RootState = ReturnType<typeof store.getState>
export type AppDispatch = typeof store.dispatch
