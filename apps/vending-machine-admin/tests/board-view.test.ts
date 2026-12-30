import { describe, expect, it } from 'vitest'
import { boardLive, fresh, toVnd, type BoardDevice } from '../src/lib/board-view'
describe('board data presentation', () => {
  it('keeps missing values separate from genuine zero, without rounding fractional VND', () => {
    expect(toVnd(null, 1000)).toBeNull()
    expect(toVnd('0', 1000)).toBe(0)
    expect(toVnd('5', 0)).toBeNull()
    expect(toVnd('5.01', 1000)).toBe(5010)
    expect(toVnd('0.01', 1)).toBeNull()
    expect(toVnd('0.29', 100)).toBe(29)
  })
  it('expires board data when polling stops or only the bridge heartbeat is fresh', () => {
    const d = { status: 'LIVE', lastSeen: 100000, board: { lastRxAt: 50000 } } as BoardDevice
    expect(boardLive(d, 100000)).toBe(true)
    expect(boardLive(d, 110000)).toBe(false)
    expect(boardLive(d, 100000, 'network error')).toBe(false)
    expect(fresh(null, 100000)).toBe(false)
    expect(fresh(100001, 100000)).toBe(false)
  })
})
