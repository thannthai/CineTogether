import { describe, expect, it } from 'vitest'
import { backoffDelay } from './backoff'

describe('backoffDelay', () => {
  it('doubles from one second and stops at fifteen', () => {
    expect([0, 1, 2, 3, 4, 5, 20].map((n) => backoffDelay(n, 0))).toEqual([1000, 2000, 4000, 8000, 15000, 15000, 15000])
  })
  it('adds at most a quarter of random spread', () => {
    expect(backoffDelay(0, 1)).toBe(1250)
    expect(backoffDelay(3, 0.5)).toBe(9000)
  })
  it('treats a negative attempt as the first', () => {
    expect(backoffDelay(-3, 0)).toBe(1000)
  })
})
