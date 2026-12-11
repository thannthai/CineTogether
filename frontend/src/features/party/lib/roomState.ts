import type { ChatMessage, Playback, RoomSnapshot } from '../api/types'
import { clockOffsetMs } from './syncMath'

export type Connection = 'connecting' | 'open' | 'reconnecting' | 'closed'

// Why this client will not connect again by itself.
export type Closed =
  | { kind: 'ended'; reason: string }
  | { kind: 'kicked' }
  | { kind: 'replaced' }
  | { kind: 'notMember' }
  | { kind: 'notFound' }
  | { kind: 'authFailed' }

export type RoomState = {
  snapshot: RoomSnapshot | null
  // The playback as last told: from a snapshot or from an update, whichever has the higher version.
  playback: Playback | null
  messages: ChatMessage[]
  connection: Connection
  closed: Closed | null
  // How far the server's clock is ahead of this browser's.
  clockOffsetMs: number
}

export const initialRoomState: RoomState = {
  snapshot: null,
  playback: null,
  messages: [],
  connection: 'connecting',
  closed: null,
  clockOffsetMs: 0,
}

export type RoomAction =
  | { type: 'snapshot'; snapshot: RoomSnapshot; sentAt: number | null; receivedAt: number }
  | { type: 'playback'; playback: Playback }
  | { type: 'chat'; message: ChatMessage }
  | { type: 'history'; messages: ChatMessage[] }
  | { type: 'connection'; connection: Exclude<Connection, 'closed'> }
  | { type: 'closed'; closed: Closed }
  // The member asked to try again ('Dùng ở đây'): the reason for being closed is cleared.
  | { type: 'reopen' }

// Messages by id, oldest first, each once: the same message can come from the history and from the live feed.
export function mergeMessages(current: ChatMessage[], incoming: ChatMessage[]): ChatMessage[] {
  const byId = new Map<number, ChatMessage>()
  for (const message of [...current, ...incoming]) byId.set(message.id, message)
  return [...byId.values()].sort((a, b) => a.id - b.id)
}

// An older version never replaces a newer one: events can arrive out of order, and a snapshot can be slower than an update.
const newer = (current: Playback | null, candidate: Playback): boolean => current === null || candidate.version >= current.version

export function roomReducer(state: RoomState, action: RoomAction): RoomState {
  switch (action.type) {
    case 'snapshot': {
      const offset =
        action.sentAt === null
          ? state.clockOffsetMs
          : clockOffsetMs(Date.parse(action.snapshot.serverTime), action.sentAt, action.receivedAt)
      return {
        ...state,
        snapshot: action.snapshot,
        playback: newer(state.playback, action.snapshot.playback) ? action.snapshot.playback : state.playback,
        clockOffsetMs: offset,
        connection: 'open',
        closed: null,
      }
    }
    case 'playback':
      return newer(state.playback, action.playback) && action.playback.version !== state.playback?.version
        ? { ...state, playback: action.playback }
        : state
    case 'chat':
      return { ...state, messages: mergeMessages(state.messages, [action.message]) }
    case 'history':
      return { ...state, messages: mergeMessages(state.messages, action.messages) }
    case 'connection':
      // A closed room stays closed: a late "reconnecting" must not undo the reason shown.
      return state.closed ? state : { ...state, connection: action.connection }
    case 'closed':
      return { ...state, connection: 'closed', closed: action.closed }
    case 'reopen':
      return { ...state, connection: 'connecting', closed: null }
  }
}
