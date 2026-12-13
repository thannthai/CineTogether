import { useState } from 'react'
import { errorMessage } from '../../../shared/lib/apiError'
import { useAsync } from '../../../shared/lib/useAsync'
import { Icon } from '../../../shared/ui/Icon'
import { browseMovies, getHome } from '../api/catalogApi'
import { browseHref, type BrowseFilters } from '../lib/browse/browseFilters'
import { ContinueWatchingRow } from '../components/ContinueWatchingRow'
import { TrendingRow } from '../components/TrendingRow'
import { Hero, HeroSkeleton } from '../components/Hero'
import { InterestCards } from '../components/InterestCards'
import { MovieRow } from '../components/MovieRow'
import { pickKnown } from '../lib/home/familyPicks'
import '../catalog.css'

const ROW_SIZE = 14
// How many movies are read to pick a row from (the most the API gives in a page).
const CANDIDATES = 50

// "Xem tất cả" opens the whole list of this year: the filter of the year is the way to leave out the older movies the provider updated.
// The year is read at run time, so nothing has to change when a new year starts.
const currentYear = () => new Date().getFullYear()

// One independent row: a failure in one provider call never blanks the rest of the page.
function BrowseRow({ title, filters }: { title: string; filters: BrowseFilters }) {
  const [year] = useState(currentYear)
  const key = JSON.stringify(filters)
  const state = useAsync(
    async (signal) => (await browseMovies(filters, { size: ROW_SIZE }, signal)).items,
    `row:${key}`,
  )
  return <MovieRow title={title} seeAllTo={browseHref({ ...filters, year })} state={state} onRetry={state.reload} />
}

// A row of the best known movies of this year, one per show; when there are fewer than a full row, last year's fill the rest. The provider
// lists a genre by last update, so a larger page is read and picked from (lib/home/familyPicks). The year is read at run time, so nothing
// has to change when a new year starts.
function RecentRow({ title, filters }: { title: string; filters: BrowseFilters }) {
  const [year] = useState(currentYear)
  const state = useAsync(async (signal) => {
    const current = (await browseMovies({ ...filters, year }, { size: CANDIDATES }, signal)).items
    const enough = pickKnown(current, [], ROW_SIZE)
    if (enough.length >= ROW_SIZE) return enough
    const previous = (await browseMovies({ ...filters, year: year - 1 }, { size: CANDIDATES }, signal)).items
    return pickKnown(current, previous, ROW_SIZE)
  }, `recent:${year}:${JSON.stringify(filters)}`)
  return <MovieRow title={title} seeAllTo={browseHref({ ...filters, year })} state={state} onRetry={state.reload} />
}

export function HomePage() {
  const home = useAsync(getHome, 'home')
  const [year] = useState(currentYear)

  // This year's most viewed cinema films, picked by the backend. There is no row when the section is missing.
  const cinema = home.status === 'ready' ? home.data.sections.find((section) => section.key === 'cinema') : undefined

  return (
    <>
      {home.status === 'loading' && <HeroSkeleton />}
      {home.status === 'ready' && home.data.featured.length > 0 && <Hero featured={home.data.featured} />}
      {home.status === 'error' && (
        <section className="home-error page-width" role="alert">
          <Icon name="alert" size={22} />
          <p>{errorMessage(home.error)}</p>
          <button className="btn secondary" onClick={home.reload}>
            Thử lại
          </button>
        </section>
      )}

      <ContinueWatchingRow />
      <TrendingRow />
      <InterestCards />

      <BrowseRow title="Phim lẻ mới cập nhật" filters={{ type: 'MOVIE' }} />
      <BrowseRow title="Phim bộ mới cập nhật" filters={{ type: 'SERIES' }} />
      {cinema && (
        <MovieRow
          title={cinema.title}
          seeAllTo={browseHref({ list: 'CINEMA', year })}
          state={{ status: 'ready', data: cinema.items }}
          onRetry={home.reload}
        />
      )}
      <RecentRow title="Dành cho gia đình" filters={{ genre: 'gia-dinh' }} />
    </>
  )
}
