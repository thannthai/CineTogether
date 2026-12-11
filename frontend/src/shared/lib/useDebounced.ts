import { useEffect, useState } from 'react'

// The value, but only once it has stopped changing for `delayMs` (a search box should not ask the server on every key).
export function useDebounced<T>(value: T, delayMs: number): T {
  const [settled, setSettled] = useState(value)
  useEffect(() => {
    const timer = window.setTimeout(() => setSettled(value), delayMs)
    return () => window.clearTimeout(timer)
  }, [value, delayMs])
  return settled
}
