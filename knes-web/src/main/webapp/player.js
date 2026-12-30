// The console's surroundings: the clock, the canvas, the sound card and the pads.
// The console itself is knes.js, compiled from the Kotlin sources.

import * as knes from './knes.js'

const WIDTH = 256
const HEIGHT = 240
const FRAME_MS = 1000 / 60.0988 // an NTSC console is slightly faster than 60 Hz
const HURRY_MS = 12 // how much of a screen's frame fast forward may take, so that the page still answers
const MAX_ROM_BYTES = 8 * 1024 * 1024
const DEMO = new URL('roms/demo.nes', import.meta.url).href

// Bit numbers are InputHandler.KEY_* in the emulator.
const A = 1 << 0, B = 1 << 1, START = 1 << 2, SELECT = 1 << 3
const UP = 1 << 4, DOWN = 1 << 5, LEFT = 1 << 6, RIGHT = 1 << 7

const KEYS = {
  KeyZ: A, KeyX: B, Enter: START, Space: SELECT,
  ArrowUp: UP, ArrowDown: DOWN, ArrowLeft: LEFT, ArrowRight: RIGHT,
}

// The browser's "standard" gamepad: the lower and right buttons are A, the left and upper B.
const GAMEPAD = [[0, A], [1, A], [2, B], [3, B], [8, SELECT], [9, START],
  [12, UP], [13, DOWN], [14, LEFT], [15, RIGHT]]

const MARKUP = `
  <div class="screen">
    <canvas width="${WIDTH}" height="${HEIGHT}" tabindex="-1" aria-label="Game screen"></canvas>
    <div class="start">
      <div class="bring" hidden>
        <label class="button primary">Open your ROM<input type="file" accept=".nes"></label>
        <p>Use your own, legally obtained copy of Super Mario Bros. (an <b>.nes</b> file). Your file stays in this browser.</p>
      </div>
      <button type="button" disabled>Play</button>
    </div>
    <p class="message" role="status" hidden></p>
  </div>
  <div class="dpad" aria-hidden="true"><i></i><i></i></div>
  <div class="pad" aria-hidden="true">
    <span data-bits="${SELECT}">Select</span><span data-bits="${START}">Start</span>
    <b data-bits="${B}">B</b><b data-bits="${A}">A</b>
  </div>
  <div class="bar">
    <label class="button">Open ROM<input type="file" accept=".nes"></label>
    <button type="button" data-do="pause">Play</button>
    <button type="button" data-do="reset">Reset</button>
    <button type="button" data-do="mute">Mute</button>
    <button type="button" data-do="fullscreen">Fullscreen</button>
    <span class="holder">Claude has the controls. Press Play to take them.</span>
  </div>`

/** The game of ours that hack.js is about. */
export const HACK = new URL('roms/hack.nes', import.meta.url).href

/** The cartridge the page's address asks for, `?rom=<URL>`, or one of ours. */
export function requestedRom(ours = DEMO) {
  const asked = new URLSearchParams(location.search).get('rom')
  return asked ? new URL(asked, location.href).href : ours
}

/**
 * Builds a player inside `root`, a `<div class="knes">`, and puts the cartridge at `romUrl` in.
 * Returns what the menu in ace.js needs of it.
 *
 * `inserted` is called with every cartridge: the name of the visitor's file, or its address.
 * `started` is called when the console runs, `crashed` when the game broke. `bring` and `ours`
 * are what the screen says about the visitor's cartridge and about one of ours.
 */
