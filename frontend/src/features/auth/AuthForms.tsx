import { useState } from 'react'
import { useDispatch } from 'react-redux'
import type { AppDispatch } from '../../state/store'
import { loginOwner, setupOwner } from '../../state/sessionSlice'

export default function AuthForms() {
  const dispatch = useDispatch<AppDispatch>()
  const [mode, setMode] = useState<'login' | 'setup'>('login')
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  async function submit(event: React.FormEvent) {
    event.preventDefault()
    setError(''); setNotice('')
    const trimmed = username.trim()
    if (trimmed.length < 3 || trimmed.length > 64 || password.length < 8 || new TextEncoder().encode(password).length > 72) {
      setError('Username must be 3–64 characters and password at least 8 characters (maximum 72 UTF-8 bytes).')
      return
    }
    setBusy(true)
    try {
      const action = mode === 'setup'
        ? await dispatch(setupOwner({ username: trimmed, password }))
        : await dispatch(loginOwner({ username: trimmed, password }))
      if (mode === 'setup' && setupOwner.fulfilled.match(action)) {
        setMode('login'); setPassword(''); setNotice('Owner created. Log in to continue.')
      } else if (mode === 'setup' && setupOwner.rejected.match(action)) {
        if (action.error.message === 'Owner setup is complete') {
          setMode('login'); setNotice('Owner setup is complete. Log in to continue.')
        } else setError(action.error.message ?? 'Setup failed')
      } else if (mode === 'login' && loginOwner.rejected.match(action)) {
        setError(action.error.message ?? 'Login failed')
      }
    } finally { setBusy(false) }
  }
  return <main className="container auth-shell py-5">
    <h1 className="mb-4">Kanban</h1>
    <div className="border rounded p-4">
      <div className="d-flex gap-2 mb-4" role="group" aria-label="Account action">
        <button type="button" className={`btn ${mode === 'login' ? 'btn-dark' : 'btn-outline-dark'}`} onClick={() => { setMode('login'); setError('') }}>Log in</button>
        <button type="button" className={`btn ${mode === 'setup' ? 'btn-dark' : 'btn-outline-dark'}`} onClick={() => { setMode('setup'); setError('') }}>First-time setup</button>
      </div>
      <h2 className="h4">{mode === 'setup' ? 'Create owner' : 'Log in'}</h2>
      {notice && <p role="status">{notice}</p>}
      {error && <p role="alert" className="text-danger">{error}</p>}
      <form onSubmit={event => void submit(event)}>
        <label className="form-label w-100">Username<input className="form-control" autoComplete="username" value={username} onChange={event => setUsername(event.target.value)} required minLength={3} maxLength={64} /></label>
        <label className="form-label w-100">Password<input className="form-control" type="password" autoComplete={mode === 'setup' ? 'new-password' : 'current-password'} value={password} onChange={event => setPassword(event.target.value)} required minLength={8} maxLength={72} /></label>
        <button className="btn btn-dark mt-2" disabled={busy}>{busy ? 'Please wait…' : mode === 'setup' ? 'Create owner' : 'Log in'}</button>
      </form>
    </div>
  </main>
}
