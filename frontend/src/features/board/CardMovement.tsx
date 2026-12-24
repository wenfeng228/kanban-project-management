import { full } from './capacity'
import { useState } from 'react'
import type { Board, BoardList, Card } from '../../api/contracts'

interface Props {
  card: Card
  list: BoardList
  board: Board
  disabled: boolean
  moveCard: (card: Card, targetListId: number, targetPosition: number) => void
}

export default function CardMovement({ card, list, board, disabled, moveCard }: Props) {
  const [target, setTarget] = useState(list.id)
  const destination = board.lists.find((item) => item.id === target) ?? list
  const finalIndex =
    destination.id === list.id ? Math.max(0, list.cards.length - 1) : destination.cards.length
  return (
    <div className="card-movement mt-2" aria-label={`Move ${card.title}`}>
      <div className="d-flex gap-1 align-items-center flex-wrap">
        <button
          className="btn btn-outline-dark btn-sm"
          aria-label={`Move ${card.title} up`}
          disabled={disabled || card.position === 0}
          onClick={() => moveCard(card, list.id, card.position - 1)}
        >
          ↑
        </button>
        <button
          className="btn btn-outline-dark btn-sm"
          aria-label={`Move ${card.title} down`}
          disabled={disabled || card.position >= list.cards.length - 1}
          onClick={() => moveCard(card, list.id, card.position + 1)}
        >
          ↓
        </button>
        <label className="visually-hidden" htmlFor={`target-list-${card.id}`}>
          Destination for {card.title}
        </label>
        <select
          id={`target-list-${card.id}`}
          className="form-select form-select-sm destination-select"
          value={destination.id}
          onChange={(event) => setTarget(Number(event.target.value))}
          disabled={disabled}
        >
          {board.lists.map((item) => (
            <option disabled={item.id !== list.id && full(item)} key={item.id} value={item.id}>
              {item.name}
            </option>
          ))}
        </select>
        <button
          className="btn btn-outline-dark btn-sm"
          aria-label={`Move ${card.title} to selected list`}
          disabled={disabled || (destination.id !== list.id && full(destination))}
          onClick={() => moveCard(card, destination.id, finalIndex)}
        >
          Move
        </button>
      </div>
    </div>
  )
}
