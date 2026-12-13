import { apiDeleteAuth, apiGetAuth, apiPutAuth } from '../../../shared/lib/api'
import { ApiError } from '../../../shared/lib/apiError'
import type { SaveBody } from '../lib/progressMath'

// One movie the user has not finished, as in docs/design/api.md §2.5.
export type SavedProgress = {
  providerKey: string
  movieId: string
  episodeId: string
  episodeTitle: string | null
  positionMs: number
  durationMs: number
  title: string
  originalTitle: string | null
  posterUrl: string | null
  updatedAt: string
}

const path = (providerKey: string, movieId: string) => `/me/watch-progress/${encodeURIComponent(providerKey)}/${encodeURIComponent(movieId)}`

// `keepalive` lets the request finish after the page has gone.
export const saveProgress = (body: SaveBody, keepalive = false) =>
  apiPutAuth<{ outcome: 'SAVED' | 'IGNORED' | 'FINISHED' }>('/me/watch-progress', body, { keepalive })

export const listProgress = async (limit: number, signal?: AbortSignal) =>
  (await apiGetAuth<{ items: SavedProgress[] }>('/me/watch-progress', { limit }, signal)).items

// Null when the user has not started the movie (or has finished it).
export async function getProgress(providerKey: string, movieId: string, signal?: AbortSignal): Promise<SavedProgress | null> {
  try {
    return await apiGetAuth<SavedProgress>(path(providerKey, movieId), {}, signal)
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) return null
    throw error
  }
}

export const removeProgress = (providerKey: string, movieId: string) => apiDeleteAuth<void>(path(providerKey, movieId))
