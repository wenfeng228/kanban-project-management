import { useEffect, useState } from 'react'
import { useDispatch, useSelector } from 'react-redux'
import type { BoardList, Card } from '../../api/contracts'
import { fetchBoard, mutateBoard } from '../../state/boardSlice'
import type { AppDispatch, RootState } from '../../state/store'
import { full } from './capacity'
import BoardListView from './BoardListView'

export default function BoardWorkspace({ projectId, back }: { projectId: number; back: () => void }) {
  const dispatch = useDispatch<AppDispatch>()
  const state = useSelector((root: RootState) => root.board)
  const board = state.board?.projectId === projectId ? state.board : null
  const project = useSelector((root: RootState) =>
    root.projects.items.find((item) => item.id === projectId),
  )
  const readOnly = state.stale !== null || state.pending > 0
  const [query, setQuery] = useState('')
  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 60000)
    return () => clearInterval(timer)
  }, [])
  const [name, setName] = useState('')
  const [notice, setNotice] = useState('')
  useEffect(() => {
    void dispatch(fetchBoard(projectId))
  }, [dispatch, projectId])
  async function change(method: string, path: string, body?: unknown) {
    if (!board || readOnly) return false
    setNotice('')
    try {
      const saved = await dispatch(
        mutateBoard({ projectId, boardId: board.id, method, path, body }),
      ).unwrap()
      setNotice(saved.board ? 'Saved' : '')
      return true
    } catch {
      return false
    }
  }
  async function createList(event: React.FormEvent) {
    event.preventDefault()
    if (!board || !name.trim() || name.trim().length > 120) return
    if (await change('POST', `/boards/${board.id}/lists`, { name: name.trim() })) setName('')
  }
  function reorder(index: number, offset: number) {
    if (!board || index + offset < 0 || index + offset >= board.lists.length) return
    const listIds = board.lists.map((list) => list.id)
    ;[listIds[index], listIds[index + offset]] = [listIds[index + offset], listIds[index]]
    void change('PUT', `/boards/${board.id}/lists/order`, { listIds })
  }
  function dropCard(cardId: number, targetList: BoardList, targetPosition?: number) {
    if (!board) return
    const source = board.lists.find((list) => list.cards.some((card) => card.id === cardId))
    if (!source) return
    if (source.id !== targetList.id && full(targetList)) {
      setNotice(targetList.name + ' is at capacity.')
      return
    }
    const position =
      targetPosition ??
      (source.id === targetList.id ? Math.max(0, targetList.cards.length - 1) : targetList.cards.length)
    void change('PUT', `/cards/${cardId}/move`, { targetListId: targetList.id, targetPosition: position })
  }
  function moveCard(card: Card, targetListId: number, targetPosition: number) {
    void change('PUT', `/cards/${card.id}/move`, { targetListId, targetPosition })
  }
  const count = board?.lists.reduce((sum, list) => sum + list.cards.length, 0) ?? 0
  const atLimit = board?.lists.filter(full).length ?? 0
  return (
    <main>
      <button className="btn btn-link p-0 text-dark mb-3" onClick={back}>
        ← Projects
      </button>
      <div className="d-flex justify-content-between align-items-center gap-3 mb-3">
        <h2 className="h4 m-0">{project?.name ?? 'Board'}</h2>
        <button
          className="btn btn-outline-dark btn-sm"
          onClick={() => void dispatch(fetchBoard(projectId))}
          disabled={state.loading || state.pending > 0}
        >
          Refresh
        </button>
      </div>
      {board && (
        <div className="board-tools">
          <input
            type="search"
            className="form-control form-control-sm"
            aria-label="Filter cards"
            placeholder="Filter by title, notes or #ID"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
          />
          <span role="status" className="ms-auto">
            {!state.error && (state.pending > 0 ? 'Saving…' : notice)}
          </span>
          <span>
            {count} {count === 1 ? 'card' : 'cards'} · {atLimit} {atLimit === 1 ? 'list' : 'lists'} at
            capacity
          </span>
        </div>
      )}
      {state.stale && (
        <p role="alert" className="text-danger">
          {state.stale === 'saved'
            ? 'Saved, but this board is out of date. Refresh to continue editing.'
            : 'Could not confirm the change. Refresh and check the board before submitting again.'}
        </p>
      )}
      {!state.stale && state.error && (
        <p role="alert" className="text-danger">
          {state.error}
        </p>
      )}
      {state.loading && !board && <p>Loading board…</p>}
      {board && (
        <>
          <div className="board-grid mb-4">
            {board.lists.map((list, index) => (
              <BoardListView
                key={list.id}
                list={list}
                now={now}
                query={query.trim().toLowerCase()}
                board={board}
                disabled={readOnly}
                change={change}
                moveCard={moveCard}
                dropCard={dropCard}
                moveListUp={() => reorder(index, -1)}
                moveListDown={() => reorder(index, 1)}
                canMoveUp={index > 0}
                canMoveDown={index < board.lists.length - 1}
              />
            ))}
          </div>
          <form onSubmit={(event) => void createList(event)} className="d-flex gap-2 add-list-form">
            <label className="visually-hidden" htmlFor="new-list">
              List name
            </label>
            <input
              disabled={readOnly}
              id="new-list"
              className="form-control"
              placeholder="New list name"
              maxLength={120}
              value={name}
              onChange={(event) => setName(event.target.value)}
              required
            />
            <button className="btn btn-dark text-nowrap" disabled={readOnly}>
              Add list
            </button>
          </form>
        </>
      )}
    </main>
  )
}
