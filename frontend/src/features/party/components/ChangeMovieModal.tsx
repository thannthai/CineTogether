import { useState } from 'react'
import { Icon } from '../../../shared/ui/Icon'
import { Modal } from '../../../shared/ui/Modal'
import type { PickedMovie } from '../lib/movieChoice'
import type { Selection } from '../api/types'
import { MoviePicker } from './MoviePicker'

type Props = {
  // What plays now: choosing exactly this again changes nothing.
  current: Selection | null
  onClose: () => void
  // Resolves when the room has accepted the change; rejects with the reason to show.
  onConfirm: (picked: PickedMovie) => Promise<void>
}

// Host only. Two steps: pick a movie (and an episode for a series), then confirm that it changes for everyone.
export function ChangeMovieModal({ current, onClose, onConfirm }: Props) {
  const [picked, setPicked] = useState<PickedMovie | null>(null)
  const [confirming, setConfirming] = useState(false)
  const [busy, setBusy] = useState(false)
  const same = picked !== null && current !== null && picked.selection.movieId === current.movieId && picked.selection.providerKey === current.providerKey && (picked.selection.episodeId ?? null) === (current.episodeId ?? null)
  const [error, setError] = useState<string | null>(null)

  const confirm = async () => {
    if (!picked) return
    setBusy(true)
    setError(null)
    try {
      await onConfirm(picked)
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Đã có lỗi xảy ra. Vui lòng thử lại.')
      setBusy(false)
    }
  }

  if (confirming && picked) {
    return (
      <Modal onClose={onClose} labelledBy="confirm-title">
        <h2 id="confirm-title">Đổi phim cho cả phòng?</h2>
        <p>
          Cả phòng sẽ chuyển sang <strong>{picked.title}</strong>
          {picked.episodeLabel ? `, ${picked.episodeLabel}` : ''} và phim bắt đầu lại từ đầu, tạm dừng.
        </p>
        {error && (
          <p className="dialog-error" role="alert">
            <Icon name="alert" size={16} /> {error}
          </p>
        )}
        <div className="dialog-actions">
          <button className="btn secondary" disabled={busy} onClick={() => setConfirming(false)}>
            Huỷ
          </button>
          <button className="btn primary" disabled={busy} onClick={() => void confirm()}>
            {busy ? 'Đang đổi…' : 'Đổi phim'}
          </button>
        </div>
      </Modal>
    )
  }

  return (
    <Modal onClose={onClose} labelledBy="change-title" className="wide">
      <h2 id="change-title">{current ? 'Đổi phim' : 'Chọn phim'}</h2>
      <MoviePicker onChange={setPicked} />
      <div className="dialog-actions">
        <button className="btn secondary" onClick={onClose}>
          Huỷ
        </button>
        <button className="btn primary" disabled={!picked || same} onClick={() => setConfirming(true)}>
          Xác nhận
        </button>
      </div>
    </Modal>
  )
}
