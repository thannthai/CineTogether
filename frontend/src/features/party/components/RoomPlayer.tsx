import { useCallback, useMemo, useRef } from 'react'
import { Icon } from '../../../shared/ui/Icon'
import { Playback, type PlayerApi, type RoomCommand, type RoomControl } from '../../watch'
import type { Playback as PlaybackState } from '../api/types'
import { useRoomSync } from '../hooks/useRoomSync'

type Props = {
  playback: PlaybackState | null
  clockOffsetMs: number
  canControl: boolean
  posterUrl: string | null
  onCommand: (command: RoomCommand) => void
  onPickMovie: () => void
}

// The room's player: the one of Watch Alone, driven by the room. What plays and where it is comes from the shared state; only the Host's
// controls work, and they tell the room.
export function RoomPlayer({ playback, clockOffsetMs, canControl, posterUrl, onCommand, onPickMovie }: Props) {
  const apiRef = useRef<PlayerApi | null>(null)
  const onApi = useCallback((api: PlayerApi | null) => {
    apiRef.current = api
  }, [])
  const control = useMemo<RoomControl>(() => ({ canControl, onCommand, onApi }), [canControl, onCommand, onApi])
  const { blocked, resume, autoMuted, unmute } = useRoomSync(playback, clockOffsetMs, apiRef)
  const selection = playback?.selection ?? null

  return (
    <div className="room-screen">
      {selection ? (
        <Playback
          providerKey={selection.providerKey}
          movieId={selection.movieId}
          episodeId={selection.episodeId ?? ''}
          poster={posterUrl}
          episodeNav={null}
          room={control}
        />
      ) : (
        <div className="screen-overlay">
          <p>{canControl ? 'Phòng chưa có phim. Hãy chọn một bộ phim để cùng xem.' : 'Host chưa chọn phim. Đợi một chút nhé.'}</p>
          {canControl && (
            <button className="btn primary" onClick={onPickMovie}>
              Chọn phim
            </button>
          )}
        </div>
      )}
      {selection && autoMuted && (
        <button className="screen-unmute" onClick={unmute}>
          <Icon name="mute" size={16} /> Bật tiếng
        </button>
      )}
      {selection && blocked && playback?.status === 'PLAYING' && (
        <button className="screen-overlay screen-resume" onClick={resume}>
          <span className="screen-resume-icon" aria-hidden="true">
            ▶
          </span>
          <span>Bấm để vào buổi xem cùng mọi người</span>
        </button>
      )}
    </div>
  )
}
