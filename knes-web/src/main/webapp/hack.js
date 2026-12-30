// The panel beside our own game that can be broken by hand (src/main/demo/hack.asm): what to
// type, where the letters go in the console's memory, and what they mean there.

import { hex, read } from './bytes.js'
import * as knes from './knes.js'
import { HACK } from './player.js'

export const LETTERS = '0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ'
export const FIRST = '6H6H6H6HA'
export const SPACE = 8 // letters
const LONGEST = 40
const DOUBLE = 6 // ASL, for a byte below $100

// Addresses in hack.asm.
export const AT = { gold: 0x10, heroes: 0x11, jump: 0x13, speed: 0x1c, mode: 0x25, pick: 0x26, length: 0x27, listens: 0x34, name: 0x300 }
const NAMES = { [AT.gold]: 'the gold', [AT.heroes]: 'the heroes', [AT.jump]: 'the jump', [AT.speed]: 'the speed' }
const GREETINGS = 4

const PAD = { A: 1 << 0, B: 1 << 1, Start: 1 << 2, Up: 1 << 4, Down: 1 << 5, Left: 1 << 6, Right: 1 << 7 }

const MARKUP = `
  <h2>Break this game</h2>
  <p>The game asks for a name. It has space for 8 letters, but it does not check. Type this name:</p>
  <p class="wish"></p>
  <div class="letters" role="group" aria-label="Letters"></div>
  <div class="row">
    <button class="delete" type="button">Delete</button>
    <button class="for-me" type="button">Type it for me</button>
    <button class="go primary" type="button">Enter</button>
  </div>
  <div class="slots" aria-hidden="true"></div>
  <dl class="means"></dl>
  <div role="status"><p class="outcome"></p></div>
  <div class="won" hidden>
    <button class="on primary" type="button">Now do it with Mario</button>
    <button class="another" type="button">Try another name</button>
    <button class="tell" type="button">Copy a link to this name</button>
  </div>`

/** The buttons that add `letter` when `pick` is the one on the screen, one entry a frame. */
export function pressesFor(letter, pick) {
  const presses = []
  let way = (LETTERS.indexOf(letter) - pick + 36) % 36
  if (way > 18) way -= 36
  const sixes = Math.round(way / 6)
  const ones = way - 6 * sixes
  const tap = (button, times) => { for (let i = 0; i < times; i++) presses.push(PAD[button], 0) }
  tap(sixes > 0 ? 'Right' : 'Left', Math.abs(sixes))
  tap(ones > 0 ? 'Up' : 'Down', Math.abs(ones))
  tap('A', 1)
  return presses
}

/** What the letters say to the processor: for each instruction its letters and what it does. */
export function meaning(name) {
  const bytes = [...name].map((letter) => LETTERS.indexOf(letter))
  const all = []
  for (let at = 0; at < bytes.length;) {
    const { length, code, words } = read([...bytes.slice(at, at + 3), 0x60, 0x60])
    const letters = name.slice(at, at + length)
    const known = bytes[at] === DOUBLE && NAMES[bytes[at + 1]]
    all.push({ letters, code, words: known ? `Double ${known}.` : letters === 'A' ? 'Double register A. This has no effect here.' : words })
    at += length
  }
  return all
}

export const cleanName = (name) => [...name.toUpperCase()].filter((letter) => LETTERS.includes(letter)).join('').slice(0, LONGEST)

