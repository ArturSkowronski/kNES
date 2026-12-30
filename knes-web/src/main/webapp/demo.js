// The recording of Claude making something: what it wrote and did, sped up, next to the finished
// program at normal speed. media/thanks.json is that session, media/thanks.mp4 the program.

const still = matchMedia('(prefers-reduced-motion: reduce)')

/** Plays a film while it can be seen, and leaves it to the visitor if they prefer no motion. */
export function playInView(video) {
  if (still.matches) {
    video.controls = true
    return
  }
  new IntersectionObserver(([entry]) => {
    if (entry.isIntersecting) video.play().catch(() => { video.controls = true })
    else video.pause()
  }, { threshold: 0.35 }).observe(video)
}

export async function createDemo(root, { read }) {
  const $ = (selector) => root.querySelector(selector)
  const video = $('video')
  const log = $('.log')
  const { events, minutes, times, live } = await (await fetch(new URL('media/thanks.json', import.meta.url))).json()

  const lines = events.map(({ kind, text }) => {
    const line = document.createElement('p')
    line.className = kind
    line.textContent = text
    return line
  })
  log.replaceChildren(...lines)
  $('.facts').textContent = `A real session. It took ${minutes}. Claude works ${times} times faster here. Mario shows the result at normal speed.`

  let count = -1
  function show(all) {
    const now = all ? Infinity : video.currentTime
    const next = events.filter(({ at }) => at <= now).length
    $('.speed').textContent = now < live ? `${times}× speed` : ''
    if (next === count) return
    count = next
    lines.forEach((line, i) => { line.hidden = i >= next })
    log.scrollTop = log.scrollHeight
  }

  function tick() {
    show(false)
    if (!video.paused && !video.ended) requestAnimationFrame(tick)
  }
  video.addEventListener('play', tick)
  video.addEventListener('seeked', () => show(false))
  show(still.matches)
  playInView(video)

  $('.replay').addEventListener('click', () => {
    video.currentTime = 0
    video.play()
  })
  $('.code-of').addEventListener('click', async () => read(await (await fetch(new URL('media/thanks.asm', import.meta.url))).text()))
}
