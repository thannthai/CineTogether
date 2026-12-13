import type { BrowseFilters } from './browseFilters'
import { parseCountries } from './countrySelection'
import { COUNTRIES, GENRES, type FilterOption } from './filters'

export const LIST_NAMES = { CINEMA: 'Phim chiếu rạp', ANIME: 'Anime' } as const

const nameOf = (list: FilterOption[], slug: string) => list.find((o) => o.slug === slug)?.name ?? slug

// The heading of the browse page: it names the page and does not list the filters, which are shown as chips under it. A type or a list
// gives the name; without one, the genre, else the countries.
export function browseTitle({ type, list, genre, country, q }: BrowseFilters): string {
  if (q) return `Kết quả cho “${q}”`
  if (list) return LIST_NAMES[list]
  if (type) return type === 'MOVIE' ? 'Phim lẻ' : 'Phim bộ'
  if (genre) return nameOf(GENRES, genre)
  const countries = parseCountries(country)
  if (countries.length > 0) return countries.map((slug) => nameOf(COUNTRIES, slug)).join(', ')
  return 'Phim mới cập nhật'
}

// Each selected country counts, like the chips shown for the active filters.
// The list wins over the type in the API, so only one of them counts.
export const activeFilterCount = ({ type, list, genre, country, year }: BrowseFilters): number =>
  [list ?? type, genre, year].filter(Boolean).length + parseCountries(country).length

export type PageWindow = { items: (number | '…')[]; prev: number | null; next: number | null }

// The API only says whether a next page exists, so the window ends at the next page and never
// shows a last page number: up to two earlier pages, the current one, and the next if it exists.
export function pageWindow(current: number, hasNext: boolean): PageWindow {
  const start = Math.max(1, current - 2)
  const end = hasNext ? current + 1 : current
  const items: (number | '…')[] = []
  if (start > 1) {
    items.push(1)
    if (start > 2) items.push('…')
  }
  for (let page = start; page <= end; page++) items.push(page)
  return { items, prev: current > 1 ? current - 1 : null, next: hasNext ? current + 1 : null }
}
