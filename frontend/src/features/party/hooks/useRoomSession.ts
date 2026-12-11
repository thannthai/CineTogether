import { useCallback, useEffect, useMemo, useReducer, useRef } from 'react'
import { env } from '../../../config/env'
import { getAccessToken } from '../../../shared/lib/supabase'
import { getMessages } from '../api/roomsApi'
import type { Selection } from '../api/types'
import { chatMessage, playbackCommandMessage, type PlaybackAction } from '../lib/roomProtocol'
import { RoomCommandError, RoomSocketClient } from '../lib/roomSocketClient'
import { initialRoomState, roomReducer } from '../lib/roomState'
import { roomSocketUrl } from '../lib/roomSocketUrl'

export type HostCommand = { action: PlaybackAction; positionMs?: number; selection?: Selection }

// One member's live view of one room: the connection, the room as the server last told it, the chat, and the things the member can do.
export function useRoomSession(roomId: string, enabled: boolean) {
  const [state, dispatch] = useReducer(roomReducer, initialRoomState)
  const client = useRef<RoomSocketClient | null>(null)
  // The version the next Host command is made against: the newest the room has told, or the one the last command produced.
  const version = useRef(0)
  const queue = useRef<Promise<unknown>>(Promise.resolve())

  useEffect(() => {
    if (state.playback) version.current = Math.max(version.current, state.playback.version)
  }, [state.playback])

  useEffect(() => {
    if (!enabled) return
    const history = new AbortController()
    const socket = new RoomSocketClient({
      url: roomSocketUrl(env.apiBaseUrl, roomId),
      getToken: getAccessToken,
      dispatch,
      // Every time the connection is (re)established: what was said while the member was away comes from the history.
      onSynced: () => {
        getMessages(roomId, history.signal)
          .then((messages) => dispatch({ type: 'history', messages }))
          .catch(() => {})
      },
    })
    client.current = socket
    version.current = 0
    // One beat later: in development React runs an effect, cleans it up and runs it again at once, and a socket opened and closed in
    // that instant makes the browser warn. Cleaned up before the beat, this one never opens.
    const starting = window.setTimeout(() => socket.start(), 0)
    return () => {
      window.clearTimeout(starting)
      history.abort()
      socket.stop()
      client.current = null
    }
  }, [roomId, enabled])

  const requestSnapshot = useCallback(() => client.current?.requestSnapshot(), [])

  // Rejects with a RoomCommandError (VALIDATION_ERROR, RATE_LIMITED, NOT_CONNECTED...). The text is shown by the one who asked.
  const sendChat = useCallback((text: string) => {
    const socket = client.current
    if (!socket) return Promise.reject(new RoomCommandError('NOT_CONNECTED'))
    return socket.request((id) => chatMessage(id, text)).then(() => undefined)
  }, [])

  // Host commands go one at a time, each made against the version the one before produced: the server refuses a command made against an
  // older version (api.md §3.3), so two sent together would lose the second.
  const sendPlayback = useCallback(
    (command: HostCommand) => {
      const run = async () => {
        const socket = client.current
        if (!socket) throw new RoomCommandError('NOT_CONNECTED')
        try {
          const ack = await socket.request((id) => playbackCommandMessage(id, { ...command, expectedVersion: version.current }))
          if (typeof ack.version === 'number') version.current = Math.max(version.current, ack.version)
        } catch (error) {
          // Made against an old version: the room's own state is the truth, so ask for it.
          if (error instanceof RoomCommandError && error.code === 'STALE_PLAYBACK_VERSION') {
            if (error.currentVersion !== null) version.current = Math.max(version.current, error.currentVersion)
            socket.requestSnapshot()
          }
          throw error
        }
      }
      const result = queue.current.then(run, run)
      queue.current = result.catch(() => {})
      return result
    },
    [],
  )

  const reconnect = useCallback(() => {
    dispatch({ type: 'reopen' })
    client.current?.reconnect()
  }, [])

  return useMemo(() => ({ state, requestSnapshot, sendChat, sendPlayback, reconnect }), [state, requestSnapshot, sendChat, sendPlayback, reconnect])
}
