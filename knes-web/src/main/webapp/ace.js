// The menu of programs to type into Super Mario Bros. through its pads. What is in it, and
// the typing, is in the emulator; this draws it and presses the buttons around it.

import * as knes from './knes.js'

/** The two entries after the menu's own: a program the visitor wrote, and a tape they have. */
export const CODE = knes.aceCount()
export const TAPE = CODE + 1

const BUSY = ['ARMED', 'PLAYING', 'TYPING']

const SAYS = {
  NO_GAME: 'First open your own, legally obtained Super Mario Bros. ROM.',
  WAIT: 'Ready. The game will start again first.',
  READY: 'Ready.',
  ARMED: 'Waiting for the right frame.',
  PLAYING: 'Mario goes to World 1-2.',
  TYPING: 'The controllers send the program.',
  DONE: 'The program runs. You have the controls.',
  FAILED: 'It did not work this time. Run it again.',
}

const MARKUP = `
  <fieldset>
    <legend>Programs</legend>
    <div class="menu"></div>
    <button class="more" type="button" hidden>Show all programs</button>
    <p class="summary"></p>
    <input class="text" type="text" maxlength="60" autocomplete="off" spellcheck="false" aria-label="Your text">
    <label class="tape button"><span>Choose an .r08 tape</span><input type="file" accept=".r08"></label>
  </fieldset>
  <label class="hurry"><input type="checkbox"><span></span></label>
  <button class="run primary" type="submit"></button>
  <progress max="1" value="0" aria-label="The way to World 1-2"></progress>
  <p class="stage" role="status"></p>`

export const titleOf = (index) => index === CODE ? 'Your own code' : index === TAPE ? 'From a file' : knes.aceTitle(index)

/** How a link names a program: "Mario Pong" is mario-pong. */
export const slugOf = (index) => titleOf(index).toLowerCase().replace(/[^a-z0-9]+/g, '-')

/**
 * Builds the menu inside `form`, for what `player` from player.js plays.
 *
 * `launched` is called when a program was asked for, `failed` when it did not get in, and
 * `changed` whenever something else is chosen or its tape is another one. `withCode` adds
 * the entry for a program that the page has a place to write in. `first` names the programs
 * to show at first, by slug, if the rest is to wait behind a button.
 */
