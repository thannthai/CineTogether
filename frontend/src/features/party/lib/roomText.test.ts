import { describe, expect, it } from 'vitest'
import { formatDuration, joinNote, roomTitle } from './roomText'

describe('formatDuration', () => {
  it('says hours and minutes', () => {
    expect(formatDuration(10140)).toBe('2 giờ 49 phút')
    expect(formatDuration(7200)).toBe('2 giờ')
    expect(formatDuration(1500)).toBe('25 phút')
  })
})

describe('joinNote', () => {
  it('says whether there is a place', () => {
    expect(joinNote({ available: true })).toBe('Còn chỗ tham gia')
    expect(joinNote({ available: false })).toBe('Phòng đã đầy')
  })
})

describe('roomTitle', () => {
  it('names the room after its Host, with a general name when there is none', () => {
    expect(roomTitle('Minh')).toBe('Phòng của Minh')
    expect(roomTitle(null)).toBe('Phòng xem chung')
    expect(roomTitle('  ')).toBe('Phòng xem chung')
  })
})
