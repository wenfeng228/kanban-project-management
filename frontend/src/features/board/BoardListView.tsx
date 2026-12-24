import { useState } from 'react'
import type { Board, BoardList, Card } from '../../api/contracts'
import CardEditor from './CardEditor'
import CardTile from './CardTile'
import { ListSettings } from './ListSettings'
import { full } from './capacity'

interface Props {
  list: BoardList
  now: number
  query: string
  board: Board
  disabled: boolean
  change: (method: string, path: string, body?: unknown) => Promise<boolean>
  moveCard: (card: Card, targetListId: number, targetPosition: number) => void
  dropCard: (cardId: number, targetList: BoardList, targetPosition?: number) => void
  moveListUp: () => void
  moveListDown: () => void
  canMoveUp: boolean
  canMoveDown: boolean
}

export default function BoardListView({
  list,
  now,
  query,
  board,
  disabled,
  change,
  moveCard,
  dropCard,
  moveListUp,
  moveListDown,
  canMoveUp,
  canMoveDown,
}: Props) {
  const matches = list.cards.filter(
    (card) =>
      !query ||
      [card.title, card.description, '#' + card.id].some((value) => value?.toLowerCase().includes(query)),
  )
  const [settings, setSettings] = useState(false)
  const [editing, setEditing] = useState(false)
  const [name, setName] = useState(list.name)
  async function rename(event: React.FormEvent) {
    event.preventDefault()
    if (!name.trim() || name.trim().length > 120) return
    if (await change('PATCH', `/lists/${list.id}`, { name: name.trim() })) setEditing(false)
  }
  function remove() {
    if (window.confirm(`Delete list “${list.name}” and all its cards?`))
      void change('DELETE', `/lists/${list.id}`)
  }
  return (
    <section
      className="board-list"
      data-full={full(list)}
      aria-label={`${list.name} list`}
      onDragOver={(event) => event.preventDefault()}
      onDrop={(event) => {
        event.preventDefault()
        const id = Number(event.dataTransfer.getData('text/plain'))
        if (Number.isSafeInteger(id) && id > 0) dropCard(id, list)
      }}
    >
      <div className="lane-title">
        <h3>{list.name}</h3>
        <span className="count">
          {list.cards.length}
          {list.wipLimit != null && ' / ' + list.wipLimit}
        </span>
        <button
          aria-label={`Settings for ${list.name}`}
          className="text-action"
          aria-expanded={settings}
          onClick={() => setSettings(!settings)}
        >
          {settings ? 'Close' : '•••'}
        </button>
      </div>
      {list.wipLimit != null && (
        <progress aria-label={`Capacity of ${list.name}`} max={list.wipLimit} value={list.cards.length} />
      )}
      {settings && (
        <div className="lane-settings">
          <ListSettings list={list} change={change} disabled={disabled} />
          <div className="d-flex gap-1">
            <button
              className="btn btn-outline-dark btn-sm"
              aria-label={`Move ${list.name} list left`}
              onClick={moveListUp}
              disabled={disabled || !canMoveUp}
            >
              ←
            </button>
            <button
              className="btn btn-outline-dark btn-sm"
              aria-label={`Move ${list.name} list right`}
              onClick={moveListDown}
              disabled={disabled || !canMoveDown}
            >
              →
            </button>
          </div>
          <div className="d-flex gap-2">
            <button
              disabled={disabled}
              className="btn btn-link btn-sm p-0 text-dark"
              onClick={() => {
                setName(list.name)
                setEditing(true)
              }}
            >
              Rename
            </button>
            <button className="btn btn-link btn-sm p-0 text-danger" onClick={remove} disabled={disabled}>
              Delete list
            </button>
          </div>
          {editing && (
            <form className="d-flex gap-2 mb-3" onSubmit={(event) => void rename(event)}>
              <label className="visually-hidden" htmlFor={`list-name-${list.id}`}>
                List name
              </label>
              <input
                disabled={disabled}
                id={`list-name-${list.id}`}
                className="form-control form-control-sm"
                value={name}
                maxLength={120}
                onChange={(event) => setName(event.target.value)}
                required
              />
              <button className="btn btn-dark btn-sm" disabled={disabled}>
                Save
              </button>
              <button type="button" className="btn btn-light btn-sm" onClick={() => setEditing(false)}>
                Cancel
              </button>
            </form>
          )}
        </div>
      )}
      <div className="d-grid gap-2">
        {matches.length === 0 && <p className="empty">{query ? 'No matches' : 'No cards'}</p>}
        {matches.map((card) => (
          <CardTile key={card.id} {...{ card, list, board, now, disabled, change, moveCard, dropCard }} />
        ))}
      </div>
      {full(list) ? (
        <p className="capacity-notice">At capacity · Move a card out to make room.</p>
      ) : (
        <CardEditor listId={list.id} disabled={disabled} change={change} />
      )}
    </section>
  )
}