export function createPlayer(root, romUrl, { inserted = () => {}, started = () => {}, crashed = () => {}, bring = '', ours = 'No ROM? Play a test game' } = {}) {
  root.innerHTML = MARKUP
  const $ = (selector) => root.querySelector(selector)
  const canvas = $('canvas')
  const overlay = $('.start')
  const startButton = $('.start > button')
  const romInput = $('.bar input')
  const context = canvas.getContext('2d', { alpha: false })

  let rom = null // the cartridge's bytes, kept for Reset
  let running = false
  let next = 0 // the animation frame asked for
  let last = null // when the previous tick was
  let owed = 0 // milliseconds of console time still to run
  let loading = 0 // which load is the latest
  let cover = null // a picture over the screen
  let turn = 0 // which call of `advance` the console belongs to
  let isDemo = [DEMO, HACK].includes(romUrl) // people come for their own game, so ask for that first
  let own = null // the visitor's cartridge: its bytes and its name
  let typed = [] // buttons to press for the visitor, one entry a frame

  const sound = createSound()
  const held = { keys: 0, touch: 0 }
  if (bring) $('.bring p').textContent = bring

  // ---- Cartridges

  function insert(bytes) {
    let ok = false
    try {
      ok = knes.loadRom(new Int8Array(bytes))
    } catch (e) {
      console.error(e)
    }
    if (!ok) {
      stop()
      rom = null
      startButton.disabled = true
      say('This is not a NES cartridge. kNES needs an .nes file, not a .zip.')
      return false
    }
    rom = bytes
    owed = 0
    typed = []
    startButton.disabled = false
    $('.bring').hidden = !isDemo
    startButton.textContent = isDemo ? ours : 'Play'
    startButton.classList.toggle('primary', !isDemo)
    say(knes.isMapperSupported() ? '' :
      `This game's board (mapper ${knes.mapper()}) is not supported yet, so it will probably not work.`)
    return true
  }

  async function openUrl(url) {
    const mine = ++loading
    try {
      if (!/^https?:$/.test(new URL(url).protocol)) throw new Error('only http and https addresses work')
      const response = await fetch(url)
      if (!response.ok) throw new Error(`the server answered ${response.status}`)
      const bytes = await response.arrayBuffer()
      if (mine !== loading) return
      isDemo = [DEMO, HACK].includes(url)
      if (!insert(bytes)) return
      if (url === HACK) preview()
      inserted(url)
    } catch (e) {
      console.error(e)
      if (mine !== loading) return
      say(e instanceof TypeError
        ? 'The ROM could not be fetched. If it is on another site, that site has to allow it (CORS).'
        : `The ROM could not be loaded: ${e.message}.`)
    }
  }

  async function openFile(file) {
    if (!file) return
    const mine = ++loading
    if (file.size > MAX_ROM_BYTES) return say('This file is too big to be a NES cartridge.')
    const bytes = await file.arrayBuffer()
    if (mine !== loading) return
    isDemo = false
    if (!insert(bytes)) return
    own = { bytes, name: file.name }
    inserted(file.name)
    start()
  }

  /** Something to see behind the button. */
  function preview() {
    for (let i = 0; i < 20; i++) knes.runFrame()
    knes.takeAudio()
    draw(context)
  }

  // ---- Running

  function start() {
    if (!rom || running) return
    release()
    running = true
    last = null
    sound.resume()
    overlay.hidden = true
    $('.bring').hidden = true // asked once is enough
    startButton.textContent = 'Play'
    startButton.classList.add('primary')
    label('pause', 'Pause')
    canvas.focus({ preventScroll: true })
    next = requestAnimationFrame(tick)
    started()
  }

  /** Powers the console on again. False when there is no cartridge in it. */
  function restart() {
    if (!rom || !insert(rom)) return false
    stop() // so that it starts as if for the first time
    start()
    return true
  }

  function stop() {
    release()
    running = false
    cancelAnimationFrame(next)
    held.keys = held.touch = 0
    overlay.hidden = false
    label('pause', 'Play')
  }

  function release() {
    turn++
    cover?.remove()
    root.classList.remove('held')
  }

  /**
   * Runs the console for somebody who thinks between the presses: up to `frames` frames with
   * `buttons` down, or until `until` is true, and then it stands still. As fast as it goes if
   * `hurry`, or if nobody can see it. Returns "", or why it ended early: "crashed", or "taken"
   * when the player started the game again or somebody else called this.
   */
  async function advance({ frames, buttons = 0, second = 0, until = () => false, hurry = false }) {
    if (!rom) return 'crashed'
    stop()
    const mine = turn
    overlay.hidden = true
    root.classList.add('held')
    knes.setButtons(0, buttons)
    knes.setSecondPadConnected(second > 0)
    knes.setButtons(1, second)
    const since = performance.now()
    let done = 0
    let ended = ''
    try {
      while (done < frames && !ended) {
        const stopAt = performance.now() + HURRY_MS
        let finished = false
        do {
          if (!knes.runFrame()) ended = 'crashed'
          const samples = knes.takeAudio()
          if (!hurry) sound.play(samples)
          done++
          finished = until()
        } while (!finished && !ended && done < frames && (hurry || document.hidden) && performance.now() < stopAt)
        draw(context)
        if (finished) break
        do {
          await nextFrame()
          if (turn !== mine) return 'taken'
        } while (!hurry && !document.hidden && performance.now() - since < done * FRAME_MS - 4)
      }
    } catch (e) {
      console.error(e)
      ended = 'crashed'
    }
    knes.setButtons(0, 0)
    knes.setButtons(1, 0)
    return ended
  }

  function tick(now) {
    next = requestAnimationFrame(tick)

    let elapsed = last === null ? FRAME_MS : now - last
    last = now
    // On a 60 Hz screen show every frame once, rather than drop or repeat one now and
    // then; the sound makes up the difference. After a pause do not try to catch up.
    if (Math.abs(elapsed - FRAME_MS) < 1) elapsed = FRAME_MS
    owed = Math.min(owed + elapsed, 4 * FRAME_MS)
    if (owed < FRAME_MS) return

    const pads = readGamepads()
    const first = held.keys | held.touch | (pads[0] ?? 0)
    knes.setSecondPadConnected(pads.length > 1)
    knes.setButtons(1, pads[1] ?? 0)

    const until = performance.now() + HURRY_MS
    try {
      while (owed >= FRAME_MS || knes.isHurrying() && performance.now() < until) {
        owed = Math.max(0, owed - FRAME_MS)
        knes.setButtons(0, typed.shift() ?? first)
        if (!knes.runFrame()) throw new Error('the CPU stopped on an invalid instruction')
        sound.play(knes.takeAudio())
      }
    } catch (e) {
      console.error(e)
      stop()
      say('The game crashed. Press Reset.')
      crashed()
    }
    draw(context)
  }

  // ---- Keys, touch and buttons

  function onKey(event) {
    const bit = KEYS[event.code]
    if (!bit || event.ctrlKey || event.metaKey || event.altKey) return
    if (event.type === 'keyup') {
      held.keys &= ~bit
      return
    }
    // Leave Enter and Space to a focused button, and everything to a text field.
    if (!running || event.target.closest?.('button, a, input, textarea, select, summary')) return
    held.keys |= bit
    event.preventDefault()
  }

  const actions = {
    pause: () => running ? stop() : start(),
    reset: restart,
    mute: () => label('mute', sound.toggle() ? 'Unmute' : 'Mute'),
    fullscreen: () => document.fullscreenElement ? document.exitFullscreen() : root.requestFullscreen(),
  }

  function label(action, text) {
    $(`[data-do=${action}]`).textContent = text
  }

  function say(text) {
    const message = $('.message')
    message.textContent = text
    message.hidden = !text
  }

  addEventListener('keydown', onKey)
  addEventListener('keyup', onKey)
  addEventListener('blur', () => { held.keys = 0 })
  document.addEventListener('visibilitychange', () => {
    held.keys = held.touch = 0
    last = null
  })
  startButton.addEventListener('click', start)
  $('.bar').addEventListener('click', (event) => {
    const action = event.target.dataset.do
    if (!action) return
    Promise.resolve(actions[action]()).catch(console.error)
    if (running) canvas.focus({ preventScroll: true })
  })
  for (const input of [romInput, $('.bring input')]) {
    input.addEventListener('change', () => {
      openFile(input.files[0])
      input.value = '' // so that the same file can be chosen again
    })
  }
  root.addEventListener('dragover', (event) => event.preventDefault())
  root.addEventListener('drop', (event) => {
    event.preventDefault()
    openFile(event.dataTransfer.files[0])
  })
  $('[data-do=fullscreen]').hidden = !document.fullscreenEnabled
  touchPad($('.dpad'), $('.pad'), (bits) => { held.touch = bits })

  openUrl(romUrl)

  return {
    restart,
    start,
    advance,
    /** Powers the console on again and leaves it standing. False when there is no cartridge in it. */
    power: () => !!rom && insert(rom),
    /** Puts `picture` over the screen until the console runs again. */
    cover(picture) {
      stop()
      cover = picture
      $('.screen').append(picture)
      overlay.hidden = true
      root.classList.add('held')
    },
    chooseRom: () => romInput.click(),
    /** Puts the cartridge at this address in. */
    open(url) {
      stop()
      overlay.hidden = false
      return openUrl(url)
    },
    /** Puts the visitor's own cartridge in again and starts it. False if they have not brought one. */
    openOwn() {
      if (!own) return false
      loading++
      stop()
      isDemo = false
      if (!insert(own.bytes)) return false
      inserted(own.name)
      start()
      return true
    },
    /** Presses buttons for the visitor, one entry of `buttons` a frame, after what is still waiting. */
    press(buttons) { typed.push(...buttons) },
    get pressing() { return typed.length > 0 },
    get running() { return running },
    /** Gives the keys to the game, if it is running. */
    focus() {
      if (!running) return
      canvas.focus({ preventScroll: true })
      root.scrollIntoView({ block: 'nearest' })
    },
  }
}

