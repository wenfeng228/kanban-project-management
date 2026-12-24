import { expect, test } from 'vitest'
import { timeInList, full } from '../features/board/capacity'

test('only configured columns can be full', () => {
  const empty = { id: 1, boardId: 1, position: 0, name: 'Review', cards: [] }
  expect(full(empty)).toBe(false)
  expect(full({ ...empty, wipLimit: 1 })).toBe(false)
  expect(
    full({
      ...empty,
      wipLimit: 1,
      cards: [
        { id: 4, title: 'Test', position: 0, listId: 1, createdAt: '', updatedAt: '', description: null },
      ],
    }),
  ).toBe(true)
})
test('age uses elapsed time and tolerates clock skew', () => {
  const now = Date.parse('2026-01-02T00:00:00Z')
  expect(timeInList('2026-01-02T00:01:00Z', now)).toBe('Just arrived')
  expect(timeInList('2026-01-01T23:00:00Z', now)).toBe('1h in list')
  expect(timeInList('2026-01-01T00:00:00Z', now)).toBe('1d in list')
})
