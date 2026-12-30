import { CODE, createAce, slugOf } from './ace.js'
import { createAgent } from './agent.js'
import { createDemo, playInView } from './demo.js'
import { createEditor, followLink, linkTo } from './editor.js'
import { cleanName, createHack } from './hack.js'
import * as knes from './knes.js'
import { createPlayer, HACK, requestedRom } from './player.js'
import { createToy } from './toy.js'

const $ = (selector) => document.querySelector(selector)

const IDEAS = {
  'Falling rocks': 'rocks fall from the sky and Mario must not touch them',
  'Pipe flyer': 'Mario flies between pipes, and A makes him go up',
  'Brick ball': 'a ball breaks bricks, and Mario must keep it in the air',
  'Coin race': 'two players race for coins, and ten coins win',
  'A greeting': 'Mario dances and says HAPPY BIRTHDAY to my friend',
}

// ---- The player, and beside it one of two panels: Claude for those with a ROM, our game for those without

const agentPanel = $('#agent')
const hackPanel = $('#hack')
let file = '' // the visitor's Super Mario Bros.

const player = createPlayer($('.knes'), requestedRom(HACK), {
  bring: 'Use your own, legally obtained copy of Super Mario Bros. (an .nes file). It stays in this browser. Then the instruction for Claude opens.',
  ours: 'No ROM? Break our small game by hand',
  inserted(what) {
    hack.inserted(what)
    if (what === HACK) return
    const isMario = knes.aceStage() !== 'NO_GAME'
    file = isMario ? what : ''
    $('.rom-says').textContent = isMario ? `${what} is open. It stays in this browser.`
      : 'This is not Super Mario Bros. Claude needs that game.'
    agentPanel.classList.toggle('has-rom', isMario)
    if (isMario) {
      $('#programs').hidden = false
      openInstruction()
    }
    showPanel(agentPanel)
  },
  started() { if (hack.inside) showPanel(hackPanel) },
  crashed: () => hack.crashed(),
})
const hack = createHack(hackPanel, player, { onward, copy })

function showPanel(panel) {
  agentPanel.hidden = panel !== agentPanel
  hackPanel.hidden = panel !== hackPanel
  $('.swap').textContent = panel === hackPanel ? 'I have the ROM' : 'No ROM? Break our small game'
}
showPanel(agentPanel)

/** Our game, running. */
async function breakGame() {
  if (!hack.inside) await player.open(HACK)
  showPanel(hackPanel)
  player.start()
}

/** From our game to the visitor's, or to where they can open it. */
async function onward() {
  if (!player.openOwn()) await player.open(HACK) // which asks for a ROM first
  showPanel(agentPanel)
  $('#play').scrollIntoView()
}
$('.swap').addEventListener('click', () => hackPanel.hidden ? breakGame() : onward())

// ---- The instruction for Claude

function openInstruction() {
  agentPanel.classList.add('ready')
  $('.file').textContent = file || 'your ROM'
  writeAsk()
}
$('.show-now').addEventListener('click', openInstruction)

const idea = $('.idea')
for (const [name, words] of Object.entries(IDEAS)) {
  const chip = document.createElement('button')
  chip.type = 'button'
  chip.textContent = name
  chip.addEventListener('click', () => {
    idea.value = words
    writeAsk()
  })
  $('.ideas').append(chip)
}
idea.value = IDEAS['Falling rocks']
idea.addEventListener('input', writeAsk)

