import { createAce } from './ace.js'
import { createPlayer, requestedRom } from './player.js'

const root = document.querySelector('.knes')
const player = createPlayer(root, requestedRom())

// There is no room beside the screen, so the menu opens over it.
const ace = document.createElement('form')
const toggle = document.createElement('button')
toggle.type = 'button'
toggle.textContent = 'Programs'
toggle.addEventListener('click', () => showAce(ace.hidden))
root.querySelector('.screen').append(ace)
root.querySelector('.bar').append(toggle)
createAce(ace, player, { launched: () => showAce(false), failed: () => showAce(true) })

const notice = document.createElement('p')
notice.className = 'notice'
notice.textContent = 'A fan project. Nintendo has no part in it. Built on kNES, with Visdom.'
ace.append(notice)
showAce(false)

function showAce(on) {
  ace.hidden = !on
  toggle.setAttribute('aria-expanded', on)
  if (on) ace.querySelector(':checked').focus()
}

// A way back to the full site, which also has the source code and the small print.
const home = document.createElement('a')
home.href = new URL('./', import.meta.url)
home.target = '_blank'
home.rel = 'noopener'
home.textContent = 'mario-ace-webmcp'
root.querySelector('.bar').append(home)
