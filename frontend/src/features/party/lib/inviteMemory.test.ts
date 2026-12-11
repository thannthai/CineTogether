import { describe, expect, it } from 'vitest'
import { recallInvite, rememberInvite } from './inviteMemory'

const fakeStorage = () => {
  const map = new Map<string, string>()
  return { getItem: (k: string) => map.get(k) ?? null, setItem: (k: string, v: string) => void map.set(k, v) }
}

describe('inviteMemory', () => {
  it('gives back the code of the room it was stored for, and only that room', () => {
    const storage = fakeStorage()
    rememberInvite('room-1', 'CODE1', storage)
    expect(recallInvite('room-1', storage)).toBe('CODE1')
    expect(recallInvite('room-2', storage)).toBeNull()
  })
  it('forgets nothing and fails nowhere when storage throws', () => {
    const broken = { getItem: () => { throw new Error('blocked') }, setItem: () => { throw new Error('blocked') } }
    expect(() => rememberInvite('r', 'c', broken)).not.toThrow()
    expect(recallInvite('r', broken)).toBeNull()
  })
})
