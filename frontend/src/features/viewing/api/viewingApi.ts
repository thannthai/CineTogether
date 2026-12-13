import { apiGet, apiPostAuth } from '../../../shared/lib/api'
import type { ViewingBody } from '../lib/playClock'

// A movie of the most watched: how many people have seen it, and what is needed to show it (docs/design/api.md §2.6).
export type TrendingMovie = {
  providerKey: string
  movieId: string
  title: string
  originalTitle: string | null
  posterUrl: string | null
  // Null for a movie that was last watched before the year and the type were kept.
  releaseYear: number | null
  type: 'MOVIE' | 'SERIES' | null
  viewers: number
}

export const listTrending = async (limit: number, signal?: AbortSignal) =>
  (await apiGet<{ items: TrendingMovie[] }>('/trending', { limit }, signal)).items

// Needs a signed-in user. `keepalive` lets the request finish after the page has gone.
export const sendViewing = (body: ViewingBody, keepalive = false) => apiPostAuth<void>('/me/viewing', body, undefined, keepalive)
