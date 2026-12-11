import { describe, expect, it } from 'vitest'
import type { RoomSnapshot } from '../api/types'
import { amHost, buildMembers, chatLines, myUserId, toneFor } from './roomModel'

const snapshot = (overrides: Partial<{ host: string | null; meStatus: string }> = {}): RoomSnapshot =>
  ({
    room: { hostUserId: overrides.host === undefined ? 'u1' : overrides.host },
    members: [
      { membershipId: 'm1', userId: 'u1', displayName: 'Minh', status: 'CONNECTED', joinedAt: '2026-01-01T00:00:00Z' },
      { membershipId: 'm2', userId: 'u2', displayName: 'An', status: 'DISCONNECTED', joinedAt: '2026-01-01T00:01:00Z' },
      { membershipId: 'm3', userId: 'u3', displayName: null, status: 'CONNECTED', joinedAt: '2026-01-01T00:02:00Z' },
    ],
    me: { membershipId: 'm1', status: overrides.meStatus ?? 'CONNECTED' },
  }) as unknown as RoomSnapshot

describe('myUserId', () => {
  it('finds the user through the membership', () => {
    expect(myUserId(snapshot())).toBe('u1')
  })
})

describe('amHost', () => {
  it('is true for the Host who is connected', () => {
    expect(amHost(snapshot())).toBe(true)
  })
  it('is false for another member, for a room awaiting a Host, and for a Host who is only reconnecting', () => {
    expect(amHost({ ...snapshot(), me: { membershipId: 'm2', status: 'CONNECTED', reconnectDeadlineAt: null } })).toBe(false)
    expect(amHost(snapshot({ host: null }))).toBe(false)
    expect(amHost(snapshot({ meStatus: 'DISCONNECTED' }))).toBe(false)
  })
})

describe('buildMembers', () => {
  it('puts the Host first, marks who is me, who is online, and names a member without a name', () => {
    const members = buildMembers(snapshot())
    expect(members.map((m) => m.name)).toEqual(['Minh', 'An', 'Người xem'])
    expect(members[0]).toMatchObject({ host: true, me: true, online: true })
    expect(members[1]).toMatchObject({ host: false, me: false, online: false })
  })
  it('keeps the order of joining when the Host is not the first to have joined', () => {
    const members = buildMembers(snapshot({ host: 'u3' }))
    expect(members.map((m) => m.userId)).toEqual(['u3', 'u1', 'u2'])
  })
})

describe('toneFor', () => {
  it('is the same for the same id and always one of the tones', () => {
    expect(toneFor('abc')).toBe(toneFor('abc'))
    expect(['pink', 'lavender', 'sky', 'peach', 'butter']).toContain(toneFor('zzz'))
  })
})

describe('chatLines', () => {
  it('marks my own messages and falls back to a name', () => {
    const lines = chatLines(
      [
        { id: 1, senderUserId: 'u1', senderDisplayName: 'Minh', content: 'hi', createdAt: 'not a date' },
        { id: 2, senderUserId: 'u2', senderDisplayName: null, content: 'yo', createdAt: '2026-01-01T00:00:00Z' },
      ],
      'u1',
    )
    expect(lines[0]).toMatchObject({ me: true, name: 'Minh', text: 'hi', time: '' })
    expect(lines[1]).toMatchObject({ me: false, name: 'Người xem' })
    expect(lines[1].time).toMatch(/^\d\d:\d\d$/)
  })
})
