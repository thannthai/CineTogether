import { useCallback, useEffect, useRef, useState } from 'react'
import { listPublicRooms } from '../api/roomsApi'
import type { PublicRoom } from '../api/types'

const PAGE_SIZE = 12
const REFRESH_MS = 15_000

type State = { status: 'loading' | 'ready' | 'error'; items: PublicRoom[]; page: number; hasNext: boolean; error: unknown; loadingMore: boolean }

// The public rooms, page by page. While only the first page is shown it is refreshed every 15 seconds without going back to "loading",
// because rooms fill and empty all the time.
export function usePublicRooms() {
  const [state, setState] = useState<State>({ status: 'loading', items: [], page: 0, hasNext: false, error: null, loadingMore: false })
  const page = useRef(0)

  const loadFirst = useCallback((signal: AbortSignal, quiet: boolean) => {
    if (!quiet) setState((s) => ({ ...s, status: 'loading' }))
    listPublicRooms(0, PAGE_SIZE, signal)
      .then((result) => {
        page.current = 0
        setState({ status: 'ready', items: result.items, page: 0, hasNext: result.hasNext, error: null, loadingMore: false })
      })
      .catch((error: unknown) => {
        if (signal.aborted) return
        // A refresh that fails leaves what is shown; only a first load shows the error.
        if (!quiet) setState((s) => ({ ...s, status: 'error', error }))
      })
  }, [])

  const controller = useRef<AbortController | null>(null)
  const reload = useCallback(() => {
    controller.current?.abort()
    controller.current = new AbortController()
    loadFirst(controller.current.signal, false)
  }, [loadFirst])

  useEffect(() => {
    reload()
    const timer = window.setInterval(() => {
      // Pages beyond the first would be thrown away by a refresh, so a person who looks further is left alone.
      if (page.current === 0 && !document.hidden) {
        controller.current?.abort()
        controller.current = new AbortController()
        loadFirst(controller.current.signal, true)
      }
    }, REFRESH_MS)
    return () => {
      window.clearInterval(timer)
      controller.current?.abort()
    }
  }, [reload, loadFirst])

  const loadMore = useCallback(() => {
    const next = page.current + 1
    setState((s) => ({ ...s, loadingMore: true }))
    listPublicRooms(next, PAGE_SIZE)
      .then((result) => {
        page.current = next
        setState((s) => {
          // A room can move between pages while the list changes: each room is shown once.
          const seen = new Set(s.items.map((room) => room.roomId))
          return { ...s, items: [...s.items, ...result.items.filter((room) => !seen.has(room.roomId))], page: next, hasNext: result.hasNext, loadingMore: false }
        })
      })
      .catch(() => setState((s) => ({ ...s, loadingMore: false })))
  }, [])

  return { ...state, reload, loadMore }
}
