import { useAsync } from '../../../shared/lib/useAsync'
import { Icon } from '../../../shared/ui/Icon'
import { listTrending, type TrendingMovie } from '../../viewing'
import type { MovieSummary } from '../api/types'
import { MovieCard } from './MovieCard'

const ROW_SIZE = 14

// The card of every other row, from what the list of the most watched knows of a movie. A movie last watched before the type was kept is
// shown as a movie: the type only decides the sticker of the episodes, and the card has none.
const asMovie = (movie: TrendingMovie): MovieSummary => ({
  providerKey: movie.providerKey,
  movieId: movie.movieId,
  title: movie.title,
  originalTitle: movie.originalTitle,
  posterUrl: movie.posterUrl,
  releaseYear: movie.releaseYear,
  type: movie.type ?? 'MOVIE',
})

// "Phim Đang Thịnh Hành": the movies seen by the most people on the site (every movie somebody has seen, the most seen first). The eye is the
// number of people. Nothing is shown while loading, when nobody has watched anything yet, or when it cannot be loaded.
export function TrendingRow() {
  const list = useAsync((signal) => listTrending(ROW_SIZE, signal), 'trending')
  if (list.status !== 'ready' || list.data.length === 0) return null

  return (
    <section className="movie-row trending-row page-width" aria-label="Phim đang thịnh hành">
      <div className="row-heading">
        <h2>Phim Đang Thịnh Hành</h2>
      </div>
      <div className="row-scroller">
        {list.data.map((movie) => (
          <MovieCard
            key={`${movie.providerKey}/${movie.movieId}`}
            movie={asMovie(movie)}
            badge={
              <span className="trending-views" title={`${movie.viewers} người đã xem`}>
                <Icon name="eye" size={13} /> {movie.viewers}
              </span>
            }
          />
        ))}
      </div>
    </section>
  )
}
