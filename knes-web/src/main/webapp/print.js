// A whole run as a picture: every read of the two controllers is a column of sixteen dots, a
// dot for each button that is down. Mario's part is dim and the program is bright.

import * as knes from './knes.js'

const DIM = [0x8f, 0x95, 0xb5], INK = [0xf2, 0xf0, 0xea]
export const COIN = [0xff, 0xc2, 0x3d], EDGE = [0x2b, 0x2f, 0x3e]
const ROWS = 16, GAP = 4, LINES = 24

export function drawTape(canvas, bytes) {
  const context = canvas.getContext('2d')
  const tape = new Uint8Array(bytes.buffer, bytes.byteOffset, bytes.byteLength)
  const reads = tape.length / 2
  const glitch = knes.aceGlitchAt()

  function draw() {
    const width = Math.max(200, canvas.parentElement.clientWidth)
    const lines = Math.max(1, Math.min(LINES, Math.ceil(reads / width)))
    canvas.width = width
    canvas.height = lines * (ROWS + GAP) - GAP
    const image = context.createImageData(canvas.width, canvas.height)
    for (let at = 0; at < Math.min(reads, lines * width); at++) {
      const buttons = tape[2 * at] << 8 | tape[2 * at + 1]
      const top = Math.floor(at / width) * (ROWS + GAP)
      for (let row = 0; row < ROWS; row++) {
        if (!(buttons >> 15 - row & 1)) continue
        const dot = 4 * ((top + row) * width + at % width)
        image.data.set(at < glitch ? DIM : INK, dot)
        image.data[dot + 3] = 255
      }
    }
    context.putImageData(image, 0, 0)
  }

  new ResizeObserver(draw).observe(canvas.parentElement)
}
