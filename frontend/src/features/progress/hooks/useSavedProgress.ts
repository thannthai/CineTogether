import { useAsync, type AsyncState } from '../../../shared/lib/useAsync'
import { useAuth } from '../../auth'
import { getProgress, type SavedProgress } from '../api/progressApi'

// Where the signed-in user stopped in one movie: null when they have not started it, and for a guest. `refreshKey` loads it again when it
// changes (the episode the page is on).
export function useSavedProgress(providerKey: string, movieId: string, refreshKey = ''): AsyncState<SavedProgress | null> & { reload: () => void } {
  const { status } = useAuth()
  return useAsync(
    (signal) => (status === 'signedIn' ? getProgress(providerKey, movieId, signal) : Promise.resolve(null)),
    `progress:${status}:${providerKey}/${movieId}:${refreshKey}`,
  )
}
