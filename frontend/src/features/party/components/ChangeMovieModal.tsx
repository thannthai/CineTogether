import { useState } from 'react'
import { Icon } from '../../../shared/ui/Icon'
import { Modal } from '../../../shared/ui/Modal'
import { SAMPLE_MOVIES, type SampleMovie } from '../lib/mockRoom'

type Props = {
  currentId: string
  onClose: () => void
  onConfirm: (movie: SampleMovie, episode: number | null) => void
}

// Host only. Two steps: pick a movie (and an episode for a series), then confirm that it changes for everyone.
export function ChangeMovieModal({ currentId, onClose, onConfirm }: Props) {
  const [query, setQuery] = useState('')
  const [picked, setPicked] = useState<SampleMovie | null>(null)
  const [episode, setEpisode] = useState(1)
  const [confirming, setConfirming] = useState(false)

  const needle = query.trim().toLowerCase()
  const movies = SAMPLE_MOVIES.filter((movie) => !needle || movie.title.toLowerCase().includes(needle))

  if (confirming && picked) {
    return (
      <Modal onClose={onClose} labelledBy="confirm-title">
        <h2 id="confirm-title">Đổi phim cho cả phòng?</h2>
        <p>
          Cả phòng sẽ chuyển sang <strong>{picked.title}</strong>
          {picked.type === 'SERIES' ? `, tập ${episode}` : ''} và phim bắt đầu lại từ đầu, tạm dừng.
        </p>
        <div className="dialog-actions">
          <button className="btn secondary" onClick={() => setConfirming(false)}>
            Huỷ
          </button>
          <button className="btn primary" onClick={() => onConfirm(picked, picked.type === 'SERIES' ? episode : null)}>
            Đổi phim
          </button>
        </div>
      </Modal>
    )
  }

  return (
    <Modal onClose={onClose} labelledBy="change-title" className="wide">
      <div className="change">
        <h2 id="change-title">Đổi phim</h2>
        <label className="change-search">
          <Icon name="search" size={18} />
          <input value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Tìm phim…" aria-label="Tìm phim" />
        </label>

        {movies.length === 0 ? (
          <p className="change-empty">Không tìm thấy phim nào.</p>
        ) : (
          <ul className="change-grid">
            {movies.map((movie) => (
              <li key={movie.id}>
                <button
                  className={`movie-pick ${picked?.id === movie.id ? 'selected' : ''}`}
                  aria-pressed={picked?.id === movie.id}
                  onClick={() => {
                    setPicked(movie)
                    setEpisode(1)
                  }}
                >
                  <span className={`movie-pick-art party-tone-${movie.tone}`} aria-hidden="true">
                    {movie.title.charAt(0)}
                    {picked?.id === movie.id && (
                      <span className="movie-pick-check">
                        <Icon name="check" size={16} />
                      </span>
                    )}
                  </span>
                  <strong>{movie.title}</strong>
                  <span>
                    {movie.year} · {movie.type === 'MOVIE' ? 'Phim lẻ' : 'Phim bộ'}
                  </span>
                  <span>{movie.genre}</span>
                  {movie.id === currentId && <em>Đang xem</em>}
                </button>
              </li>
            ))}
          </ul>
        )}

        {picked?.type === 'SERIES' && picked.episodes && (
          <div className="change-episodes">
            <span>Chọn tập</span>
            <div>
              {Array.from({ length: picked.episodes }, (_, i) => i + 1).map((n) => (
                <button key={n} className={n === episode ? 'active' : ''} aria-pressed={n === episode} onClick={() => setEpisode(n)}>
                  {n}
                </button>
              ))}
            </div>
          </div>
        )}

        <div className="dialog-actions">
          <button className="btn secondary" onClick={onClose}>
            Huỷ
          </button>
          <button className="btn primary" disabled={!picked || (picked.id === currentId && picked.type === 'MOVIE')} onClick={() => setConfirming(true)}>
            Xác nhận đổi phim
          </button>
        </div>
      </div>
    </Modal>
  )
}
