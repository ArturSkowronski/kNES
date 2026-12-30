// The real run in the visitor's own game, from stop to stop, with the memory it goes by.

import { hex, read } from './bytes.js'
import * as knes from './knes.js'

const ENDING = 0 // the entry of the menu that finishes the game
const JMP_TO_THE_END = [0x6c, 0x86]
// What the first ones do, and the last two. A dump with another menu needs a few more in between.
const MEANING = {
  FIRST: [
    'It becomes A0. This is half of an address. The game now runs one instruction in each frame.',
    'It becomes 82. The full address is $82A0. The code there starts a world from the menu.',
    'It becomes 82. This is half of a second address.',
    'This is Mario’s state. It changes from 40 to 80. The game reads 80 as 0, so the jump does not occur again.',
    'The address is $82A0. The game starts one of the last worlds.',
  ],
  LAST: [
    'This is Mario’s position. It is also the other half of the second address, $82EE.',
    'The address is $82EE. The code there runs after the last level.',
  ],
}
const WALK = 100 // how many frames before a stop to slow down to normal speed

const WATCHED = [
  ['Bytes in the list', [0x300], (it) => it],
  ['Brick number', [0x3ee]],
  ['Mario’s state', [0x1d]],
  ['Mario’s position', [0x6d, 0x86]],
  ['Coin, flower, brick counters', [0x7bd, 0x7be, 0x7bf]],
  ['Score positions', [0x117, 0x118, 0x119, 0x11a, 0x11b]],
  ['Task number', [0x772]],
  ['Controllers 1 and 2', [0x6fc, 0x6fd]],
]

// By the tape's position. knes.test.mjs runs the game to each and looks for what it says here.
export const STOPS = [
  { at: 2659, title: 'The flower', says: 'World 1-2. Mario takes a Fire Flower. This stops its sound, and the flower counter stays at 17.' },
  { at: 3297, title: '62 of 63 bytes', says: 'Two fireballs hit three enemies in one frame. Mario takes a coin, and the clock changes. The screen scrolls, so the list waits. The score positions are now 28 0F 72 1F 40.' },
  { at: 3298, title: 'Brick 1', says: 'The brick and its points make the list 86 bytes long. The scenery goes to the wrong place. The brick number becomes 47.' },
  { at: 3310, title: 'The picture breaks', says: 'You see the scenery that went to the wrong place. The exploit does not need this. It is only a side effect.' },
  { at: 3336, title: 'Brick 2', says: 'The game wrote the brick data over Mario’s position. Then it moved him to the left edge of the screen. The brick number is now 46.' },
  { at: 3339, title: 'Pause', says: 'The coin counter is at 20 and the brick counter is at 19. The pause starts in this exact frame, so the counters stop.' },
  { at: 3402, title: 'Brick 3', says: 'Mario’s state is now 40. This state does not exist. The game will use it in the next frame.' },
  { at: 3403, title: 'The jump', says: 'In one frame, the processor ran the sound counters, then the score positions, and then went back to the game. The task number changed from 3 to 6. Now the game runs the controller buttons.' },
]

export function createTour(root, player) {
  const $ = (selector) => root.querySelector(selector)
  const onward = $('.onward')
  let stops = [] // the whole way, once we know the tape
  let next = -1 // the stop we are going to, or -1 before the start
  let going = false
  let before = null

  const cells = WATCHED.map(([name]) => {
    const row = document.createElement('div')
    const term = document.createElement('dt')
    const value = document.createElement('dd')
    term.textContent = name
    row.append(term, value)
    $('.watched').append(row)
    return { row, value }
  })

  function tell(title, words, button) {
    $('h3').textContent = title
    $('.says').textContent = words
    onward.textContent = button
    $('.again').hidden = next < 0 // then the first button does the same
  }

  function watch(fresh = true) {
    const ram = new Uint8Array(knes.consoleRam().buffer)
    const now = WATCHED.map(([, addresses, write = (it) => hex(it).slice(1)]) => addresses.map((at) => write(ram[at])).join(' '))
    now.forEach((text, i) => {
      cells[i].value.textContent = text
      cells[i].row.classList.toggle('changed', fresh && before !== null && before[i] !== text)
    })
    before = now
  }

  /** What is typed after the glitch is one instruction a frame, up to the jump into the ending. */
  function wholeWay() {
    const tape = new Uint8Array(knes.aceTape(ENDING, '').buffer)
    const glitch = knes.aceGlitchAt()
    const typed = []
    for (let i = glitch; i < tape.length / 2; i++) {
      const pads = [tape[2 * i], tape[2 * i + 1]]
      const { code, words } = read([...pads, 0])
      typed.push({ at: i + 1, title: code, says: words })
      if (pads.every((byte, n) => byte === JMP_TO_THE_END[n])) break
    }
    MEANING.FIRST.forEach((meaning, i) => { typed[i].says += ` ${meaning}` })
    MEANING.LAST.forEach((meaning, i) => { typed.at(i - 2).says += ` ${meaning}` })
    return [...STOPS, ...typed]
  }

  async function begin() {
    if (knes.aceStage() === 'NO_GAME') {
      tell('Open your ROM', 'You need your own, legally obtained copy of Super Mario Bros. (an .nes file). Open it. Then press Start.', 'Start')
      return player.chooseRom()
    }
    knes.stopAce()
    before = null
    if (!player.power()) return
    tell('Mario goes to World 1-2', 'The game gets recorded button presses. Nothing else changes.', 'Next')
    if (await player.advance({ frames: 900, until: () => knes.aceStage() === 'READY', hurry: true })) return lost()
    if (!knes.runAce(ENDING, '')) return lost()
    stops = wholeWay()
    next = 0
    await go()
  }

  async function go() {
    const { at, title, says } = stops[next]
    const reached = () => knes.acePosition() >= at
    if (await player.advance({ frames: 9000, until: () => knes.acePosition() >= at - WALK, hurry: true })) return lost()
    if (!reached() && await player.advance({ frames: 900, until: reached })) return lost()
    if (!reached() || knes.aceStage() === 'FAILED') return lost()
    watch()
    next++
    tell(title, says, next === stops.length ? 'See the ending' : 'Next')
  }

  async function finish() {
    tell('The ending starts', 'The game reads that World 8 is complete. It shows the ending in World 1-2.', 'Next')
    if (await player.advance({ frames: 1100 })) return lost()
    watch(false)
    next = -1
    tell('The game is complete', 'It took 57 seconds. The controllers can also send a different program, for example yours. Press Play below the game to take the controls.', 'Start again')
  }

  function lost() {
    next = -1
    tell('The run stopped', 'You took the controls, or your copy of the game is a different version. Press Start to begin again.', 'Start')
  }

  async function step(what) {
    if (going) return
    going = true
    onward.disabled = true
    try {
      await what()
    } finally {
      going = false
      onward.disabled = false
    }
  }

  onward.addEventListener('click', () => step(next < 0 ? begin : next < stops.length ? go : finish))
  $('.again').addEventListener('click', () => step(begin))
  $('.holder').textContent = 'A recording has the controls.'
  tell('Start here', 'Open your ROM and press Start. Mario goes to World 1-2 at high speed. Then press Next for each step.', 'Start')
}
