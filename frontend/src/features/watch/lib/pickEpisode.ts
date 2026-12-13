import type { Episode } from '../../catalog'

// The episode asked for in the URL; else the one the user stopped at (continue watching), if the movie still has it; else the first.
export function pickEpisode(
  episodes: Episode[],
  wanted: string | null,
  saved?: string | null,
): { episode: Episode; index: number } | null {
  if (episodes.length === 0) return null
  const named = episodes.findIndex((episode) => episode.episodeId === wanted)
  const stopped = wanted ? -1 : episodes.findIndex((episode) => episode.episodeId === saved)
  const index = Math.max(0, named >= 0 ? named : stopped)
  return { episode: episodes[index], index }
}

// The episodes around the one at `index`; null where there is none (first and last episode).
export function neighbours(episodes: Episode[], index: number): { previous: Episode | null; next: Episode | null } {
  return { previous: episodes[index - 1] ?? null, next: episodes[index + 1] ?? null }
}