/** The next chance to draw, or soon if the page is out of sight and there is none. */
const nextFrame = () => new Promise((resolve) => {
  requestAnimationFrame(resolve)
  setTimeout(resolve, 50)
})

function draw(context) {
  const pixels = knes.framePixels()
  const bytes = new Uint8ClampedArray(pixels.buffer, pixels.byteOffset, pixels.byteLength)
  context.putImageData(new ImageData(bytes, WIDTH, HEIGHT), 0, 0)
}

function createSound() {
  let audio = null
  let output = null
  let volume = null
  let muted = false

  async function open() {
    audio = new AudioContext({ latencyHint: 'interactive' })
    volume = new GainNode(audio, { gain: muted ? 0 : 1 })
    volume.connect(audio.destination)
    // Missing on a page that is neither https nor localhost; the game then plays silently.
    await audio.audioWorklet.addModule(new URL('audio-worklet.js', import.meta.url))
    output = new AudioWorkletNode(audio, 'knes-audio', {
      numberOfInputs: 0,
      outputChannelCount: [2],
      processorOptions: { sampleRate: knes.audioSampleRate() },
    })
    output.connect(volume)
  }

  return {
    /** Browsers only let sound start from a click or a key, so this is called from one. */
    resume() {
      if (!audio) open().catch((e) => console.warn('No sound:', e))
      audio?.resume().catch(() => {})
    },
    play(samples) {
      if (samples.length && output && audio.state === 'running') output.port.postMessage(samples, [samples.buffer])
    },
    toggle() {
      muted = !muted
      if (volume) volume.gain.value = muted ? 0 : 1
      return muted
    },
  }
}

