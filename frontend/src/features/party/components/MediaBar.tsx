import { Icon } from '../../../shared/ui/Icon'

type Props = {
  micOn: boolean
  camOn: boolean
  chatBadge: number
  onMic: () => void
  onCam: () => void
  onChat: () => void
  onPeople: () => void
}

// The member's own microphone and camera; on small screens also the buttons that open the side panel. The movie's
// volume stays in the player.
export function MediaBar({ micOn, camOn, chatBadge, onMic, onCam, onChat, onPeople }: Props) {
  return (
    <div className="media-bar" role="toolbar" aria-label="Micro và camera">
      <button className={`media-btn ${micOn ? '' : 'off'}`} onClick={onMic} aria-pressed={!micOn} aria-label={micOn ? 'Tắt micro' : 'Bật micro'}>
        <Icon name={micOn ? 'mic' : 'micOff'} size={20} />
      </button>
      <button className={`media-btn ${camOn ? '' : 'off'}`} onClick={onCam} aria-pressed={!camOn} aria-label={camOn ? 'Tắt camera' : 'Bật camera'}>
        <Icon name={camOn ? 'camera' : 'cameraOff'} size={20} />
      </button>
      <button className="media-btn only-small" onClick={onPeople} aria-label="Mọi người">
        <Icon name="people" size={20} />
      </button>
      <button className="media-btn only-small" onClick={onChat} aria-label="Trò chuyện">
        <Icon name="chat" size={20} />
        {chatBadge > 0 && <span className="media-badge">{chatBadge}</span>}
      </button>
    </div>
  )
}
