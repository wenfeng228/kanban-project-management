import { useState } from 'react'
import { useDispatch, useSelector } from 'react-redux'
import { createProject, deleteProject, fetchProjects, renameProject } from '../../state/projectsSlice'
import type { AppDispatch, RootState } from '../../state/store'

export default function ProjectWorkspace({ openBoard }: { openBoard: (id: number) => void }) {
  const dispatch = useDispatch<AppDispatch>()
  const { items, loading, error } = useSelector((state: RootState) => state.projects)
  const [name, setName] = useState('')
  const [editId, setEditId] = useState<number | null>(null)
  const [editName, setEditName] = useState('')
  const [busy, setBusy] = useState(false)
  async function create(event: React.FormEvent) {
    event.preventDefault()
    if (!name.trim() || name.trim().length > 120) return
    setBusy(true)
    try {
      const result = await dispatch(createProject(name.trim())).unwrap()
      setName(''); openBoard(result.item.id)
    } catch { /* Redux displays the API error. */ } finally { setBusy(false) }
  }
  async function rename(event: React.FormEvent) {
    event.preventDefault()
    if (editId === null || !editName.trim() || editName.trim().length > 120) return
    setBusy(true)
    try { await dispatch(renameProject({ id: editId, name: editName.trim() })).unwrap(); setEditId(null) }
    catch { /* Redux displays the API error. */ } finally { setBusy(false) }
  }
  async function remove(id: number, projectName: string) {
    if (!window.confirm(`Delete project “${projectName}” and all its lists and cards?`)) return
    setBusy(true)
    try { await dispatch(deleteProject(id)).unwrap() }
    catch { /* Redux displays the API error. */ } finally { setBusy(false) }
  }
  return <main>
    <div className="d-flex justify-content-between align-items-center mb-3">
      <h2 className="h4 m-0">Projects</h2>
      <button className="btn btn-outline-dark btn-sm" onClick={() => void dispatch(fetchProjects())} disabled={loading}>Refresh</button>
    </div>
    {error && <p role="alert" className="text-danger">{error}</p>}
    <form onSubmit={event => void create(event)} className="d-flex gap-2 mb-4">
      <label className="visually-hidden" htmlFor="new-project">Project name</label>
      <input id="new-project" className="form-control" placeholder="New project name" value={name} maxLength={120} onChange={event => setName(event.target.value)} required />
      <button className="btn btn-dark text-nowrap" disabled={busy}>Create project</button>
    </form>
    {loading && <p>Loading projects…</p>}
    {!loading && items.length === 0 && <p className="text-secondary">No projects yet. Create one to start a board.</p>}
    <div className="list-group">
      {items.map(project => <div className="list-group-item" key={project.id}>
        <div className="d-flex justify-content-between align-items-center gap-3">
          <div><button className="btn btn-link p-0 text-dark fw-semibold" onClick={() => openBoard(project.id)}>{project.name}</button>
            <div className="small text-secondary">Created {new Date(project.createdAt).toLocaleString()}</div></div>
          <div className="d-flex gap-2">
            <button className="btn btn-outline-dark btn-sm" onClick={() => { setEditId(project.id); setEditName(project.name) }}>Rename</button>
            <button className="btn btn-outline-danger btn-sm" onClick={() => void remove(project.id, project.name)} disabled={busy}>Delete</button>
          </div>
        </div>
        {editId === project.id && <form onSubmit={event => void rename(event)} className="d-flex gap-2 mt-3">
          <label className="visually-hidden" htmlFor={`rename-project-${project.id}`}>New project name</label>
          <input id={`rename-project-${project.id}`} className="form-control" value={editName} maxLength={120} onChange={event => setEditName(event.target.value)} required />
          <button className="btn btn-dark btn-sm" disabled={busy}>Save</button>
          <button type="button" className="btn btn-light btn-sm" onClick={() => setEditId(null)}>Cancel</button>
        </form>}
      </div>)}
    </div>
  </main>
}