export function createHack(root, player, { onward, copy }) {
  root.innerHTML = MARKUP
  const $ = (selector) => root.querySelector(selector)
  let wish = FIRST
  let inside = false // our game is the one in the console
  let crashed = false
  let queue = '' // letters that wait for the ones before them
  let shown = ''
  let last = ''

  for (const letter of LETTERS) {
    const key = document.createElement('button')
    key.type = 'button'
    key.textContent = letter
    key.addEventListener('click', () => type(letter))
    $('.letters').append(key)
  }

  const ram = () => new Uint8Array(knes.consoleRam().buffer)
  const listens = (memory) => memory[AT.mode] === 0 && memory[AT.listens] === 128
  const isAsking = () => inside && player.running && ram()[AT.mode] === 0

  function type(letters) {
    if (!inside) return
    if (crashed) again()
    player.start()
    if (ram()[AT.mode]) player.press([PAD.Start, 0])
    queue += letters
  }

  function again() {
    crashed = false
    queue = ''
    player.restart()
  }

  /** The buttons go in one letter at a time, because which ones it takes depends on the letter before. */
  function feed(memory) {
    if (!queue || !player.running || player.pressing || !listens(memory)) return
    const next = queue[0]
    queue = queue.slice(1)
    player.press(next === '\n' ? [PAD.Start, 0] : next === '\b' ? [PAD.B, 0] : pressesFor(next, memory[AT.pick]))
  }

  function look() {
    if (!inside || root.hidden) return
    const memory = ram()
    if (!crashed) feed(memory)
    const length = Math.min(memory[AT.length], LONGEST)
    const name = [...memory.subarray(AT.name, AT.name + length)].map((byte) => LETTERS[byte] ?? '').join('')
    const playing = memory[AT.mode] === 1
    const now = JSON.stringify([name, playing, crashed, wish, playing && memory[AT.heroes]])
    if (now === shown) return
    shown = now
    show(name, playing, memory)
  }

  function show(name, playing, memory) {
    const over = name.length > SPACE
    const number = memory[AT.name + SPACE] // of the greeting, which the ninth letter goes over
    const broken = over && number >= GREETINGS && playing && !crashed
    const right = wish.startsWith(name) ? name.length : 0
    $('.wish').replaceChildren(...[...wish].map((letter, i) => part(i < right ? 'b' : 'span', letter)))
    for (const key of $('.letters').children) key.classList.toggle('next', !playing && right === name.length && key.textContent === wish[right])

    $('.slots').replaceChildren(...Array.from({ length: Math.max(SPACE + 1, Math.min(name.length, 18)) }, (_, i) => {
      const slot = part('i', name[i] ?? '')
      if (i >= SPACE) slot.className = i < name.length ? 'outside hit' : 'outside'
      if (name[i]) slot.append(part('small', hex(LETTERS.indexOf(name[i])).slice(1)))
      return slot
    }))

    $('.means').hidden = !over
    $('.means').replaceChildren(...!over ? [] : meaning(name).slice(0, 6).map(({ letters, words }) => {
      const row = document.createElement('div')
      row.append(part('dt', letters), part('dd', words))
      return row
    }))

    if (broken) last = name
    root.dataset.playing = playing && !crashed ? 'yes' : ''
    root.dataset.state = crashed ? 'crashed' : broken ? 'broken' : ''
    $('.won').hidden = !broken
    $('.letters').hidden = $('.row').hidden = broken
    $('.go').textContent = playing ? 'New name' : 'Enter'
    $('.outcome').textContent = crashed
      ? 'The game crashed. These letters are not a good program. Type a new name.'
      : broken ? `You did it. The game ran your name as a program.${memory[AT.heroes] > 1 ? ` One hero is now ${memory[AT.heroes]}.` : ''} H is heroes, S is speed, J is jump, G is gold. Make your own name.`
        : over && number < GREETINGS ? `The ninth letter changed the number of the greeting to ${number}. The game has a greeting ${number}, so nothing breaks. Make the ninth letter 4 or higher, for example A.`
        : playing ? 'This name fits, so the game works correctly. Add a ninth letter to break it.'
          : over ? `The ninth letter is outside. It changed the number of the greeting to ${number}. The game has ${GREETINGS} greetings. Press Enter.`
            : 'Each letter is a number in the memory. The ninth goes into the next byte.'
  }

  function part(tag, text) {
    const element = document.createElement(tag)
    element.textContent = text
    return element
  }

  $('.delete').addEventListener('click', () => type('\b'))
  $('.go').addEventListener('click', () => {
    type(ram()[AT.mode] ? '' : '\n')
    player.focus() // on a phone the game may be out of sight
  })
  $('.for-me').addEventListener('click', () => {
    again()
    type(wish)
  })
  $('.another').addEventListener('click', () => {
    type('')
    player.focus()
  })
  $('.on').addEventListener('click', onward)
  $('.tell').addEventListener('click', () => {
    const link = new URL(location.href)
    link.hash = `name=${last}`
    copy(link.href, $('.tell'), 'Copy a link to this name', 'It is in the address bar')
    history.replaceState(null, '', link)
  })

  // While the game asks, the letters of the keyboard are letters, also those that are buttons in a game.
  addEventListener('keydown', (event) => {
    if (root.hidden || event.ctrlKey || event.metaKey || event.altKey || event.repeat || !isAsking()) return
    if (event.target.closest?.('input, textarea, select')) return
    const letter = event.key.length === 1 ? cleanName(event.key) : event.key === 'Backspace' ? '\b'
      : event.key === 'Enter' && !event.target.closest?.('button, a, summary') ? '\n' : ''
    if (!letter) return
    event.preventDefault()
    event.stopImmediatePropagation()
    queue += letter
  }, true)

  setInterval(look, 50)

  return {
    /** Whether our game is the one in the console. */
    get inside() { return inside },
    /** To be told what the player has in it. */
    inserted(what) {
      inside = what === HACK
      crashed = false
      queue = ''
      shown = ''
    },
    crashed() {
      if (!inside) return
      crashed = true
      queue = ''
    },
    /** What to type, from a link. */
    set wish(name) {
      wish = cleanName(name) || FIRST
      shown = ''
    },
  }
}
