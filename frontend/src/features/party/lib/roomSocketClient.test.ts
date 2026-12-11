import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { RoomAction } from './roomState'
import { RoomCommandError, RoomSocketClient, type SocketLike } from './roomSocketClient'

class FakeSocket implements SocketLike {
  readyState = 0
  sent: { type: string; requestId: string; payload: Record<string, unknown> }[] = []
  closedWith: number | undefined
  onopen: (() => void) | null = null
  onmessage: ((event: { data: unknown }) => void) | null = null
  onclose: ((event: { code: number }) => void) | null = null
  send(data: string) {
    this.sent.push(JSON.parse(data))
  }
  close(code?: number) {
    this.closedWith = code
    this.readyState = 3
  }
  // What the test plays as the server and the network.
  open() {
    this.readyState = 1
    this.onopen?.()
  }
  say(type: string, payload: unknown = {}, requestId?: string) {
    this.onmessage?.({ data: JSON.stringify({ type, requestId, payload }) })
  }
  drop() {
    this.readyState = 3
    this.onclose?.({ code: 1006 })
  }
}

const SNAPSHOT = {
  room: { id: 'r' },
  members: [],
  me: { membershipId: 'm' },
  playback: { status: 'PAUSED', positionMs: 0, version: 0, selection: null, referenceAt: '2026-01-01T00:00:00Z' },
  serverTime: '2026-01-01T00:00:00Z',
}

let sockets: FakeSocket[]
let actions: RoomAction[]
let synced: number

function makeClient(overrides: { token?: string | null } = {}) {
  const token = overrides.token === undefined ? 'tok' : overrides.token
  return new RoomSocketClient({
    url: 'ws://x/ws/rooms/r',
    getToken: () => Promise.resolve(token),
    dispatch: (action) => actions.push(action),
    onSynced: () => synced++,
    createSocket: () => {
      const socket = new FakeSocket()
      sockets.push(socket)
      return socket
    },
    random: () => 0,
    renewEveryMs: 1000,
    commandTimeoutMs: 500,
  })
}

// Opens the socket, answers the AUTH with a snapshot, and returns the socket.
async function connect(client: RoomSocketClient): Promise<FakeSocket> {
  client.start()
  const socket = sockets.at(-1)!
  socket.open()
  await vi.advanceTimersByTimeAsync(0)
  const auth = socket.sent.find((m) => m.type === 'AUTH')!
  socket.say('ROOM_SNAPSHOT', SNAPSHOT, auth.requestId)
  return socket
}

const lastClosed = () => actions.filter((a) => a.type === 'closed').at(-1)

beforeEach(() => {
  vi.useFakeTimers()
  sockets = []
  actions = []
  synced = 0
})
afterEach(() => vi.useRealTimers())

describe('RoomSocketClient: connecting', () => {
  it('sends AUTH with the token first, and is open once the snapshot comes', async () => {
    const client = makeClient()
    const socket = await connect(client)
    expect(socket.sent[0]).toMatchObject({ type: 'AUTH', payload: { accessToken: 'tok' } })
    expect(actions.some((a) => a.type === 'snapshot')).toBe(true)
    expect(synced).toBe(1)
  })

  it('gives up with authFailed when there is no token', async () => {
    const client = makeClient({ token: null })
    client.start()
    sockets[0].open()
    await vi.advanceTimersByTimeAsync(0)
    expect(lastClosed()).toEqual({ type: 'closed', closed: { kind: 'authFailed' } })
    expect(sockets[0].sent).toHaveLength(0)
  })

  it('reports the clock offset using when the AUTH was sent', async () => {
    const client = makeClient()
    await connect(client)
    const snapshot = actions.find((a) => a.type === 'snapshot')
    expect(snapshot).toMatchObject({ type: 'snapshot', sentAt: expect.any(Number) })
  })
})

