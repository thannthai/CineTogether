import { useEffect, useRef } from 'react'
import type { VideoTrack } from 'livekit-client'
import { Icon } from '../../../shared/ui/Icon'
import type { PeerMedia } from '../hooks/useRoomMedia'
import type { RoomMember, Tone } from '../lib/roomModel'

export function Avatar({ name, tone, size = 40 }: { name: string; tone: Tone; size?: number }) {
  return (
    <span
      className="party-avatar"
      style={{ width: size, height: size, fontSize: size * 0.42, background: `var(--accent-${tone})` }}
      aria-hidden="true"
    >
      {name.charAt(0).toUpperCase()}
    </span>
  )
}

// The picture of a camera. The same track can be shown in two places (the strip and the side panel), so it is attached to this element only.
function TileVideo({ track }: { track: VideoTrack }) {
  const element = useRef<HTMLVideoElement>(null)
  useEffect(() => {
    const video = element.current
    if (!video) return
    track.attach(video)
    return () => {
      track.detach(video)
    }
  }, [track])
  return <video ref={element} className="tile-video" autoPlay playsInline muted />
}

// A member in the strip of people: their camera when it is on, else their avatar and name. A member who lost the connection is dimmed and
// says so. `media` is what they are doing in the call; it is absent until the call is joined.
export function MemberTile({ member, media }: { member: RoomMember; media?: PeerMedia }) {
  const showVideo = media?.camOn && media.video
  return (
    <div className={`tile ${member.online ? '' : 'offline'} ${member.me ? 'me' : ''} ${media?.speaking ? 'speaking' : ''}`}>
      {showVideo ? (
        <TileVideo track={media.video!} />
      ) : (
        <div className="tile-off">
          <Avatar name={member.name} tone={member.tone} size={52} />
        </div>
      )}
      <div className="tile-label">
        <span className="tile-name">{member.me ? 'Bạn' : member.name}</span>
        {member.host && <Icon name="crown" size={13} />}
      </div>
      {media && !media.micOn && (
        <span className="tile-mic muted" title="Đang tắt micro">
          <Icon name="micOff" size={12} />
        </span>
      )}
      {!member.online && <span className="tile-status">Đang kết nối lại…</span>}
    </div>
  )
}
