import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { errorMessage } from '../../../shared/lib/apiError'
import { Icon } from '../../../shared/ui/Icon'
import { Modal } from '../../../shared/ui/Modal'
import { createRoom } from '../api/roomsApi'
import type { Visibility } from '../api/types'
import { rememberInvite } from '../lib/inviteMemory'
import type { PickedMovie } from '../lib/movieChoice'
import { MoviePicker } from './MoviePicker'

type Props = { onClose: () => void; initialMovie?: { providerKey: string; movieId: string } | null }

const CHOICES: { value: Visibility; title: string; icon: 'lock' | 'globe'; text: string }[] = [
  { value: 'PRIVATE', title: 'Riêng tư', icon: 'lock', text: 'Chỉ ai có link mời mới vào được.' },
  { value: 'PUBLIC', title: 'Công khai', icon: 'globe', text: 'Hiện trong danh sách để mọi người cùng tham gia.' },
]

// Creating a room: who may come in, and (if you already know) the movie. The movie can also be chosen later, in the room.
export function CreateRoomModal({ onClose, initialMovie = null }: Props) {
  const navigate = useNavigate()
  const [visibility, setVisibility] = useState<Visibility>('PRIVATE')
  const [picked, setPicked] = useState<PickedMovie | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const submit = async () => {
    setBusy(true)
    setError(null)
    try {
      const room = await createRoom(visibility, picked?.selection ?? null)
      rememberInvite(room.roomId, room.inviteCode)
      navigate(`/rooms/${room.roomId}`)
    } catch (failure) {
      setError(errorMessage(failure))
      setBusy(false)
    }
  }

  return (
    <Modal onClose={onClose} labelledBy="create-room-title" className="wide">
      <h2 id="create-room-title">Tạo phòng xem chung</h2>

      <div className="visibility-seg" role="radiogroup" aria-label="Ai được vào phòng">
        {CHOICES.map((choice) => (
          <button key={choice.value} role="radio" aria-checked={visibility === choice.value} title={choice.text} className={visibility === choice.value ? 'selected' : ''} onClick={() => setVisibility(choice.value)}>
            <Icon name={choice.icon} size={16} /> {choice.title}
          </button>
        ))}
      </div>

      <p className="field-label">Phim (không bắt buộc, có thể chọn sau trong phòng)</p>
      <MoviePicker initial={initialMovie} onChange={setPicked} />

      {error && (
        <p className="dialog-error" role="alert">
          <Icon name="alert" size={16} /> {error}
        </p>
      )}
      <div className="dialog-actions">
        <button className="btn secondary" onClick={onClose}>
          Huỷ
        </button>
        <button className="btn primary" disabled={busy} onClick={() => void submit()}>
          {busy ? 'Đang tạo…' : 'Tạo phòng'}
        </button>
      </div>
    </Modal>
  )
}