describe('RoomSocketClient: reconnecting', () => {
  it('reconnects after a drop with a growing delay, and asks to be synced again', async () => {
    const client = makeClient()
    const first = await connect(client)
    first.drop()
    expect(actions.at(-1)).toEqual({ type: 'connection', connection: 'reconnecting' })

    await vi.advanceTimersByTimeAsync(999)
    expect(sockets).toHaveLength(1)
    await vi.advanceTimersByTimeAsync(1)
    expect(sockets).toHaveLength(2)

    sockets[1].open()
    await vi.advanceTimersByTimeAsync(0)
    sockets[1].say('ROOM_SNAPSHOT', SNAPSHOT, sockets[1].sent[0].requestId)
    expect(synced).toBe(2)
  })

  it('waits longer after each failure and starts again from one second after a success', async () => {
    const client = makeClient()
    client.start()
    sockets[0].drop()
    await vi.advanceTimersByTimeAsync(1000)
    sockets[1].drop()
    await vi.advanceTimersByTimeAsync(1999)
    expect(sockets).toHaveLength(2)
    await vi.advanceTimersByTimeAsync(1)
    expect(sockets).toHaveLength(3)
    sockets[2].open()
    await vi.advanceTimersByTimeAsync(0)
    sockets[2].say('ROOM_SNAPSHOT', SNAPSHOT, sockets[2].sent[0].requestId)
    sockets[2].drop()
    await vi.advanceTimersByTimeAsync(1000)
    expect(sockets).toHaveLength(4)
  })

  it('does not reconnect after stop()', async () => {
    const client = makeClient()
    const socket = await connect(client)
    client.stop()
    socket.drop()
    await vi.advanceTimersByTimeAsync(60_000)
    expect(sockets).toHaveLength(1)
    expect(socket.closedWith).toBe(1000)
  })

  it('reconnect() opens a new connection at once', async () => {
    const client = makeClient()
    await connect(client)
    client.reconnect()
    expect(sockets).toHaveLength(2)
  })

  it('ignores the late close of a connection it already replaced', async () => {
    const client = makeClient()
    const old = await connect(client)
    client.reconnect()
    old.drop()
    await vi.advanceTimersByTimeAsync(60_000)
    expect(sockets).toHaveLength(2)
  })
})

describe('RoomSocketClient: the end of the road', () => {
  it.each([
    ['ROOM_ENDED', { reason: 'MAX_LIFETIME' }, { kind: 'ended', reason: 'MAX_LIFETIME' }],
    ['MEMBER_KICKED', {}, { kind: 'kicked' }],
    ['SESSION_REPLACED', {}, { kind: 'replaced' }],
  ])('%s closes the room for good, with no reconnect', async (type, payload, closed) => {
    const client = makeClient()
    const socket = await connect(client)
    socket.say(type, payload)
    expect(lastClosed()).toEqual({ type: 'closed', closed })
    socket.drop()
    await vi.advanceTimersByTimeAsync(60_000)
    expect(sockets).toHaveLength(1)
  })

  it.each([
    ['MEMBERSHIP_REQUIRED', { kind: 'notMember' }],
    ['ROOM_NOT_FOUND', { kind: 'notFound' }],
    ['ROOM_ENDED', { kind: 'ended', reason: 'ENDED' }],
  ])('the error %s is final too', async (code, closed) => {
    const client = makeClient()
    const socket = await connect(client)
    socket.say('ERROR', { code, message: '' })
    expect(lastClosed()).toEqual({ type: 'closed', closed })
  })

  it('tries again after a failed AUTH, and gives up after the third', async () => {
    const client = makeClient()
    client.start()
    for (let i = 0; i < 3; i++) {
      const socket = sockets.at(-1)!
      socket.open()
      await vi.advanceTimersByTimeAsync(0)
      socket.say('ERROR', { code: 'AUTH_FAILED', message: '' })
      expect(lastClosed()).toEqual(i < 2 ? undefined : { type: 'closed', closed: { kind: 'authFailed' } })
      if (i < 2) {
        socket.drop()
        await vi.advanceTimersByTimeAsync(20_000)
      }
    }
  })
})

