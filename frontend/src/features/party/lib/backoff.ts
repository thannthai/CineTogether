const STEPS_MS = [1000, 2000, 4000, 8000, 15000]

// How long to wait before reconnect number `attempt` (0 is the first): 1, 2, 4, 8, then 15 seconds, spread by up to a quarter so
// many clients that lost the server together do not all return in the same instant. `random` is a number from 0 to 1.
export function backoffDelay(attempt: number, random: number): number {
  const base = STEPS_MS[Math.min(Math.max(0, attempt), STEPS_MS.length - 1)]
  return Math.round(base * (1 + 0.25 * random))
}
