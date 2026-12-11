import { useEffect, useEffectEvent, useState } from 'react'
import { errorMessage } from '../../../shared/lib/apiError'
import { useAsync } from '../../../shared/lib/useAsync'
import { useDebounced } from '../../../shared/lib/useDebounced'
import { Icon } from '../../../shared/ui/Icon'
import { browseMovies, getMovieCached, type MovieSummary } from '../../catalog'
import { episodeLabel, type PickedMovie } from '../lib/movieChoice'

type Props = {
  // The movie that is already chosen (for example from the movie page), so the picker starts on it.
  initial?: Ref | null
  // Called with the pick, or null while nothing complete is picked.
  onChange: (picked: PickedMovie | null) => void
}

type Ref = { providerKey: string; movieId: string }

// What both views share: the movie that is picked, its details (the episodes), and the report of the complete pick to the caller.
function useMoviePick(initial: Ref | null, onChange: (picked: PickedMovie | null) => void) {
  const [picked, setPicked] = useState<Ref | null>(initial)
  const [summary, setSummary] = useState<MovieSummary | null>(null)
  const [episodeId, setEpisodeId] = useState<string | null>(null)

  const detail = useAsync(
    () => (picked ? getMovieCached(picked.providerKey, picked.movieId) : Promise.resolve(null)),
    `picker-detail:${picked?.providerKey}/${picked?.movieId}`,
  )
  const movie = picked && detail.status === 'ready' ? detail.data : null
  const episodes = movie?.episodes ?? []
  const chosenId = episodeId && episodes.some((e) => e.episodeId === episodeId) ? episodeId : (episodes[0]?.episodeId ?? null)
  const several = episodes.length > 1
  const chosenTitle = episodes.find((e) => e.episodeId === chosenId)?.title

  const report = useEffectEvent(onChange)
  useEffect(() => {
    if (!movie || !chosenId) {
      report(null)
      return
    }
    report({
      selection: { providerKey: movie.providerKey, movieId: movie.movieId, episodeId: chosenId },
      title: movie.title,
      posterUrl: movie.posterUrl ?? summary?.posterUrl ?? null,
      episodeLabel: episodeLabel(chosenTitle, several),
    })
  }, [movie, chosenId, chosenTitle, several, summary])

  return {
    picked,
    movie,
    detail,
    episodes,
    chosenId,
    several,
    pick: (item: MovieSummary) => {
      setPicked({ providerKey: item.providerKey, movieId: item.movieId })
      setSummary(item)
      setEpisodeId(null)
    },
    clear: () => {
      setPicked(null)
      setSummary(null)
      setEpisodeId(null)
    },
    chooseEpisode: setEpisodeId,
  }
}

type Pick = ReturnType<typeof useMoviePick>

function EpisodeChips({ pick }: { pick: Pick }) {
  if (!pick.several) return null
  return (
    <div className="change-episodes">
      <span>Chọn tập</span>
      <div>
        {pick.episodes.map((episode) => (
          <button
            key={episode.episodeId}
            className={episode.episodeId === pick.chosenId ? 'active' : ''}
            aria-pressed={episode.episodeId === pick.chosenId}
            onClick={() => pick.chooseEpisode(episode.episodeId)}
          >
            {episode.title.replace(/^Tập\s*/i, '')}
          </button>
        ))}
      </div>
    </div>
  )
}

const meta = (item: MovieSummary) => [item.releaseYear, item.type === 'MOVIE' ? 'Phim lẻ' : 'Phim bộ'].filter(Boolean).join(' · ')

// A search box; the results are a short list under it while typing, and the pick becomes a small card. Nothing is listed until the user types.
export function MoviePicker({ initial = null, onChange }: Props) {
  const pick = useMoviePick(initial, onChange)
  const [query, setQuery] = useState('')
  const search = useDebounced(query.trim(), 300)
  // With nothing typed the list shows what was updated lately, so there is something to look at.
  const results = useAsync((signal) => browseMovies(search ? { q: search } : {}, { size: 10 }, signal), `picker-search:${search}`)

  if (pick.picked) {
    return (
      <div className="picker-chosen">
        <div className="picker-card">
          {pick.movie?.posterUrl && <img src={pick.movie.posterUrl} alt="" />}
          <div>
            <strong>{pick.movie?.title ?? (pick.detail.status === 'error' ? 'Không tải được phim' : 'Đang tải…')}</strong>
            {pick.movie && <span>{[pick.movie.releaseYear, pick.movie.type === 'MOVIE' ? 'Phim lẻ' : 'Phim bộ'].filter(Boolean).join(' · ')}</span>}
          </div>
          <button className="icon-btn" aria-label="Bỏ chọn phim" onClick={pick.clear}>
            <Icon name="close" size={16} />
          </button>
        </div>
        {pick.detail.status === 'error' && (
          <p className="change-empty" role="alert">
            {errorMessage(pick.detail.error)}
          </p>
        )}
        <EpisodeChips pick={pick} />
      </div>
    )
  }

  return (
    <div className="picker-search">
      <label className="change-search">
        <Icon name="search" size={18} />
        <input value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Tìm phim để cùng xem…" aria-label="Tìm phim" autoFocus />
      </label>
      {!search && <p className="picker-hint">Vừa cập nhật</p>}
      {results.status === 'loading' && <p className="change-empty">{search ? 'Đang tìm…' : 'Đang tải…'}</p>}
      {results.status === 'error' && (
        <p className="change-empty" role="alert">
          {errorMessage(results.error)}{' '}
          <button className="chip-btn" onClick={results.reload}>
            Thử lại
          </button>
        </p>
      )}
      {results.status === 'ready' && (
        results.data.items.length === 0 ? (
          <p className="change-empty">Không tìm thấy phim nào.</p>
        ) : (
          <ul className="picker-list">
            {results.data.items.map((item) => (
              <li key={`${item.providerKey}/${item.movieId}`}>
                <button onClick={() => pick.pick(item)}>
                  <span className="picker-thumb">{item.posterUrl ? <img src={item.posterUrl} alt="" loading="lazy" /> : item.title.charAt(0)}</span>
                  <span className="picker-text">
                    <strong>{item.title}</strong>
                    <span>{meta(item)}</span>
                  </span>
                </button>
              </li>
            ))}
          </ul>
        )
      )}
    </div>
  )
}