describe('RoomSocketClient: what the server tells', () => {
  it('passes playback, chat and the room ending on', async () => {
    const client = makeClient()
    const socket = await connect(client)
    socket.say('PLAYBACK_UPDATED', { status: 'PLAYING', positionMs: 5, version: 1, selection: null, referenceAt: 'x' })
    socket.say('CHAT_MESSAGE', { id: 1, senderUserId: 'u', senderDisplayName: 'A', content: 'hi', createdAt: 'x' })
    expect(actions.some((a) => a.type === 'playback')).toBe(true)
    expect(actions.some((a) => a.type === 'chat')).toBe(true)
  })

  it('asks for one snapshot after several ROOM_CHANGED in a row', async () => {
    const client = makeClient()
    const socket = await connect(client)
    socket.say('ROOM_CHANGED', { reason: 'MEMBER_LEFT' })
    socket.say('ROOM_CHANGED', { reason: 'HOST_CHANGED' })
    await vi.advanceTimersByTimeAsync(100)
    expect(socket.sent.filter((m) => m.type === 'STATE_REQUEST')).toHaveLength(1)
  })

  it('ignores what it cannot read', async () => {
    const client = makeClient()
    const socket = await connect(client)
    const before = actions.length
    socket.onmessage?.({ data: 'not json' })
    socket.say('SOMETHING_NEW')
    expect(actions).toHaveLength(before)
  })
})

describe('RoomSocketClient: commands', () => {
  it('resolves with the payload of the acknowledgement', async () => {
    const client = makeClient()
    const socket = await connect(client)
    const result = client.request((id) => JSON.stringify({ type: 'CHAT_SEND', requestId: id, payload: { content: 'hi' } }))
    const sent = socket.sent.at(-1)!
    socket.say('COMMAND_ACK', { messageId: 9 }, sent.requestId)
    await expect(result).resolves.toEqual({ messageId: 9 })
  })

  it('rejects with the code the server gave, and its current version', async () => {
    const client = makeClient()
    const socket = await connect(client)
    const result = client.request((id) => JSON.stringify({ type: 'PLAYBACK_COMMAND', requestId: id, payload: {} }))
    socket.say('ERROR', { code: 'STALE_PLAYBACK_VERSION', message: 'old', currentVersion: 4 }, socket.sent.at(-1)!.requestId)
    await expect(result).rejects.toMatchObject({ code: 'STALE_PLAYBACK_VERSION', currentVersion: 4 })
  })

  it('rejects when nobody answers in time', async () => {
    const client = makeClient()
    await connect(client)
    const result = client.request((id) => JSON.stringify({ type: 'CHAT_SEND', requestId: id, payload: {} }))
    const assertion = expect(result).rejects.toBeInstanceOf(RoomCommandError)
    await vi.advanceTimersByTimeAsync(500)
    await assertion
  })

  it('rejects at once when it is not connected', async () => {
    const client = makeClient()
    await expect(client.request(() => '{}')).rejects.toMatchObject({ code: 'NOT_CONNECTED' })
  })

  it('rejects the commands that are waiting when the connection drops', async () => {
    const client = makeClient()
    const socket = await connect(client)
    const result = client.request((id) => JSON.stringify({ type: 'CHAT_SEND', requestId: id, payload: {} }))
    const assertion = expect(result).rejects.toMatchObject({ code: 'CONNECTION_LOST' })
    socket.drop()
    await assertion
  })
})

describe('RoomSocketClient: the token', () => {
  it('sends a fresh AUTH on the open socket now and then', async () => {
    const client = makeClient()
    const socket = await connect(client)
    await vi.advanceTimersByTimeAsync(2100)
    expect(socket.sent.filter((m) => m.type === 'AUTH').length).toBeGreaterThanOrEqual(3)
  })
})
