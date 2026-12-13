import { useCallback, useEffect, useRef, useState } from 'react'
import type { Room, VideoTrack } from 'livekit-client'
import { ApiError } from '../../../shared/lib/apiError'
import { getMediaToken } from '../api/roomsApi'
import { mediaErrorMessage, type MediaKind } from '../lib/mediaErrors'

// What one person in the call is doing, by user id.
export type PeerMedia = { micOn: boolean; camOn: boolean; speaking: boolean; video: VideoTrack | null }

// connecting: on the way; connected: in the call; unavailable: the server has no media set up; failed: could not join, or was put out.
export type MediaStatus = 'connecting' | 'connected' | 'unavailable' | 'failed'

export type RoomMedia = {
  status: MediaStatus
  peers: ReadonlyMap<string, PeerMedia>
  micOn: boolean
  camOn: boolean
  // A toggle is on its way (the browser may be asking for permission).
  busy: boolean
  // The browser will not play other people's voices until the user does something on the page.
  audioBlocked: boolean
  toggleMic: () => void
  toggleCamera: () => void
  enableAudio: () => void
  // Tries to join the call again after a failure.
  retry: () => void
}

type View = { peers: ReadonlyMap<string, PeerMedia>; micOn: boolean; camOn: boolean }

const EMPTY: View = { peers: new Map(), micOn: false, camOn: false }

// 360p keeps the upload small (the media server hands each viewer the layer that suits them).
const CAMERA = { resolution: { width: 640, height: 360, frameRate: 24 } }

function readView(room: Room): View {
  const peers = new Map<string, PeerMedia>()
  for (const participant of [room.localParticipant, ...room.remoteParticipants.values()]) {
    const publications = [...participant.videoTrackPublications.values()] as { track?: unknown; isMuted: boolean; videoTrack?: VideoTrack }[]
    const video = publications.find((publication) => publication.track && !publication.isMuted)?.videoTrack
    peers.set(participant.identity, {
      micOn: participant.isMicrophoneEnabled,
      camOn: participant.isCameraEnabled,
      speaking: participant.isSpeaking,
      video: video ?? null,
    })
  }
  return { peers, micOn: room.localParticipant.isMicrophoneEnabled, camOn: room.localParticipant.isCameraEnabled }
}

// The camera and the microphone of the room, through the media server. It joins the call as soon as the room is open (so other people can be
// heard and seen without turning anything on), and asks for the camera or the microphone only when the user presses its button.
// livekit-client is loaded on demand: it is big, and a room without a call never needs it.
export function useRoomMedia(roomId: string, enabled: boolean, onNotice: (message: string) => void): RoomMedia {
  const [status, setStatus] = useState<MediaStatus>('connecting')
  const [view, setView] = useState<View>(EMPTY)
  const [busy, setBusy] = useState(false)
  const [audioBlocked, setAudioBlocked] = useState(false)
  const [attempt, setAttempt] = useState(0)
  const roomRef = useRef<Room | null>(null)
  const notice = useRef(onNotice)
  useEffect(() => {
    notice.current = onNotice
  })

  useEffect(() => {
    if (!enabled) return
    let cancelled = false
    let room: Room | null = null
    // Other people's voices are played from hidden audio elements kept here.
    const audioBox = document.createElement('div')
    audioBox.hidden = true
    document.body.append(audioBox)

    const connect = async () => {
      setStatus('connecting')
      try {
        const [livekit, access] = await Promise.all([import('livekit-client'), getMediaToken(roomId)])
        if (cancelled) return
        // Diagnostics are off by default: localStorage.setItem('debug-room-media', '1') and reload to see LiveKit's own log in the console.
        if (localStorage.getItem('debug-room-media') === '1') livekit.setLogLevel('debug')
        const joined = new livekit.Room({ adaptiveStream: true, dynacast: true })
        room = joined
        const refresh = () => {
          if (!cancelled) setView(readView(joined))
        }
        const changes = [
          livekit.RoomEvent.ParticipantConnected,
          livekit.RoomEvent.ParticipantDisconnected,
          livekit.RoomEvent.TrackMuted,
          livekit.RoomEvent.TrackUnmuted,
          livekit.RoomEvent.LocalTrackPublished,
          livekit.RoomEvent.LocalTrackUnpublished,
          livekit.RoomEvent.ActiveSpeakersChanged,
        ] as const
        for (const event of changes) joined.on(event, refresh)
        joined.on(livekit.RoomEvent.TrackSubscribed, (track) => {
          if (track.kind === 'audio') audioBox.append(track.attach())
          refresh()
        })
        joined.on(livekit.RoomEvent.TrackUnsubscribed, (track) => {
          track.detach().forEach((element) => element.remove())
          refresh()
        })
        joined.on(livekit.RoomEvent.AudioPlaybackStatusChanged, () => {
          if (!cancelled) setAudioBlocked(!joined.canPlaybackAudio)
        })
        joined.on(livekit.RoomEvent.Disconnected, (reason) => {
          if (cancelled || reason === livekit.DisconnectReason.CLIENT_INITIATED) return
          roomRef.current = null
          setView(EMPTY)
          console.warn('[room-media] left the call, reason', reason)
          setStatus('failed')
          if (reason === livekit.DisconnectReason.DUPLICATE_IDENTITY) notice.current('Bạn đã vào cuộc gọi của phòng này ở nơi khác.')
        })
        console.info('[room-media] joining the call of', roomId)
        await joined.connect(access.url, access.token)
        console.info('[room-media] in the call')
        if (cancelled) {
          void joined.disconnect()
          return
        }
        roomRef.current = joined
        setStatus('connected')
        setAudioBlocked(!joined.canPlaybackAudio)
        refresh()
      } catch (failure) {
        if (cancelled) return
        console.warn('[room-media] could not join the call', failure)
        setStatus(failure instanceof ApiError && failure.code === 'MEDIA_UNAVAILABLE' ? 'unavailable' : 'failed')
      }
    }
    void connect()

    return () => {
      cancelled = true
      roomRef.current = null
      void room?.disconnect()
      audioBox.remove()
      setView(EMPTY)
      setAudioBlocked(false)
    }
  }, [roomId, enabled, attempt])

  const toggle = useCallback(
    async (kind: MediaKind) => {
      const room = roomRef.current
      if (!room) {
        // Not in the call: pressing a button tries to join again.
        setAttempt((count) => count + 1)
        return
      }
      setBusy(true)
      try {
        // A press is a gesture the browser accepts for playing the voices too.
        await room.startAudio().catch(() => undefined)
        const me = room.localParticipant
        if (kind === 'mic') await me.setMicrophoneEnabled(!me.isMicrophoneEnabled)
        else await me.setCameraEnabled(!me.isCameraEnabled, CAMERA)
      } catch (failure) {
        notice.current(mediaErrorMessage(failure, kind))
      } finally {
        setBusy(false)
        setView(readView(room))
      }
    },
    [],
  )

  const enableAudio = useCallback(() => {
    void roomRef.current?.startAudio().catch(() => undefined)
  }, [])

  return {
    status: enabled ? status : 'connecting',
    peers: view.peers,
    micOn: view.micOn,
    camOn: view.camOn,
    busy,
    audioBlocked,
    toggleMic: () => void toggle('mic'),
    toggleCamera: () => void toggle('camera'),
    enableAudio,
    retry: () => setAttempt((count) => count + 1),
  }
}