/** An agent's browser gets this page's own address, wherever it is hosted. */
function writeAsk() {
  for (const chip of $('.ideas').children) chip.setAttribute('aria-pressed', IDEAS[chip.textContent] === idea.value)
  // The shell must take it as one text, whatever is written there.
  const safe = (text) => text.replace(/["“”]/g, "'").replace(/[$`\\!\r\n]+/g, ' ').replace(/\s+/g, ' ').trim().replace(/\.$/, '')
  show('.ask', `claude "Use mario-ace to open ${new URL('./', location.href).href.replace(/[?#].*/, '')} and list its WebMCP ` +
    `tools. The ROM is ${file ? safe(file) : 'the .nes file'} in this folder. Read the guide. Then make a small game: ` +
    `${safe(idea.value) || IDEAS['Falling rocks']}. Test the game before you give it to me."`)
}
show('.line', 'claude mcp add mario-ace -- npx -y chrome-devtools-mcp@latest --isolated ' +
  '--categoryExperimentalWebmcp --chromeArg=--enable-features=WebMCP --no-usage-statistics')
writeAsk()

for (const button of document.querySelectorAll('[data-copy]')) {
  const command = $(`.${button.dataset.copy}`)
  const label = button.textContent
  button.addEventListener('click', () => copy(command.textContent, button, label, 'Copy it from here'))
}

// ---- The rest of the page

const ace = createAce($('#ace'), player, {
  withCode: true,
  first: ['mario-snake', 'mario-pong', 'mario-minesweeper', 'world-1', 'moon-mario', 'mario-gpt'],
})
const editor = createEditor($('#code'), ace)
createToy($('#toy'))
createAgent(agentPanel, ace, editor, player)
ace.choose([...Array(CODE).keys()].find((i) => slugOf(i) === 'mario-snake'))
playInView($('.film video'))
createDemo($('#demo'), {
  read(source) {
    editor.write(source)
    ace.choose(CODE)
    $('#code').scrollIntoView()
  },
})

async function follow() {
  const name = new URLSearchParams(location.hash.slice(1)).get('name')
  if (name && cleanName(name)) {
    hack.wish = name
    showPanel(hackPanel)
    $('#play').scrollIntoView()
  }
  if (location.hash === '#hack') {
    showPanel(hackPanel)
    $('#play').scrollIntoView()
  }
  if (location.hash === '#code') editor.reveal()
  if (await followLink(ace, editor)) {
    $('#programs').hidden = false
    $(ace.chosen === CODE ? '#code' : '#programs').scrollIntoView()
  }
}
follow()
addEventListener('hashchange', follow)
for (const link of document.querySelectorAll('a[href="#hack"]')) {
  link.addEventListener('click', () => breakGame().then(() => $('#play').scrollIntoView()))
}

for (const button of document.querySelectorAll('.share')) {
  const label = button.textContent
  button.addEventListener('click', async () => {
    if (button.closest('#code')) ace.choose(CODE)
    const link = await linkTo(ace, editor)
    // Also into the address bar, for a browser that does not let us at the clipboard.
    history.replaceState(null, '', link)
    await copy(link, button, label, 'It is in the address bar')
  })
}

const embed = new URL('embed.html', location.href)
embed.search = embed.hash = ''
const asked = new URLSearchParams(location.search).get('rom')
if (asked) embed.searchParams.set('rom', new URL(asked, location.href).href)

const snippet = $('#snippet')
snippet.value = `<iframe src="${embed.href.replaceAll('&', '&amp;')}" title="mario-ace-webmcp"
  width="512" height="528" style="border: 0; max-width: 100%"
  allow="autoplay; fullscreen; gamepad"></iframe>`
$('#copy').addEventListener('click', async () => {
  if (!await copy(snippet.value, $('#copy'), 'Copy', 'Copy it from here')) snippet.select()
})

/** Puts a command into the page so that no line ends in the middle of an option. */
function show(selector, command) {
  $(selector).replaceChildren(...command.split(' ').flatMap((word, i) => {
    const span = document.createElement('span')
    span.textContent = word
    return i ? [' ', span] : [span]
  }))
}

async function copy(text, button, label, otherwise) {
  let copied = true
  try {
    await navigator.clipboard.writeText(text)
  } catch {
    copied = false
  }
  button.textContent = copied ? 'Copied' : otherwise
  setTimeout(() => { button.textContent = label }, 2000)
  return copied
}