export function createAce(form, player, { launched = () => {}, failed = () => {}, changed = () => {}, withCode = false, first = [] } = {}) {
  form.classList.add('ace')
  form.innerHTML = MARKUP
  const $ = (selector) => form.querySelector(selector)
  const text = $('.text')
  const hurry = $('.hurry input')

  let chosen = 0
  let tape = '' // the name of the one that was read
  let tapeError = ''
  let hasCode = false
  let waiting = false // for the title screen, to run what is chosen
  let byPointer = false
  let stage = ''

  const all = [...Array(TAPE + 1).keys()]
  const early = first.map((slug) => all.find((i) => slugOf(i) === slug))
  for (const i of [...early, ...all.filter((i) => !early.includes(i))]) {
    if (i === CODE && !withCode) continue
    const entry = document.createElement('label')
    const radio = document.createElement('input')
    radio.type = 'radio'
    radio.name = 'ace'
    radio.value = i
    radio.checked = i === chosen
    entry.append(radio, titleOf(i))
    entry.hidden = first.length > 0 && !early.includes(i)
    $('.menu').append(entry)
  }
  $('.more').hidden = !first.length
  $('.more').addEventListener('click', () => {
    showAll()
    $('.menu :checked').focus()
  })

  function showAll() {
    for (const entry of $('.menu').children) entry.hidden = false
    $('.more').hidden = true
  }
  text.value = knes.aceDefaultText()

  const isBusy = () => waiting || BUSY.includes(stage)
  const isMissing = () => chosen === TAPE && !tape || chosen === CODE && !hasCode

  function run() {
    if (stage === 'NO_GAME') return player.chooseRom()
    if (isBusy()) {
      waiting = false
      knes.stopAce()
    } else if (!isMissing()) {
      // Also when the title screen is there already: this way it always goes the same.
      waiting = player.restart()
      launched()
    }
    player.focus()
    look()
  }

  /** The game does not say when it reaches its title screen, so this looks. */
  function look() {
    const before = stage
    stage = knes.aceStage()
    if (stage === 'NO_GAME') waiting = false
    if (waiting && stage === 'READY') {
      waiting = false
      if (knes.runAce(chosen, text.value)) stage = knes.aceStage()
    }
    show()
    if (stage === 'FAILED' && before !== 'FAILED') failed()
  }

  function show() {
    const busy = isBusy()
    const missing = isMissing() && stage !== 'NO_GAME'
    form.dataset.stage = busy ? 'BUSY' : stage
    $('fieldset').disabled = busy
    put('.summary', chosen === TAPE
      ? tapeError || tape || 'A file with button presses that somebody else made.'
      : chosen === CODE ? 'The program in the editor below.' : knes.aceSummary(chosen))
    text.hidden = !takesText()
    $('.tape').hidden = chosen !== TAPE
    put('.hurry span', chosen < CODE && knes.aceTakesHours(chosen)
      ? 'Go fast, also after World 1-2' : 'Go fast to World 1-2')
    put('.run', stage === 'NO_GAME' ? 'Open your ROM' : busy ? 'Stop' : 'Run it')
    $('.run').disabled = missing
    $('progress').value = busy && !waiting ? knes.aceProgress() : 0
    put('.stage', waiting ? 'Waiting for the title screen.'
      : missing && !busy ? chosen === TAPE ? 'Choose a tape first.' : 'The code has an error.' : SAYS[stage])
  }

  /** Only changes are written, so that a screen reader does not say the same twenty times a second. */
  function put(selector, words) {
    const element = $(selector)
    if (element.textContent !== words) element.textContent = words
  }

  const takesText = () => chosen < CODE && knes.aceTakesText(chosen)

  function choose(index) {
    if (isBusy()) return
    chosen = index
    $(`[value="${index}"]`).checked = true
    if ($(`[value="${index}"]`).parentElement.hidden) showAll()
    show()
    changed()
  }

  /**
   * The same for an agent, which waits for the result: starts the game over, gets the program
   * in as fast as it goes, and leaves the console standing. Returns the stage it got to, or
   * "TAKEN" if somebody else took the console meanwhile.
   */
  async function runHeld(index, words) {
    waiting = false
    knes.stopAce()
    stage = knes.aceStage()
    if (stage === 'NO_GAME' || !player.power()) return 'NO_GAME'
    choose(index)
    if (words && takesText()) text.value = knes.aceCleanText(words)
    changed()
    const go = (frames, until) => player.advance({ frames, until, hurry: true })
    if (await go(900, () => knes.aceStage() === 'READY')) return 'TAKEN'
    if (!knes.runAce(index, text.value)) return 'FAILED'
    if (await go(12000, () => !BUSY.includes(knes.aceStage())) === 'taken') return 'TAKEN'
    return knes.aceStage()
  }

  form.addEventListener('submit', (event) => {
    event.preventDefault()
    run()
  })
  $('.menu').addEventListener('change', (event) => choose(Number(event.target.value)))
  hurry.addEventListener('change', () => knes.setFastForward(hurry.checked))
  text.addEventListener('input', () => {
    const caret = text.selectionStart
    text.value = knes.aceCleanText(text.value)
    text.setSelectionRange(caret, caret)
    changed()
  })
  $('.tape input').addEventListener('change', async (event) => {
    const file = event.target.files[0]
    if (!file) return
    const bytes = new Int8Array(await file.arrayBuffer())
    event.target.value = '' // so that the same file can be chosen again
    tapeError = knes.loadTape(file.name, bytes)
    tape = tapeError ? '' : file.name
    show()
    changed()
  })

  // After a click the keys should go to the game again, but whoever is here with the
  // keyboard must not be thrown out of the menu.
  form.addEventListener('pointerdown', () => { byPointer = true })
  form.addEventListener('keydown', () => { byPointer = false })
  form.addEventListener('change', (event) => {
    if (byPointer && /radio|checkbox/.test(event.target.type)) player.focus()
  })

  look()
  setInterval(look, 50)

  return {
    run,
    runHeld,
    choose,
    get chosen() { return chosen },
    /** What is written for a program that shows a text, or "". */
    get text() { return takesText() ? text.value : '' },
    set text(words) {
      text.value = knes.aceCleanText(words)
      changed()
    },
    /** Assembles `source` as the visitor's program. Returns what is wrong with it, or "". */
    setCode(source) {
      const error = knes.setCode(source)
      hasCode = !error
      show()
      if (chosen === CODE) changed()
      return error
    },
  }
}
