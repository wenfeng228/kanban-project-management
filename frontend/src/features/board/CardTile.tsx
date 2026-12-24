import { useState } from 'react'
import type { Board, BoardList, Card } from '../../api/contracts'
import CardEditor from './CardEditor'
import CardMovement from './CardMovement'
import { timeInList } from './capacity'

interface Props {
  card: Card
  list: BoardList
  board: Board
  disabled: boolean
  now: number
  change: (method: string, path: string, body?: unknown) => Promise<boolean>
  moveCard: (card: Card, targetListId: number, targetPosition: number) => void
  dropCard: (cardId: number, list: BoardList, position: number) => void
}

export default function CardTile({ card, list, board, now, disabled, change, moveCard, dropCard }: Props) {
  const [open, setOpen] = useState(false)
  return (
    <article
      className="card-tile"
      draggable={!disabled && !open}
      onDragStart={(event) => event.dataTransfer.setData('text/plain', String(card.id))}
      onDragOver={(event) => event.preventDefault()}
      onDrop={(event) => {
        event.preventDefault()
        event.stopPropagation()
        const id = Number(event.dataTransfer.getData('text/plain'))
        if (Number.isSafeInteger(id) && id > 0 && id !== card.id) dropCard(id, list, card.position)
      }}
    >
      <div className="card-meta">
        <span>#{card.id}</span>
        {card.enteredAt && (
          <time dateTime={card.enteredAt} title={new Date(card.enteredAt).toLocaleString()}>
            {timeInList(card.enteredAt, now)}
          </time>
        )}
        <button
          className="text-action"
          aria-label={`Actions for ${card.title}`}
          aria-expanded={open}
          onClick={() => setOpen(!open)}
        >
          {open ? 'Close' : '•••'}
        </button>
      </div>
      <CardEditor card={card} listId={list.id} disabled={disabled} change={change} expanded={open} />
      {open && (
        <CardMovement card={card} list={list} board={board} disabled={disabled} moveCard={moveCard} />
      )}
    </article>
  )
}
