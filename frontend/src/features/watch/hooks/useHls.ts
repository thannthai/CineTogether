import { useEffect, useEffectEvent, useRef, type RefObject } from 'react'

type Handlers = { onFailure: () => void; onNative: () => void }

// Attaches an HLS stream to a <video> with hls.js, which is loaded only when a stream is opened.
// Browsers without Media Source Extensions (iPhone Safari) play the stream themselves: `onNative` tells the
// caller to show the browser's own controls.
// `startAt` (seconds) is where the stream starts: the place the user stopped at, kept for as long as this stream is attached.
export function useHls(video: RefObject<HTMLVideoElement | null>, url: string, { onFailure, onNative }: Handlers, startAt?: number) {
  const fail = useEffectEvent(onFailure)
  const showNative = useEffectEvent(onNative)
  const start = useRef(startAt)

  useEffect(() => {
    const element = video.current
    if (!element) return
    let cancelled = false
    let hls: { destroy: () => void } | undefined

    // hls.js first: recent Chrome says it can play HLS itself but often cannot.
    import('hls.js')
      .then(({ default: Hls }) => {
        if (cancelled) return
        if (!Hls.isSupported()) {
          if (element.canPlayType('application/vnd.apple.mpegurl')) {
            showNative()
            if (start.current) {
              const from = start.current
              element.addEventListener('loadedmetadata', () => (element.currentTime = from), { once: true })
            }
            element.src = url
          } else {
            fail()
          }
          return
        }
        // -1 is the library's own default: from the beginning (or the live edge).
        const player = new Hls({ startPosition: start.current ?? -1 })
        hls = player
        player.on(Hls.Events.ERROR, (_event, data) => {
          if (data.fatal) fail()
        })
        player.loadSource(url)
        player.attachMedia(element)
      })
      .catch(fail)

    return () => {
      cancelled = true
      hls?.destroy()
      element.removeAttribute('src')
      element.load()
    }
  }, [url, video])
}
