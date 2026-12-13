import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useAsync } from '../../../shared/lib/useAsync'
import { useAuth } from '../../auth'
import { listProgress, clockLabel, progressPercent, removeProgress, type SavedProgress } from '../../progress'
import { watchPath } from '../lib/movie/moviePaths'

const ROW_SIZE = 12

const keyOf = (item: SavedProgress) => `${item.providerKey}/${item.movieId}`

// "Xem tiếp của bạn": the movies the signed-in user has started and not finished, most recent first. Each card goes on from where they
// stopped; the cross takes it off the list. Nothing is shown to a guest, while loading, when the list is empty, or when it cannot be loaded.
export function ContinueWatchingRow() {
  const { status } = useAuth()
  const list = useAsync((signal) => (status === 'signedIn' ? listProgress(ROW_SIZE, signal) : Promise.resolve([])), `continue:${status}`)
  const [removed, setRemoved] = useState<ReadonlySet<string>>(new Set())

  if (list.status !== 'ready') return null
  const items = list.data.filter((item) => !removed.has(keyOf(item)))
  if (items.length === 0) return null

  const remove = (item: SavedProgress) => {
    setRemoved((current) => new Set(current).add(keyOf(item)))
    // If the server could not remove it, it is back on the list rather than silently kept.
    removeProgress(item.providerKey, item.movieId).catch(() =>
      setRemoved((current) => {
        const next = new Set(current)
        next.delete(keyOf(item))
        return next
      }),
    )
  }

  return (
    <section className="movie-row continue-row page-width" aria-label="Xem tiếp của bạn">
      <div className="row-heading">
        <h2>Xem tiếp của bạn</h2>
      </div>
      <div className="row-scroller">
        {items.map((item) => (
          <div className="movie-card continue-card" key={keyOf(item)}>
            <Link className="continue-link" to={watchPath(item, item.episodeId)} draggable={false}>
              <div className="poster-wrap">
                {item.posterUrl ? (
                  <img src={item.posterUrl} alt="" loading="lazy" draggable={false} />
                ) : (
                  <div className="poster-fallback" aria-hidden="true">
                    {item.title.slice(0, 1)}
                  </div>
                )}
                <div
                  className="continue-bar"
                  role="progressbar"
                  aria-label="Đã xem"
                  aria-valuemin={0}
                  aria-valuemax={100}
                  aria-valuenow={progressPercent(item.positionMs, item.durationMs)}
                >
                  <span style={{ width: `${progressPercent(item.positionMs, item.durationMs)}%` }} />
                </div>
              </div>
              <p className="continue-meta">
                {item.episodeTitle ? <span>{item.episodeTitle}</span> : null}
                <span>
                  {clockLabel(item.positionMs)} / {clockLabel(item.durationMs)}
                </span>
              </p>
              <h3>{item.title}</h3>
              {item.originalTitle && item.originalTitle !== item.title && <p className="original-title">{item.originalTitle}</p>}
            </Link>
            <button
              className="continue-remove"
              type="button"
              aria-label={`Bỏ ${item.title} khỏi danh sách xem tiếp`}
              onClick={() => remove(item)}
            >
              ×
            </button>
          </div>
        ))}
      </div>
    </section>
  )
}
