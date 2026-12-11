import { backoffDelay } from './backoff'
import { authMessage, parseServerMessage, stateRequestMessage, type ServerMessage } from './roomProtocol'
import type { Closed, RoomAction } from './roomState'

// The part of a WebSocket this client uses, so a test can stand in for it.
export type SocketLike = {
  readyState: number
  send: (data: string) => void
  close: (code?: number) => void
  onopen: (() => void) | null
  onmessage: ((event: { data: unknown }) => void) | null
  onclose: ((event: { code: number }) => void) | null
}

const OPEN = 1

// A command the server refused, or that could not be sent. `code` is the server's error code, or one of ours (NOT_CONNECTED, TIMEOUT,
// CONNECTION_LOST).
export class RoomCommandError extends Error {
  readonly code: string
  readonly currentVersion: number | null

  constructor(code: string, message = code, currentVersion: number | null = null) {
    super(message)
    this.code = code
    this.currentVersion = currentVersion
  }
}

type Options = {
  url: string
  getToken: () => Promise<string | null>
  dispatch: (action: RoomAction) => void
  // The first snapshot of every connection: the moment to load what a (re)connected client may have missed, such as the chat history.
  onSynced?: () => void
  createSocket?: (url: string) => SocketLike
  now?: () => number
  random?: () => number
  // The access token is sent again on the open socket this often, so it never runs out while the room is open (api.md §3.5).
  renewEveryMs?: number
  commandTimeoutMs?: number
}

type Pending = { resolve: (payload: Record<string, unknown>) => void; reject: (error: RoomCommandError) => void; timer: ReturnType<typeof setTimeout> }

const MAX_AUTH_FAILURES = 3

/**
 * One member's connection to one room (api.md §3). It opens the socket, authenticates, keeps the token fresh, hands what the server says to
 * `dispatch`, and reconnects with a growing delay when the connection is lost, until the server says the member is out for good (room
 * ended, removed, replaced, no longer a member). It knows nothing of React.
 */
export class RoomSocketClient {
  private readonly options: Required<Pick<Options, 'now' | 'random' | 'renewEveryMs' | 'commandTimeoutMs'>> & Options
  private socket: SocketLike | null = null
  private attempt = 0
  private authFailures = 0
  private stopped = false
  private finished = false
  private authenticated = false
  private counter = 0
  private reconnectTimer: ReturnType<typeof setTimeout> | undefined
  private renewTimer: ReturnType<typeof setInterval> | undefined
  private snapshotTimer: ReturnType<typeof setTimeout> | undefined
  private readonly pending = new Map<string, Pending>()
  private readonly sentAt = new Map<string, number>()

  constructor(options: Options) {
    this.options = { now: () => Date.now(), random: () => Math.random(), renewEveryMs: 5 * 60_000, commandTimeoutMs: 8000, ...options }
  }

  start() {
    this.stopped = false
    this.finished = false
    this.open()
  }

  // Leaves for good (the page is closed or the member left): nothing is reconnected or reported after this.
  stop() {
    this.stopped = true
    this.clearTimers()
    this.failPending('CONNECTION_LOST')
    const socket = this.socket
    this.socket = null
    socket?.close(1000)
  }

  // After a stop by the server (for example SESSION_REPLACED, "Dùng ở đây"), or to try again now instead of waiting.
  reconnect() {
    this.clearTimers()
    this.failPending('CONNECTION_LOST')
    const socket = this.socket
    this.socket = null
    socket?.close(1000)
    this.attempt = 0
    this.authFailures = 0
    this.stopped = false
    this.finished = false
    this.open()
  }

