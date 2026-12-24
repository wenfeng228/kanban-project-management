import { useState } from 'react'
import type { BoardList } from '../../api/contracts'

interface Props {
  list: BoardList
  disabled: boolean
  change: (method: string, path: string, body?: unknown) => Promise<boolean>
}

export function ListSettings({ list, disabled, change }: Props) {
  const [open, setOpen] = useState(false)
  const [limit, setLimit] = useState('')
  const path = `/lists/${list.id}/limit`
  async function save(event: React.FormEvent) {
    event.preventDefault()
    if (disabled) return
    const saved =
      limit === '' ? await change('DELETE', path) : await change('PUT', path, { limit: Number(limit) })
    if (saved) setOpen(false)
  }
  if (!open)
    return (
      <button
        className="text-action"
        disabled={disabled}
        onClick={() => {
          setLimit(list.wipLimit?.toString() ?? '')
          setOpen(true)
        }}
      >
        WIP limit
      </button>
    )
  return (
    <form className="capacity-form" onSubmit={save}>
      <label>
        Max cards
        <input
          autoFocus
          type="number"
          min={Math.max(1, list.cards.length)}
          max={9999}
          value={limit}
          placeholder="No limit"
          onChange={(event) => setLimit(event.target.value)}
          className="form-control form-control-sm"
          disabled={disabled}
        />
      </label>
      <button className="btn btn-dark btn-sm" disabled={disabled}>
        Apply
      </button>
      <button type="button" onClick={() => setOpen(false)} className="text-action">
        Cancel
      </button>
      <small>Leave blank to remove the limit.</small>
    </form>
  )
}
