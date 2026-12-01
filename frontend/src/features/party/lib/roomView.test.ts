import { describe, expect, it } from 'vitest'
import { formatClock, formatDuration, parseRoomView } from './roomView'

describe('parseRoomView', () => {
  it('defaults to the host in a normal room', () => {
    expect(parseRoomView(new URLSearchParams(''))).toEqual({ role: 'host', state: 'normal', emptyChat: false })
  })

  it('reads the role, the state and the empty chat flag', () => {
    const view = parseRoomView(new URLSearchParams('role=viewer&state=full&chat=empty'))
    expect(view).toEqual({ role: 'viewer', state: 'full', emptyChat: true })
  })

  it('ignores values it does not know', () => {
    const view = parseRoomView(new URLSearchParams('role=admin&state=boom'))
    expect(view).toEqual({ role: 'host', state: 'normal', emptyChat: false })
  })
})

describe('formatClock', () => {
  it('shows minutes and seconds under an hour', () => {
    expect(formatClock(75)).toBe('1:15')
    expect(formatClock(0)).toBe('0:00')
  })

  it('shows hours from one hour on', () => {
    expect(formatClock(3725)).toBe('1:02:05')
  })

  it('never goes below zero', () => {
    expect(formatClock(-5)).toBe('0:00')
  })
})

describe('formatDuration', () => {
  it('says hours and minutes', () => {
    expect(formatDuration(2 * 3600 + 49 * 60)).toBe('2 giờ 49 phút')
  })

  it('leaves out a zero part', () => {
    expect(formatDuration(3600)).toBe('1 giờ')
    expect(formatDuration(45 * 60)).toBe('45 phút')
  })
})
