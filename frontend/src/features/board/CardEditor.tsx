import { useState } from 'react'
import type { Card } from '../../api/contracts'

interface Props {
  card?: Card
  expanded?: boolean
  listId: number
  disabled: boolean
  change: (method: string, path: string, body?: unknown) => Promise<boolean>
}

export default function CardEditor({ card, listId, disabled, change, expanded }: Props) {
  const [editing, setEditing] = useState(false)
  const [title, setTitle] = useState(card?.title ?? '')
  const [description, setDescription] = useState(card?.description ?? '')
  async function save(event: React.FormEvent) {
    event.preventDefault()
    if (!title.trim() || title.trim().length > 200 || description.length > 5000) return
    const success = card
      ? await change('PATCH', `/cards/${card.id}`, {
          title: title.trim(),
          description: description || null,
        })
      : await change('POST', `/lists/${listId}/cards`, {
          title: title.trim(),
          description: description || null,
        })
    if (success) {
      setEditing(false)
      if (!card) {
        setTitle('')
        setDescription('')
      }
    }
  }
  if (!card && !editing)
    return (
      <button disabled={disabled} className="add-card" onClick={() => setEditing(true)}>
        + New card
      </button>
    )
  if (card && (!editing || !expanded))
    return (
      <div>
        <div className="fw-semibold">{card.title}</div>
        {card.description && <p className="small text-secondary mb-1">{card.description}</p>}
        {expanded && (
          <div className="d-flex gap-2 mt-2">
            <button
              disabled={disabled}
              className="btn btn-link btn-sm p-0 text-dark"
              onClick={() => {
                setTitle(card.title)
                setDescription(card.description ?? '')
                setEditing(true)
              }}
            >
              Edit
            </button>
            <button
              className="btn btn-link btn-sm p-0 text-danger"
              disabled={disabled}
              onClick={() => {
                if (window.confirm('Delete this card?')) void change('DELETE', `/cards/${card.id}`)
              }}
            >
              Delete card
            </button>
          </div>
        )}
      </div>
    )
  return (
    <form onSubmit={(event) => void save(event)} className="d-grid gap-2">
      <label className="visually-hidden" htmlFor={`card-title-${card?.id ?? `new-${listId}`}`}>
        Card title
      </label>
      <input
        autoFocus
        disabled={disabled}
        id={`card-title-${card?.id ?? `new-${listId}`}`}
        className="form-control form-control-sm"
        placeholder="Card title"
        value={title}
        maxLength={200}
        onChange={(event) => setTitle(event.target.value)}
        required
      />
      <label className="visually-hidden" htmlFor={`card-description-${card?.id ?? `new-${listId}`}`}>
        Card description
      </label>
      <textarea
        disabled={disabled}
        id={`card-description-${card?.id ?? `new-${listId}`}`}
        className="form-control form-control-sm"
        placeholder="Description (optional)"
        value={description}
        maxLength={5000}
        onChange={(event) => setDescription(event.target.value)}
        rows={2}
      />
      <div className="d-flex gap-2">
        <button className="btn btn-dark btn-sm" disabled={disabled}>
          {card ? 'Save card' : 'Add card'}
        </button>
        <button type="button" className="btn btn-light btn-sm" onClick={() => setEditing(false)}>
          Cancel
        </button>
      </div>
    </form>
  )
}
