import type { BoardList } from '../../api/contracts'

export function full(list: BoardList) {
  return list.wipLimit != null && list.cards.length >= list.wipLimit
}

export function timeInList(enteredAt: string, now: number) {
  const minutes = Math.max(0, Math.floor((now - Date.parse(enteredAt)) / 60000))
  if (minutes < 1) return 'Just arrived'
  if (minutes < 60) return minutes + 'm in list'
  if (minutes < 1440) return Math.floor(minutes / 60) + 'h in list'
  return Math.floor(minutes / 1440) + 'd in list'
}
