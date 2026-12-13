import { useEffect } from 'react'
import { Link, useParams } from 'react-router-dom'
import { ApiError, errorMessage } from '../../../shared/lib/apiError'
import { useAsync } from '../../../shared/lib/useAsync'
import { Icon } from '../../../shared/ui/Icon'
import { browseMovies, getMovieCached } from '../api/catalogApi'
import { browseHref } from '../lib/browse/browseFilters'
import { MovieRow } from '../components/MovieRow'
import { MovieTags } from '../components/MovieTags'
import { genreSlug } from '../lib/browse/filters'
import { differentTitle } from '../lib/movie/movieLabels'
import { togetherPath, watchPath } from '../lib/movie/moviePaths'
import { useSavedProgress } from '../../progress'
import type { MovieDetail, MovieSummary } from '../api/types'
import '../catalog.css'

const RELATED_SIZE = 15

// Other movies of the first genre that the filters know, without the movie being shown.
function RelatedRow({ movie, genre }: { movie: MovieDetail; genre: string }) {
  const state = useAsync(
    async (signal) =>
      (await browseMovies({ genre }, { size: RELATED_SIZE }, signal)).items.filter(
        (item: MovieSummary) => item.movieId !== movie.movieId,
      ),
    `related:${movie.providerKey}/${movie.movieId}/${genre}`,
  )
  return <MovieRow title="Phim cùng thể loại" seeAllTo={browseHref({ genre })} state={state} onRetry={state.reload} />
}

function DetailSkeleton() {
  return (
    <section className="detail-hero" aria-hidden="true">
      <div className="detail-inner page-width">
        <span className="skeleton detail-poster-skeleton" />
        <div className="detail-copy">
          <span className="skeleton hero-skeleton-title" />
          <span className="skeleton hero-skeleton-line" />
          <span className="skeleton hero-skeleton-line short" />
        </div>
      </div>
    </section>
  )
}

export function DetailPage() {
  const { providerKey = '', movieId = '' } = useParams()
  const detail = useAsync(() => getMovieCached(providerKey, movieId), `detail:${providerKey}/${movieId}`)
  const title = detail.status === 'ready' ? detail.data.title : null
  // Continue watching: where the signed-in user stopped (null for a guest, or when they have not started the movie).
  const saved = useSavedProgress(providerKey, movieId)
  const stopped = saved.status === 'ready' ? saved.data : null

  useEffect(() => {
    if (!title) return
    document.title = `${title} - CineTogether`
    return () => {
      document.title = 'CineTogether'
    }
  }, [title])

  if (detail.status === 'loading') return <DetailSkeleton />

  if (detail.status === 'error') {
    const notFound = detail.error instanceof ApiError && detail.error.status === 404
    return (
      <section className="status-page page-width" role="alert">
        <Icon name="alert" size={26} />
        <h1>{notFound ? 'Không tìm thấy phim' : 'Không tải được phim'}</h1>
        <p>{notFound ? 'Phim này không tồn tại hoặc đã được gỡ.' : errorMessage(detail.error)}</p>
        {notFound ? (
          <Link className="btn primary" to="/">
            Về trang chủ
          </Link>
        ) : (
          <button className="btn primary" onClick={detail.reload}>
            Thử lại
          </button>
        )}
      </section>
    )
  }

  const movie = detail.data
  const background = movie.backdropUrl ?? movie.posterUrl
  const genres = movie.genres ?? []
  const firstEpisode = movie.episodes[0]
  // The episode to go on with: the saved one, if the movie still has it.
  const resumeEpisode = stopped ? movie.episodes.find((episode) => episode.episodeId === stopped.episodeId) : undefined
  const related = genres.map(genreSlug).find((slug): slug is string => slug !== undefined)

  return (
    <>
      <section className="detail-hero">
        {background && <img className="hero-backdrop" src={background} alt="" />}
        <div className="hero-scrim" />
        <div className="detail-inner page-width">
          {movie.posterUrl && <img className="detail-poster" src={movie.posterUrl} alt={movie.title} />}
          <div className="detail-copy">
            <h1>{movie.title}</h1>
            {differentTitle(movie) && <p className="hero-original">{movie.originalTitle}</p>}
            <p className="hero-meta">
              {movie.releaseYear ? <span>{movie.releaseYear}</span> : null}
              {movie.duration && <span>{movie.duration}</span>}
            </p>
            <MovieTags
              className="hero-tags"
              quality={movie.quality}
              language={movie.language}
              progress={movie.progress}
              type={movie.type}
            />
            {genres.length > 0 && (
              <ul className="hero-genres">
                {genres.map((genre) => {
                  const slug = genreSlug(genre)
                  return (
                    <li key={genre}>{slug ? <Link to={browseHref({ genre: slug })}>{genre}</Link> : genre}</li>
                  )
                })}
              </ul>
            )}
            {movie.synopsis && <p className="detail-synopsis">{movie.synopsis}</p>}
            {!!(movie.actors?.length || movie.directors?.length) && (
              <dl className="detail-people">
                {movie.directors?.length ? (
                  <>
                    <dt>Đạo diễn</dt>
                    <dd>{movie.directors.join(', ')}</dd>
                  </>
                ) : null}
                {movie.actors?.length ? (
                  <>
                    <dt>Diễn viên</dt>
                    <dd>{movie.actors.join(', ')}</dd>
                  </>
                ) : null}
              </dl>
            )}
            <div className="hero-actions">
              {firstEpisode ? (
                <Link className="btn primary large" to={watchPath(movie, (resumeEpisode ?? firstEpisode).episodeId)}>
                  <Icon name="play" size={16} />{' '}
                  {resumeEpisode ? (movie.episodes.length > 1 ? `Xem tiếp · ${resumeEpisode.title}` : 'Xem tiếp') : 'Xem ngay'}
                </Link>
              ) : (
                <button className="btn primary large" disabled>
                  Chưa có tập phim
                </button>
              )}
              <Link className="btn glass large" to={togetherPath({ providerKey, movieId })}>
                <Icon name="people" size={17} /> Xem cùng
              </Link>
            </div>
          </div>
        </div>
      </section>

      {movie.episodes.length > 1 && (
        <section className="episodes page-width" aria-labelledby="episodes-title">
          <div className="row-heading">
            <h2 id="episodes-title">Danh sách tập</h2>
            <span className="episodes-count">{movie.episodes.length} tập</span>
          </div>
          <div className="episode-grid">
            {movie.episodes.map((episode) => (
              <Link key={episode.episodeId} to={watchPath(movie, episode.episodeId)}>
                {episode.title}
              </Link>
            ))}
          </div>
        </section>
      )}

      {related && <RelatedRow movie={movie} genre={related} />}
    </>
  )
}

