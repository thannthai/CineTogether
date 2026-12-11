// How a Watch Party room drives the player (docs/design/watch-party.md §6). The room owns the shared state; the player only shows it and
// reports what the Host does. The player is otherwise the one of Watch Alone.

/** What the room may do to the video: read where it is, and move it. */
export type PlayerApi = {
  currentMs: () => number
  paused: () => boolean
  // The stream has loaded enough to be moved.
  ready: () => boolean
  // It cannot play ahead right now (still loading, or buffering).
  stalled: () => boolean
  play: () => Promise<void>
  pause: () => void
  // Play with the sound off, which a browser always allows; used when it refuses to play with sound before the first click.
  playMuted: () => Promise<void>
  // True while the sound is off only because of playMuted (the viewer did not choose it).
  autoMuted: () => boolean
  // Gives the sound back the way the viewer had it.
  unmute: () => void
  seekMs: (ms: number) => void
}

export type RoomCommand = { action: 'PLAY' | 'PAUSE' | 'SEEK'; positionMs: number }

export type RoomControl = {
  // Only the Host may play, pause or seek; everybody keeps their own volume, full screen and picture in picture.
  canControl: boolean
  // The Host did something with the controls. The video has already moved (so it feels immediate); the room then confirms it.
  onCommand: (command: RoomCommand) => void
  // Given the player's API while it is on screen, and null when it goes.
  onApi: (api: PlayerApi | null) => void
}