/** What each connected gamepad holds down, in the order the browser lists them. */
function readGamepads() {
  let pads = []
  try {
    pads = [...navigator.getGamepads()].filter(Boolean)
  } catch {
    // An embedding page that does not allow gamepads.
  }
  return pads.map((pad) => {
    let bits = 0
    for (const [button, bit] of GAMEPAD) if (pad.buttons[button]?.pressed) bits |= bit
    const [x = 0, y = 0] = pad.axes
    if (x < -0.5) bits |= LEFT
    if (x > 0.5) bits |= RIGHT
    if (y < -0.5) bits |= UP
    if (y > 0.5) bits |= DOWN
    return bits
  })
}

/** On-screen controls. A thumb may slide across the cross, and several fingers may be down at once. */
function touchPad(cross, buttons, changed) {
  const fingers = new Map()
  const update = () => changed([...fingers.values()].reduce((all, bits) => all | bits, 0))

  function direction(event) {
    const box = cross.getBoundingClientRect()
    const x = (event.clientX - box.left) / box.width - 0.5
    const y = (event.clientY - box.top) / box.height - 0.5
    if (Math.hypot(x, y) < 0.12) return 0
    const sector = Math.round(Math.atan2(y, x) / (Math.PI / 4)) & 7
    return [RIGHT, RIGHT | DOWN, DOWN, DOWN | LEFT, LEFT, LEFT | UP, UP, UP | RIGHT][sector]
  }

  function on(element, bitsOf, slides) {
    element.addEventListener('pointerdown', (event) => {
      event.preventDefault()
      element.setPointerCapture(event.pointerId)
      fingers.set(event.pointerId, bitsOf(event))
      update()
    })
    if (slides) element.addEventListener('pointermove', (event) => {
      if (!fingers.has(event.pointerId)) return
      fingers.set(event.pointerId, bitsOf(event))
      update()
    })
    for (const end of ['pointerup', 'pointercancel', 'lostpointercapture']) {
      element.addEventListener(end, (event) => {
        fingers.delete(event.pointerId)
        update()
      })
    }
    element.addEventListener('contextmenu', (event) => event.preventDefault())
  }

  on(cross, direction, true)
  for (const button of buttons.children) on(button, () => Number(button.dataset.bits), false)
}