  // Sends a command and waits for the server to accept or refuse it.
  request(build: (requestId: string) => string): Promise<Record<string, unknown>> {
    const socket = this.socket
    if (!socket || socket.readyState !== OPEN || !this.authenticated) return Promise.reject(new RoomCommandError('NOT_CONNECTED'))
    const requestId = this.nextId('c')
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        this.pending.delete(requestId)
        reject(new RoomCommandError('TIMEOUT'))
      }, this.options.commandTimeoutMs)
      this.pending.set(requestId, { resolve, reject, timer })
      try {
        socket.send(build(requestId))
      } catch {
        clearTimeout(timer)
        this.pending.delete(requestId)
        reject(new RoomCommandError('NOT_CONNECTED'))
      }
    })
  }

  // Asks for the current snapshot (after ROOM_CHANGED, a stale command, or any doubt).
  requestSnapshot() {
    const socket = this.socket
    if (!socket || socket.readyState !== OPEN || !this.authenticated) return
    const requestId = this.nextId('s')
    this.sentAt.set(requestId, this.options.now())
    socket.send(stateRequestMessage(requestId))
  }

  // ---- connecting ----

  private open() {
    const { url, dispatch, createSocket } = this.options
    dispatch({ type: 'connection', connection: this.attempt === 0 ? 'connecting' : 'reconnecting' })
    this.authenticated = false
    const socket = createSocket ? createSocket(url) : (new WebSocket(url) as unknown as SocketLike)
    this.socket = socket
    socket.onopen = () => void this.authenticate(socket)
    socket.onmessage = (event) => {
      if (socket === this.socket && typeof event.data === 'string') this.handle(socket, event.data)
    }
    socket.onclose = () => {
      if (socket === this.socket) this.lost()
    }
  }

  private async authenticate(socket: SocketLike) {
    const token = await this.options.getToken().catch(() => null)
    if (socket !== this.socket) return
    if (!token) {
      this.finish({ kind: 'authFailed' })
      return
    }
    const requestId = this.nextId('auth')
    this.sentAt.set(requestId, this.options.now())
    socket.send(authMessage(requestId, token))
  }

  private lost() {
    this.socket = null
    this.authenticated = false
    clearInterval(this.renewTimer)
    this.failPending('CONNECTION_LOST')
    if (this.stopped || this.finished) return
    this.options.dispatch({ type: 'connection', connection: 'reconnecting' })
    const delay = backoffDelay(this.attempt++, this.options.random())
    this.reconnectTimer = setTimeout(() => this.open(), delay)
  }

  // The server says this member is out for good, or the client gives up: no reconnecting.
  private finish(closed: Closed) {
    this.finished = true
    this.clearTimers()
    this.failPending('CONNECTION_LOST')
    this.options.dispatch({ type: 'closed', closed })
    const socket = this.socket
    this.socket = null
    socket?.close(1000)
  }

  // ---- what the server says ----

  private handle(socket: SocketLike, raw: string) {
    const message = parseServerMessage(raw)
    if (!message) return
    const { dispatch } = this.options
    switch (message.type) {
      case 'ROOM_SNAPSHOT':
        this.onSnapshot(socket, message)
        break
      case 'ROOM_CHANGED':
        // Several changes in a row (a member leaves and the Host changes) need one snapshot, not one each.
        clearTimeout(this.snapshotTimer)
        this.snapshotTimer = setTimeout(() => this.requestSnapshot(), 100)
        break
      case 'PLAYBACK_UPDATED':
        dispatch({ type: 'playback', playback: message.playback })
        break
      case 'CHAT_MESSAGE':
        dispatch({ type: 'chat', message: message.message })
        break
      case 'ROOM_ENDED':
        this.finish({ kind: 'ended', reason: message.reason })
        break
      case 'MEMBER_KICKED':
        this.finish({ kind: 'kicked' })
        break
      case 'SESSION_REPLACED':
        this.finish({ kind: 'replaced' })
        break
      case 'COMMAND_ACK':
        this.settle(message.requestId, (pending) => pending.resolve(message.payload))
        break
      case 'ERROR':
        this.onError(message)
        break
    }
  }

  private onSnapshot(socket: SocketLike, message: Extract<ServerMessage, { type: 'ROOM_SNAPSHOT' }>) {
    const requestId = message.requestId
    const sent = requestId ? (this.sentAt.get(requestId) ?? null) : null
    if (requestId) this.sentAt.delete(requestId)
    this.options.dispatch({ type: 'snapshot', snapshot: message.snapshot, sentAt: sent, receivedAt: this.options.now() })
    if (!this.authenticated) {
      this.authenticated = true
      this.attempt = 0
      this.authFailures = 0
      this.renewTimer = setInterval(() => void this.renew(socket), this.options.renewEveryMs)
      this.options.onSynced?.()
    }
  }

  private async renew(socket: SocketLike) {
    const token = await this.options.getToken().catch(() => null)
    if (token && socket === this.socket && socket.readyState === OPEN) socket.send(authMessage(this.nextId('renew'), token))
  }

  private onError(message: Extract<ServerMessage, { type: 'ERROR' }>) {
    const refused = message.requestId ? this.pending.get(message.requestId) : undefined
    if (refused && message.requestId) {
      this.settle(message.requestId, (pending) => pending.reject(new RoomCommandError(message.code, message.message, message.currentVersion)))
    }
    switch (message.code) {
      case 'MEMBERSHIP_REQUIRED':
        this.finish({ kind: 'notMember' })
        break
      case 'ROOM_NOT_FOUND':
        this.finish({ kind: 'notFound' })
        break
      case 'ROOM_ENDED':
        this.finish({ kind: 'ended', reason: 'ENDED' })
        break
      case 'SESSION_REPLACED':
        this.finish({ kind: 'replaced' })
        break
      case 'AUTH_FAILED':
        // The server closes after this. A token that was just refreshed usually works the next time; if not, say so.
        if (++this.authFailures >= MAX_AUTH_FAILURES) this.finish({ kind: 'authFailed' })
        break
      // Everything else (VALIDATION_ERROR, HOST_ONLY, STALE_PLAYBACK_VERSION, RATE_LIMITED...) belongs to the command that was refused.
    }
  }

  private settle(requestId: string | null, apply: (pending: Pending) => void) {
    if (!requestId) return
    const pending = this.pending.get(requestId)
    if (!pending) return
    clearTimeout(pending.timer)
    this.pending.delete(requestId)
    apply(pending)
  }

  private failPending(code: string) {
    for (const [id, pending] of this.pending) {
      clearTimeout(pending.timer)
      pending.reject(new RoomCommandError(code))
      this.pending.delete(id)
    }
    this.sentAt.clear()
  }

  private clearTimers() {
    clearTimeout(this.reconnectTimer)
    clearInterval(this.renewTimer)
    clearTimeout(this.snapshotTimer)
  }

  private nextId(prefix: string) {
    return `${prefix}-${++this.counter}`
  }
}
