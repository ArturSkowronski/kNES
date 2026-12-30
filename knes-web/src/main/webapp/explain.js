// The first program that goes in, one frame at a time. The bytes are those of the real
// tape, and the memory is worked out here from what they say.

import * as knes from './knes.js'

const BUTTONS = ['A', 'B', 'Select', 'Start', 'Up', 'Down', 'Left', 'Right']
const RECEIVER = 0x81, CELLS = 13, JMP = 0x4c

// The registers as the glitch leaves them. They are all there is to make bytes from.
const STORES = { 0x8d: ['STA', 0x06, 'A'], 0x8e: ['STX', 0xff, 'X'], 0x8c: ['STY', 0x0e, 'Y'] }
const CHANGES = {
  0x0e: ['ASL', (v) => v << 1, 'Double'],
  0x4e: ['LSR', (v) => v >> 1, 'Halve'],
  0xce: ['DEC', (v) => v - 1, 'Subtract one from'],
  0xee: ['INC', (v) => v + 1, 'Add one to'],
}

/** The program they spell, by the cells each of its instructions takes. */
const LISTING = [
  [3, 'jsr $8E5C', 'read the controllers'],
  [3, 'ldx $06FD', 'controller 2: address'],
  [3, 'lda $06FC', 'controller 1: value'],
  [2, 'sta $8E,x', 'write the value'],
  [2, 'bne $0081', 'repeat until the value is 0'],
]

const hex = (value, digits = 2) => '$' + value.toString(16).toUpperCase().padStart(digits, '0')

export function createExplainer(root) {
  const $ = (selector) => root.querySelector(selector)
  const tape = new Uint8Array(knes.aceTape(knes.aceCount() - 1, '').buffer)
  const steps = []
  for (let at = knes.aceGlitchAt(); ; at++) {
    steps.push([tape[2 * at], tape[2 * at + 1]])
    if (tape[2 * at] === JMP) break
  }

  let now = 0
  let playing = 0

  const pads = [...root.querySelectorAll('.pad-bits')].map((pad) => BUTTONS.map((name) => {
    const button = document.createElement('i')
    button.textContent = name
    button.className = name.toLowerCase()
    pad.append(button)
    return button
  }))
  const cells = [...Array(CELLS)].map(() => {
    const cell = document.createElement('b')
    $('.cells').append(cell)
    return cell
  })
  for (const [size, code, meaning] of LISTING) {
    const row = document.createElement('div')
    const instruction = document.createElement('code')
    const words = document.createElement('span')
    instruction.textContent = code
    words.textContent = meaning
    row.style.setProperty('--size', size)
    row.append(instruction, words)
    $('.listing').append(row)
  }
  const slider = $('input')
  slider.max = steps.length - 1

  function show() {
    const memory = Array(CELLS).fill(null)
    let says = ''
    for (let i = 0; i <= now; i++) {
      const [opcode, operand] = steps[i]
      const cell = operand - RECEIVER
      if (STORES[opcode]) {
        const [, value, register] = STORES[opcode]
        memory[cell] = value
        says = `Write ${hex(value)}, the value of register ${register}, to ${hex(operand, 4)}.`
      } else if (CHANGES[opcode]) {
        const [, change, words] = CHANGES[opcode]
        memory[cell] = change(memory[cell]) & 0xff
        says = `${words} the byte at ${hex(operand, 4)}. It becomes ${hex(memory[cell])}.`
      } else if (opcode === JMP) {
        says = 'All 13 bytes are in memory. Run them.'
      } else {
        says = 'This instruction changes nothing. It only waits for the next frame.'
      }
    }
    const [opcode, operand] = steps[now]
    const name = STORES[opcode]?.[0] ?? CHANGES[opcode]?.[0] ?? (opcode === JMP ? 'JMP' : 'CMP')
    $('.instruction').textContent = `${name} ${hex(operand, 4)}`
    $('.meaning').textContent = says
    $('.frame').textContent = `Frame ${now + 1} of ${steps.length}`
    for (const [pad, byte] of [[0, opcode], [1, operand]]) {
      root.querySelectorAll('.pad-byte')[pad].textContent = hex(byte)
      pads[pad].forEach((button, i) => button.classList.toggle('down', !!(byte >> 7 - i & 1)))
    }
    cells.forEach((cell, i) => {
      cell.textContent = memory[i] === null ? '··' : hex(memory[i]).slice(1)
      cell.classList.toggle('now', opcode !== JMP && RECEIVER + i === operand)
    })
    root.classList.toggle('done', opcode === JMP)
    slider.value = now
    slider.setAttribute('aria-valuetext', `${$('.frame').textContent}: ${$('.instruction').textContent}`)
  }

  function play(on) {
    clearInterval(playing)
    playing = on ? setInterval(() => {
      if (now === steps.length - 1) return play(false)
      now++
      show()
    }, 220) : 0
    $('.play').textContent = on ? 'Pause' : 'Play'
  }

  function go(to) {
    play(false)
    now = Math.max(0, Math.min(steps.length - 1, to))
    show()
  }

  $('.back').addEventListener('click', () => go(now - 1))
  $('.next').addEventListener('click', () => go(now + 1))
  $('.play').addEventListener('click', () => {
    if (now === steps.length - 1) now = 0
    play(!playing)
    show()
  })
  slider.addEventListener('input', () => go(Number(slider.value)))

  // Somewhere in the middle there is more to see than at the start.
  now = 1
  show()
  return steps.length
}
