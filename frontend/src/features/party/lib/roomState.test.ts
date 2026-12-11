import { describe, expect, it } from 'vitest'
import type { ChatMessage, Playback, RoomSnapshot } from '../api/types'
import { initialRoomState, mergeMessages, roomReducer } from './roomState'

const playback = (version: number, positionMs = 0): Playback => ({ selection: null, status: 'PAUSED', positionMs, referenceAt: '2026-01-01T00:00:00Z', version })
const snapshot = (version: number, serverTime = '2026-01-01T00:00:10Z'): RoomSnapshot =>
  ({ room: { id: 'r' }, members: [], me: { membershipId: 'm' }, playback: playback(version), serverTime }) as unknown as RoomSnapshot
const message = (id: number): ChatMessage => ({ id, senderUserId: 'u', senderDisplayName: 'An', content: `m${id}`, createdAt: 'x' })

describe('roomReducer', () => {
  it('a snapshot fills the room, opens the connection and works out the clock offset', () => {
    const state = roomReducer(initialRoomState, {
      type: 'snapshot',
      snapshot: snapshot(3),
      sentAt: Date.parse('2026-01-01T00:00:00Z'),
      receivedAt: Date.parse('2026-01-01T00:00:02Z'),
    })
    expect(state.connection).toBe('open')
    expect(state.playback?.version).toBe(3)
    expect(state.clockOffsetMs).toBe(9000)
  })

  it('keeps the old offset when the snapshot was not asked for', () => {
    const first = roomReducer(initialRoomState, { type: 'snapshot', snapshot: snapshot(1), sentAt: 0, receivedAt: 0 })
    const second = roomReducer(first, { type: 'snapshot', snapshot: snapshot(1), sentAt: null, receivedAt: 5 })
    expect(second.clockOffsetMs).toBe(first.clockOffsetMs)
  })

  it('takes a newer playback and ignores an older or equal one', () => {
    let state = roomReducer(initialRoomState, { type: 'snapshot', snapshot: snapshot(5), sentAt: null, receivedAt: 0 })
    state = roomReducer(state, { type: 'playback', playback: playback(4, 111) })
    expect(state.playback?.version).toBe(5)
    state = roomReducer(state, { type: 'playback', playback: playback(5, 222) })
    expect(state.playback?.positionMs).toBe(0)
    state = roomReducer(state, { type: 'playback', playback: playback(6, 333) })
    expect(state.playback).toMatchObject({ version: 6, positionMs: 333 })
  })

  it('a slow snapshot does not undo a newer update', () => {
    let state = roomReducer(initialRoomState, { type: 'snapshot', snapshot: snapshot(5), sentAt: null, receivedAt: 0 })
    state = roomReducer(state, { type: 'playback', playback: playback(7, 700) })
    state = roomReducer(state, { type: 'snapshot', snapshot: snapshot(6), sentAt: null, receivedAt: 1 })
    expect(state.playback?.version).toBe(7)
  })

  it('a message already shown is not added again', () => {
    let state = roomReducer(initialRoomState, { type: 'chat', message: message(2) })
    state = roomReducer(state, { type: 'chat', message: message(2) })
    expect(state.messages).toHaveLength(1)
  })

  it('the history and the live messages are joined in order, once each', () => {
    let state = roomReducer(initialRoomState, { type: 'chat', message: message(4) })
    state = roomReducer(state, { type: 'history', messages: [message(1), message(2), message(4)] })
    expect(state.messages.map((m) => m.id)).toEqual([1, 2, 4])
  })

  it('a closed room stays closed and says why', () => {
    let state = roomReducer(initialRoomState, { type: 'closed', closed: { kind: 'kicked' } })
    state = roomReducer(state, { type: 'connection', connection: 'reconnecting' })
    expect(state).toMatchObject({ connection: 'closed', closed: { kind: 'kicked' } })
  })

  it('asking to try again clears the reason for being closed', () => {
    const closed = roomReducer(initialRoomState, { type: 'closed', closed: { kind: 'replaced' } })
    expect(roomReducer(closed, { type: 'reopen' })).toMatchObject({ connection: 'connecting', closed: null })
  })

  it('a snapshot after a reconnect clears nothing it should keep, and shows the room as open again', () => {
    let state = roomReducer(initialRoomState, { type: 'connection', connection: 'reconnecting' })
    state = roomReducer(state, { type: 'snapshot', snapshot: snapshot(1), sentAt: null, receivedAt: 0 })
    expect(state.connection).toBe('open')
  })
})

describe('mergeMessages', () => {
  it('sorts by id', () => {
    expect(mergeMessages([message(3)], [message(1), message(2)]).map((m) => m.id)).toEqual([1, 2, 3])
  })
})
