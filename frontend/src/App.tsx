import { useEffect, useState } from 'react'
import { useDispatch, useSelector } from 'react-redux'
import SessionGate from './features/auth/SessionGate'
import ProjectWorkspace from './features/projects/ProjectWorkspace'
import BoardWorkspace from './features/board/BoardWorkspace'
import { logout } from './state/sessionSlice'
import { clearBoard } from './state/boardSlice'
import type { AppDispatch, RootState } from './state/store'

export default function App() {
  const dispatch = useDispatch<AppDispatch>()
  const status = useSelector((state: RootState) => state.session.status)
  const [projectId, setProjectId] = useState<number | null>(null)
  useEffect(() => { if (status !== 'authenticated') setProjectId(null) }, [status])
  function back() { setProjectId(null); dispatch(clearBoard()) }
  return <SessionGate>
    <div className="container-fluid app-shell py-4">
      <header className="d-flex justify-content-between align-items-center gap-3 mb-4">
        <button className="btn btn-link p-0 text-dark text-decoration-none" onClick={back} aria-label="Go to projects"><h1 className="h3 m-0">Kanban</h1></button>
        <button className="btn btn-outline-dark btn-sm" onClick={() => { setProjectId(null); dispatch(logout()) }}>Log out</button>
      </header>
      {projectId === null ? <ProjectWorkspace openBoard={setProjectId} />
        : <BoardWorkspace projectId={projectId} back={back} />}
    </div>
  </SessionGate>
}
