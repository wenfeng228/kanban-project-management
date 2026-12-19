import { useEffect, useRef } from 'react'
import { useDispatch, useSelector } from 'react-redux'
import type { AppDispatch, RootState } from '../../state/store'
import { initializeSession } from '../../state/sessionSlice'
import AuthForms from './AuthForms'

export default function SessionGate({ children }: { children: React.ReactNode }) {
  const dispatch = useDispatch<AppDispatch>()
  const { status, error } = useSelector((state: RootState) => state.session)
  const started = useRef(false)
  useEffect(() => {
    if (!started.current) { started.current = true; void dispatch(initializeSession()) }
  }, [dispatch])
  if (status === 'uninitialized') return <main className="container py-5" aria-busy="true">
    <h1>Kanban</h1><p>Checking your session…</p>
    {error && <div role="alert"><p>{error}</p><button className="btn btn-outline-dark" onClick={() => void dispatch(initializeSession())}>Retry</button></div>}
  </main>
  if (status === 'anonymous' || status === 'expired') return <AuthForms />
  return <>{children}</>
}
