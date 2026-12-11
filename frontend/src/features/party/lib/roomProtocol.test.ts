import { describe, expect, it } from 'vitest'
import { authMessage, chatMessage, parseServerMessage, playbackCommandMessage, stateRequestMessage } from './roomProtocol'

const snapshotPayload = {
  room: { id: 'r' },
  members: [],
  me: { membershipId: 'm' },
  playback: { status: 'PAUSED', positionMs: 0, version: 0, selection: null, referenceAt: '2026-01-01T00:00:00Z' },
  serverTime: '2026-01-01T00:00:00Z',
}

describe('parseServerMessage', () => {
  it('reads a snapshot with its request id', () => {
    const parsed = parseServerMessage(JSON.stringify({ type: 'ROOM_SNAPSHOT', requestId: 'a1', payload: snapshotPayload }))
    expect(parsed).toMatchObject({ type: 'ROOM_SNAPSHOT', requestId: 'a1' })
  })
  it('refuses a snapshot that lacks its parts', () => {
    expect(parseServerMessage(JSON.stringify({ type: 'ROOM_SNAPSHOT', payload: { room: {} } }))).toBeNull()
  })
  it('reads the playback of an update', () => {
    const payload = { status: 'PLAYING', positionMs: 5000, version: 3, selection: null, referenceAt: 'x' }
    expect(parseServerMessage(JSON.stringify({ type: 'PLAYBACK_UPDATED', payload }))).toEqual({ type: 'PLAYBACK_UPDATED', playback: payload })
  })
  it('refuses an update without a numeric version', () => {
    expect(parseServerMessage(JSON.stringify({ type: 'PLAYBACK_UPDATED', payload: { positionMs: 1 } }))).toBeNull()
  })
  it('reads a chat message and refuses one without text', () => {
    const payload = { id: 4, senderUserId: 'u', senderDisplayName: 'An', content: 'hi', createdAt: 'x' }
    expect(parseServerMessage(JSON.stringify({ type: 'CHAT_MESSAGE', payload }))).toEqual({ type: 'CHAT_MESSAGE', message: payload })
    expect(parseServerMessage(JSON.stringify({ type: 'CHAT_MESSAGE', payload: { id: 4 } }))).toBeNull()
  })
  it('reads an error with its code and current version', () => {
    const parsed = parseServerMessage(JSON.stringify({ type: 'ERROR', requestId: 'c1', payload: { code: 'STALE_PLAYBACK_VERSION', message: 'm', currentVersion: 7 } }))
    expect(parsed).toEqual({ type: 'ERROR', requestId: 'c1', code: 'STALE_PLAYBACK_VERSION', message: 'm', currentVersion: 7 })
  })
  it('reads the ending, the kick and the replacement', () => {
    expect(parseServerMessage(JSON.stringify({ type: 'ROOM_ENDED', payload: { reason: 'MAX_LIFETIME' } }))).toEqual({ type: 'ROOM_ENDED', reason: 'MAX_LIFETIME' })
    expect(parseServerMessage('{"type":"MEMBER_KICKED"}')).toEqual({ type: 'MEMBER_KICKED' })
    expect(parseServerMessage('{"type":"SESSION_REPLACED"}')).toEqual({ type: 'SESSION_REPLACED' })
  })
  it('ignores what it does not know, and what is not JSON', () => {
    expect(parseServerMessage('{"type":"DANCE"}')).toBeNull()
    expect(parseServerMessage('nope')).toBeNull()
    expect(parseServerMessage('[1]')).toBeNull()
  })
})

describe('messages to the server', () => {
  it('builds each of them in the envelope of the protocol', () => {
    expect(JSON.parse(authMessage('a', 'tok'))).toEqual({ type: 'AUTH', requestId: 'a', payload: { accessToken: 'tok' } })
    expect(JSON.parse(stateRequestMessage('s'))).toEqual({ type: 'STATE_REQUEST', requestId: 's', payload: {} })
    expect(JSON.parse(chatMessage('c', 'hi'))).toEqual({ type: 'CHAT_SEND', requestId: 'c', payload: { content: 'hi' } })
    expect(JSON.parse(playbackCommandMessage('p', { action: 'SEEK', expectedVersion: 2, positionMs: 900 }))).toEqual({
      type: 'PLAYBACK_COMMAND',
      requestId: 'p',
      payload: { action: 'SEEK', expectedVersion: 2, positionMs: 900 },
    })
  })
})
