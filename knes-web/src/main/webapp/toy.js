// Two pads to press: the same sixteen buttons as numbers and as an instruction.

import { hex, read } from './bytes.js'

const BUTTONS = ['A', 'B', 'Select', 'Start', 'Up', 'Down', 'Left', 'Right']

/** The presses that end the game in Mikola Lysenko's run, one pair a frame. */
export const ENDING = [[0x0e, 0x8c], [0x0e, 0x8d], [0xee, 0x87], [0x0e, 0x1d], [0x6c, 0x8c], [0x0e, 0x86], [0x6c, 0x86]]

const MARKUP = `
  <div class="pads">
    <fieldset class="controller"><legend>Controller 1</legend><div class="pad-bits"></div></fieldset>
    <fieldset class="controller"><legend>Controller 2</legend><div class="pad-bits"></div></fieldset>
  </div>
  <dl class="readings">
    <div><dt>Numbers</dt><dd class="numbers"></dd></div>
    <div><dt>The same numbers as programmers write them</dt><dd class="hexes"></dd></div>
    <div role="status"><dt>Instruction</dt><dd class="instruction"></dd><dd class="meaning"></dd></div>
  </dl>
  <button class="real" type="button">Show a real example</button>`

export function createToy(root) {
  root.classList.add('toy')
  root.innerHTML = MARKUP
  const $ = (selector) => root.querySelector(selector)
  const pads = [0xee, 0x87]
  let real = 2

  const buttons = [...root.querySelectorAll('.pad-bits')].map((place, pad) => BUTTONS.map((name, i) => {
    const button = document.createElement('button')
    button.type = 'button'
    button.textContent = name
    button.addEventListener('click', () => {
      pads[pad] ^= 0x80 >> i
      show()
    })
    place.append(button)
    return button
  }))

  function show() {
    buttons.forEach((pad, n) => pad.forEach((button, i) => {
      const down = !!(pads[n] & 0x80 >> i)
      button.classList.toggle('down', down)
      button.setAttribute('aria-pressed', down)
    }))
    const { code, words, length } = read([...pads, 0])
    $('.numbers').textContent = pads.join(' and ')
    $('.hexes').textContent = pads.map((byte) => hex(byte)).join(' and ')
    $('.instruction').textContent = code
    $('.meaning').textContent = words + (length === 1 ? ' It does not use controller 2.' : '')
  }

  $('.real').addEventListener('click', () => {
    real = (real + 1) % ENDING.length
    pads.splice(0, 2, ...ENDING[real])
    show()
  })
  show()
}
