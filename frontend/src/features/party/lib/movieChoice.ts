import type { Selection } from '../api/types'

// A movie (and the episode) somebody picked for a room, with what is needed to show it.
export type PickedMovie = { selection: Selection; title: string; posterUrl: string | null; episodeLabel: string | null }

// "Tập 3", or nothing for a single movie.
export function episodeLabel(episodeTitle: string | undefined, several: boolean): string | null {
  return several && episodeTitle ? episodeTitle : null
}

// Reads ?newRoom=provider~movie, which the movie pages put on the link of "Xem cùng" (catalog's togetherPath).
export function parseNewRoom(value: string | null): { providerKey: string; movieId: string } | null {
  if (!value) return null
  const [providerKey, movieId] = value.split('~')
  return providerKey && movieId ? { providerKey, movieId } : null
}
