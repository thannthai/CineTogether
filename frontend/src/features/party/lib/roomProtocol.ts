import type { ChatMessage, EndReason, Playback, RoomSnapshot } from '../api/types'

// Messages of the room socket (api.md §3). Everything that arrives is checked for its shape before it is used.
export type ServerMessage =
  | { type: 'ROOM_SNAPSHOT'; requestId: string | null; snapshot: RoomSnapshot }
  | { type: 'ROOM_CHANGED'; reason: string }
  | { type: 'PLAYBACK_UPDATED'; playback: Playback }
  | { type: 'CHAT_MESSAGE'; message: ChatMessage }
  | { type: 'ROOM_ENDED'; reason: EndReason | string }
  | { type: 'COMMAND_ACK'; requestId: string | null; payload: Record<string, unknown> }
  | { type: 'MEMBER_KICKED' }
  | { type: 'SESSION_REPLACED' }
  | { type: 'ERROR'; requestId: string | null; code: string; message: string; currentVersion: number | null }

const isObject = (value: unknown): value is Record<string, unknown> => typeof value === 'object' && value !== null && !Array.isArray(value)
const text = (value: unknown): string | null => (typeof value === 'string' ? value : null)

// Null for anything that is not a message this client understands.
export function parseServerMessage(raw: string): ServerMessage | null {
  let data: unknown
  try {
    data = JSON.parse(raw)
  } catch {
    return null
  }
  if (!isObject(data) || typeof data.type !== 'string') return null
  const payload = isObject(data.payload) ? data.payload : {}
  const requestId = text(data.requestId)

  switch (data.type) {
    case 'ROOM_SNAPSHOT':
      return isObject(payload.room) && Array.isArray(payload.members) && isObject(payload.me) && isObject(payload.playback)
        ? { type: 'ROOM_SNAPSHOT', requestId, snapshot: payload as unknown as RoomSnapshot }
        : null
    case 'ROOM_CHANGED':
      return { type: 'ROOM_CHANGED', reason: text(payload.reason) ?? '' }
    case 'PLAYBACK_UPDATED':
      return typeof payload.version === 'number' && typeof payload.positionMs === 'number'
        ? { type: 'PLAYBACK_UPDATED', playback: payload as unknown as Playback }
        : null
    case 'CHAT_MESSAGE':
      return typeof payload.id === 'number' && typeof payload.content === 'string'
        ? { type: 'CHAT_MESSAGE', message: payload as unknown as ChatMessage }
        : null
    case 'ROOM_ENDED':
      return { type: 'ROOM_ENDED', reason: text(payload.reason) ?? 'HOST_ENDED' }
    case 'COMMAND_ACK':
      return { type: 'COMMAND_ACK', requestId, payload }
    case 'MEMBER_KICKED':
      return { type: 'MEMBER_KICKED' }
    case 'SESSION_REPLACED':
      return { type: 'SESSION_REPLACED' }
    case 'ERROR':
      return {
        type: 'ERROR',
        requestId,
        code: text(payload.code) ?? 'INTERNAL_ERROR',
        message: text(payload.message) ?? '',
        currentVersion: typeof payload.currentVersion === 'number' ? payload.currentVersion : null,
      }
    default:
      return null
  }
}

export type PlaybackAction = 'PLAY' | 'PAUSE' | 'SEEK' | 'SELECT'

export type PlaybackCommandInput = {
  action: PlaybackAction
  expectedVersion: number
  positionMs?: number
  selection?: { providerKey: string; movieId: string; episodeId?: string | null }
}

const message = (type: string, requestId: string, payload: Record<string, unknown>) => JSON.stringify({ type, requestId, payload })

export const authMessage = (requestId: string, accessToken: string) => message('AUTH', requestId, { accessToken })
export const stateRequestMessage = (requestId: string) => message('STATE_REQUEST', requestId, {})
export const chatMessage = (requestId: string, content: string) => message('CHAT_SEND', requestId, { content })
export const playbackCommandMessage = (requestId: string, command: PlaybackCommandInput) =>
  message('PLAYBACK_COMMAND', requestId, { ...command })
