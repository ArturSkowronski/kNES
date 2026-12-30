// A place to write a program of one's own, and the links that carry one to somebody else.

import * as knes from './knes.js'
import { CODE, TAPE, slugOf, titleOf } from './ace.js'
import { COIN, EDGE } from './print.js'

const START = 'moon-mario' // short, and it does something one can see
const STARTER = 'starter'
const LONGEST = 64 * 1024
const DRAFT = 'mario-ace-draft'
const SIZE = 0x600 // $0200-$07FF
const ACROSS = 128 // bytes in a line of the map

export function createEditor(root, ace) {
  const $ = (selector) => root.querySelector(selector)
  const source = $('textarea')
  const says = $('.says')
  let later = 0

  function assemble() {
    const error = ace.setCode(source.value)
    root.classList.toggle('wrong', !!error)
    const line = error.match(/^source:(\d+): ([^]*)/)
    say(error ? line ? `Line ${line[1]}: ${line[2]}` : `${error}.` : 'No errors.')
    showMap()
    return !error
  }

  /** The memory a program can have, a square for each byte, and which of them this one takes. */
  function showMap() {
    const map = knes.codeMap()
    const canvas = $('.map canvas')
    const context = canvas.getContext('2d')
    canvas.width = ACROSS
    canvas.height = SIZE / ACROSS
    const image = context.createImageData(canvas.width, canvas.height)
    for (let i = 0; i < SIZE; i++) image.data.set([...map[i] ? COIN : EDGE, 255], 4 * i)
    context.putImageData(image, 0, 0)
    const used = map.reduce((sum, byte) => sum + byte, 0)
    const words = map.length
      ? `${used.toLocaleString('en')} of ${SIZE.toLocaleString('en')} bytes used`
      : `${SIZE.toLocaleString('en')} bytes, available`
    $('.map figcaption b').textContent = words
  }

  /** So that a reload does not lose what was written. */
  function keep() {
    try {
      localStorage.setItem(DRAFT, source.value)
    } catch {
      // Not every browser lets a page keep something.
    }
  }

  function say(words) {
    if (says.textContent !== words) says.textContent = words
  }

  function open(text) {
    source.value = text
    source.scrollTop = 0
    return assemble()
  }

  // The examples are the menu's own programs, those that are ours.
  const examples = $('select')
  const none = new Option('An example', '')
  none.disabled = true
  examples.add(none)
  examples.add(new Option('Catch, a small game to build on', STARTER))
  for (let i = 0; i < CODE; i++) {
    if (knes.aceSource(i, '')) examples.add(new Option(titleOf(i), i))
  }
  examples.addEventListener('change', () => {
    open(examples.value === STARTER ? knes.starter() : knes.aceSource(Number(examples.value), ''))
    keep()
    ace.choose(CODE)
  })

  source.addEventListener('input', () => {
    clearTimeout(later)
    later = setTimeout(() => {
      assemble()
      keep()
      ace.choose(CODE)
    }, 250)
  })
  $('.run-code').addEventListener('click', () => {
    clearTimeout(later)
    if (!assemble()) return
    ace.choose(CODE)
    ace.run()
  })

  for (const name of knes.aceIncludes()) {
    const file = document.createElement('details')
    const summary = document.createElement('summary')
    const listing = document.createElement('pre')
    summary.textContent = name
    listing.textContent = knes.aceInclude(name)
    file.append(summary, listing)
    $('.includes').append(file)
  }

  const first = [...Array(CODE).keys()].find((i) => slugOf(i) === START)
  examples.value = first
  let draft = null
  try {
    draft = localStorage.getItem(DRAFT)
  } catch {
    // The same.
  }
  open(draft || knes.aceSource(first, ''))
  if (draft) examples.value = ''

  /** The editor may be folded away. Whoever puts something into it wants it seen. */
  function reveal() {
    const fold = root.querySelector('.editor')
    if (fold) fold.open = true
  }

  /** Puts a program of an agent's in. Returns what is wrong with it, or "". */
  function write(text) {
    clearTimeout(later)
    const fine = open(text)
    reveal()
    examples.value = ''
    keep()
    ace.choose(CODE)
    return fine ? '' : says.textContent
  }

  return { open, write, say, reveal, get source() { return source.value } }
}

/** The address of this page with what is chosen in it, after the #, which no server gets to see. */
export async function linkTo(ace, editor) {
  const link = new URL(location.href)
  const params = new URLSearchParams()
  if (ace.chosen !== TAPE) params.set('ace', slugOf(ace.chosen))
  if (ace.text) params.set('text', ace.text)
  if (ace.chosen === CODE) params.set('code', await pack(editor.source))
  link.hash = params
  return link.href
}

/** Chooses what the address asks for. Runs nothing: that is up to whoever opened it. */
export async function followLink(ace, editor) {
  const params = new URLSearchParams(location.hash.slice(1))
  const asked = params.get('ace')
  if (!asked) return false
  if (asked === slugOf(CODE)) {
    if (params.has('code')) {
      try {
        editor.open(await unpack(params.get('code')))
      } catch (e) {
        console.warn(e)
        editor.say('The program in this link is not complete. Here is an example.')
      }
    }
    ace.choose(CODE)
    editor.reveal()
    return true
  }
  const index = [...Array(CODE).keys()].find((i) => slugOf(i) === asked)
  if (index === undefined) return false
  ace.choose(index)
  if (params.has('text')) ace.text = params.get('text')
  return true
}

async function pack(text) {
  const stream = new Blob([text]).stream().pipeThrough(new CompressionStream('deflate-raw'))
  const bytes = new Uint8Array(await new Response(stream).arrayBuffer())
  return btoa(String.fromCharCode(...bytes)).replaceAll('+', '-').replaceAll('/', '_').replace(/=+$/, '')
}

async function unpack(packed) {
  const bytes = Uint8Array.from(atob(packed.replaceAll('-', '+').replaceAll('_', '/')), (c) => c.charCodeAt(0))
  const reader = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('deflate-raw')).getReader()
  const parts = []
  let size = 0
  for (;;) {
    const { done, value } = await reader.read()
    if (done) break
    size += value.length
    if (size > LONGEST) throw new Error('it is too long')
    parts.push(value)
  }
  return new Blob(parts).text()
}
