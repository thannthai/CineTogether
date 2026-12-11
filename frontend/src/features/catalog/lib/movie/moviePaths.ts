import type { MovieType } from '../../api/types'

type MovieRef = { providerKey: string; movieId: string }

export const moviePath = ({ providerKey, movieId }: MovieRef) =>
  `/movies/${encodeURIComponent(providerKey)}/${encodeURIComponent(movieId)}`

export const watchPath = (movie: MovieRef, episodeId?: string) =>
  `${moviePath(movie)}/watch${episodeId ? `?episode=${encodeURIComponent(episodeId)}` : ''}`

export const typeLabel = (type: MovieType) => (type === 'SERIES' ? 'Phim bộ' : 'Phim lẻ')

// "Xem cùng": the Watch Together page, which opens the room creation with this movie chosen (the format is read by party's parseNewRoom).
export const togetherPath = ({ providerKey, movieId }: MovieRef) => `/together?newRoom=${encodeURIComponent(`${providerKey}~${movieId}`)}`
