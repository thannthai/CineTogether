import { useEffect, useRef, useState } from 'react'
import { Icon } from '../../../shared/ui/Icon'
import type { Episode } from '../../catalog'

type Props = { episodes: Episode[]; currentId: string | null; onPick: (episodeId: string) => void }

// The Host's way to change the episode of a series without leaving the room: previous, next, and a list of all of them.
export function EpisodePicker({ episodes, currentId, onPick }: Props) {
  const [open, setOpen] = useState(false)
  const box = useRef<HTMLDivElement>(null)
  const index = Math.max(0, episodes.findIndex((episode) => episode.episodeId === currentId))
  const previous = episodes[index - 1]
  const next = episodes[index + 1]

  useEffect(() => {
    if (!open) return
    const close = (event: PointerEvent) => {
      if (!box.current?.contains(event.target as Node)) setOpen(false)
    }
    document.addEventListener('pointerdown', close)
    return () => document.removeEventListener('pointerdown', close)
  }, [open])

  return (
    <div className="episode-picker" ref={box}>
      <button className="icon-btn" aria-label="Tập trước" disabled={!previous} onClick={() => previous && onPick(previous.episodeId)}>
        <span className="flip">
          <Icon name="chevron" size={16} />
        </span>
      </button>
      <button className="episode-current" aria-expanded={open} aria-haspopup="listbox" onClick={() => setOpen((value) => !value)}>
        {episodes[index]?.title ?? 'Chọn tập'}
      </button>
      <button className="icon-btn" aria-label="Tập tiếp theo" disabled={!next} onClick={() => next && onPick(next.episodeId)}>
        <Icon name="chevron" size={16} />
      </button>
      {open && (
        <div className="episode-pop" role="listbox" aria-label="Chọn tập">
          {episodes.map((episode) => (
            <button
              key={episode.episodeId}
              role="option"
              aria-selected={episode.episodeId === currentId}
              className={episode.episodeId === currentId ? 'active' : ''}
              onClick={() => {
                setOpen(false)
                if (episode.episodeId !== currentId) onPick(episode.episodeId)
              }}
            >
              {episode.title.replace(/^Tập\s*/i, '')}
            </button>
          ))}
        </div>
      )}
    </div>
  )
}
