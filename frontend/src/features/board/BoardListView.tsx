import { useState } from 'react'
import type { Board, BoardList, Card } from '../../api/contracts'
import CardEditor from './CardEditor'
import CardMovement from './CardMovement'

interface Props {
  list: BoardList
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
      className="board-list border rounded p-3"
      aria-label={`${list.name} list`}
      onDragOver={(event) => event.preventDefault()}
      onDrop={(event) => {
        event.preventDefault()
        const id = Number(event.dataTransfer.getData('text/plain'))
        if (Number.isSafeInteger(id) && id > 0) dropCard(id, list)
      }}
    >
      <div className="d-flex justify-content-between align-items-start gap-2 mb-2">
        <h3 className="h5 m-0">
          {list.name} <span className="small text-secondary">({list.cards.length})</span>
        </h3>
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
      </div>
      <div className="d-flex gap-2 mb-3">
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
      <div className="d-grid gap-2 mb-3">
        {list.cards.length === 0 && <p className="small text-secondary m-0">No cards</p>}
        {list.cards.map((card) => (
          <article
            key={card.id}
            className="card-tile border rounded p-2"
            draggable={!disabled}
            onDragStart={(event) => event.dataTransfer.setData('text/plain', String(card.id))}
            onDragOver={(event) => event.preventDefault()}
            onDrop={(event) => {
              event.preventDefault()
              event.stopPropagation()
              const id = Number(event.dataTransfer.getData('text/plain'))
              if (Number.isSafeInteger(id) && id > 0) dropCard(id, list, card.position)
            }}
          >
            <CardEditor card={card} listId={list.id} disabled={disabled} change={change} />
            <CardMovement card={card} list={list} board={board} disabled={disabled} moveCard={moveCard} />
          </article>
        ))}
      </div>
      <CardEditor listId={list.id} disabled={disabled} change={change} />
    </section>
  )
}
