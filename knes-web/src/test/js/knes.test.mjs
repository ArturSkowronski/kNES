// Runs the compiled emulator, build/site/knes.js, outside a browser:
//   ./gradlew :knes-web:site && node --test knes-web/src/test/js/knes.test.mjs

import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'
import { existsSync, readdirSync, readFileSync } from 'node:fs'
import { availableParallelism } from 'node:os'
import { test } from 'node:test'
import { Worker } from 'node:worker_threads'

const at = (path) => new URL(`../../../${path}`, import.meta.url)
const knes = await import(at('build/site/knes.js'))
const demo = () => new Int8Array(readFileSync(at('build/site/roms/demo.nes')))

test('the demo plays the same picture and sound as on the JVM', () => {
  const expected = readFileSync(at('src/test/kotlin/knes/web/WebEmulatorTest.kt'), 'utf8')
    .match(/FINGERPRINT = "(\w+)"/)[1]

  assert.equal(knes.loadRom(demo()), true)
  const digest = createHash('sha256')
  const play = (frames, buttons) => {
    knes.setButtons(0, buttons)
    for (let i = 0; i < frames; i++) {
      assert.equal(knes.runFrame(), true)
      const pixels = knes.framePixels()
      digest.update(new Uint8Array(pixels.buffer, pixels.byteOffset, pixels.byteLength))
      digest.update(new Uint8Array(Int16Array.from(knes.takeAudio(), (s) => s * 32768).buffer))
    }
  }
  play(30, 0)
  play(28, (1 << 7) | (1 << 4))
  play(30, 1 << 0)
  assert.equal(digest.digest('hex'), expected)
})

test('something that is not a cartridge is refused', () => {
  assert.equal(knes.loadRom(new Int8Array(0)), false)
  assert.equal(knes.loadRom(new Int8Array(Buffer.from('<html>Not found</html>'))), false)
})

test('a crashed game ends the frame instead of hanging the page', () => {
  const broken = demo()
  broken[16] = 0x02
  assert.equal(knes.loadRom(broken), true)
  let frames = 0
  while (frames < 10 && knes.runFrame()) frames++
  assert.notEqual(frames, 10)
})

/** Our own game with `name` typed into it the way the page does it. Returns its memory, or null if it crashed. */
async function hacked(name) {
  const { AT, pressesFor } = await import(at('build/site/hack.js'))
  assert.equal(knes.loadRom(new Int8Array(readFileSync(at('build/site/roms/hack.nes')))), true)
  const ram = () => new Uint8Array(knes.consoleRam().buffer)
  knes.setButtons(0, 0)
  for (let i = 0; i < 60 && ram()[AT.listens] !== 128; i++) knes.runFrame()
  const press = (buttons) => { for (const button of buttons) { knes.setButtons(0, button); knes.runFrame() } }
  for (const letter of name) press(pressesFor(letter, ram()[AT.pick]))
  assert.equal(ram()[AT.length], name.length)
  press([1 << 2, 0])
  for (let i = 0; i < 300; i++) if (!knes.runFrame()) return null
  return ram()
}

test('a name of nine letters runs as code in our own game', async () => {
  const { AT, FIRST, meaning } = await import(at('build/site/hack.js'))
  const numbers = async (name) => { const ram = await hacked(name); return ['gold', 'heroes', 'jump', 'speed'].map((key) => ram[AT[key]]) }
  assert.deepEqual(await numbers(FIRST), [5, 16, 3, 1])
  assert.deepEqual(await numbers('6H6S6J6GA'), [10, 2, 6, 2])
  assert.deepEqual(await numbers('MARIO'), [5, 1, 3, 1])
  assert.deepEqual(meaning(FIRST).map(({ letters }) => letters), ['6H', '6H', '6H', '6H', 'A'])
  assert.equal(meaning(FIRST)[0].words, 'Double the heroes.')
})

test('the program that Claude wrote in the recording still assembles', () => {
  assert.equal(knes.setCode(readFileSync(at('build/site/media/thanks.asm'), 'utf8')), '')
  const { events, live } = JSON.parse(readFileSync(at('build/site/media/thanks.json'), 'utf8'))
  assert.ok(events.every(({ at: when }, i) => when <= live && (!i || when >= events[i - 1].at)))
})

/** A cartridge that looks like Super Mario Bros. on its title screen, and only ever reads its pads. */
function lookalike() {
  const rom = new Uint8Array(16 + 0x8000 + 0x2000)
  const put = (address, ...bytes) => rom.set(bytes, 16 + address - 0x8000)
  rom.set([0x4E, 0x45, 0x53, 0x1A, 2, 1])
  // What AceRunner knows the game by.
  put(0x8057, 0x4C, 0x57, 0x80)
  put(0x8082, 0xAD, 0x78, 0x07)
  put(0x8220, 0xA0, 0x00)
  put(0x8E19, 0xAD, 0x02, 0x20)
  put(0x8E5C, 0xA9, 0x01, 0x8D, 0x16, 0x40)
  put(0x8EED, 0x8D, 0x00, 0x20)
  put(0x9C03, 0x20, 0x13, 0x9C)
  put(0xF2D0, 0xAD, 0x70, 0x07)
  const store = (value, address) => [0xA9, value, 0x8D, address & 0xFF, address >> 8]
  const setUp = [[0, 0x0770], [3, 0x0772], [2, 0x07A2], [0, 0x077A], [0, 0x07FC], [8, 0x077F]].flatMap((it) => store(...it))
  const loop = 0xC000 + setUp.length
  put(0xC000, ...setUp, ...store(1, 0x4016), ...store(0, 0x4016), 0x4C, loop & 0xFF, loop >> 8)
  put(0xFFFC, 0x00, 0xC0)
  return new Int8Array(rom.buffer)
}

test('every program of the menu can be put on a tape, and one that does not get in is noticed', () => {
  assert.equal(knes.aceCount(), 14)
  for (let i = 0; i < knes.aceCount(); i++) {
    assert.equal(knes.loadRom(lookalike()), true)
    knes.runFrame()
    assert.equal(knes.aceStage(), 'READY')
    assert.equal(knes.runAce(i, 'HELLO'), true, knes.aceTitle(i))
    assert.equal(knes.aceStage(), 'ARMED')
    for (let frame = 0; frame < 100 && knes.aceStage() !== 'FAILED'; frame++) knes.runFrame()
    assert.equal(knes.aceStage(), 'FAILED', knes.aceTitle(i))
  }
})

test('a program somebody wrote goes the same way as those of the menu', () => {
  const own = knes.aceCount()
  const snake = [...Array(own).keys()].find((i) => knes.aceTitle(i) === 'Mario Snake')
  assert.match(knes.setCode('.org $0201\n lda #1\n jump there'), /^source:3: no such instruction/)
  assert.equal(knes.aceTape(own, '').length, 0)
  assert.equal(knes.setCode(knes.aceSource(snake, '')), '')
  assert.deepEqual(knes.aceTape(own, ''), knes.aceTape(snake, ''))
  const map = [...knes.codeMap()]
  assert.equal(map.length, 0x600)
  assert.deepEqual(map.slice(0, 5), [0, 1, 1, 1, 1]) // jmp start, and then start itself
  knes.setCode('nonsense')
  assert.equal(knes.codeMap().length, 0)
  knes.setCode(knes.aceSource(snake, ''))

  knes.loadRom(lookalike())
  knes.runFrame()
  assert.equal(knes.runAce(own, ''), true)
  knes.stopAce()
  for (const name of knes.aceIncludes()) assert.notEqual(knes.aceInclude(name), '')
})

const guide = (topic) => readFileSync(at(`build/site/guide/${topic}.md`), 'utf8')
const namesOf = (source) => {
  assert.equal(knes.setCode(source), '')
  return new Set(knes.codeNames().map((line) => line.split('=')[0]))
}

test('what agents are told to start from assembles', () => {
  assert.equal(knes.setCode(knes.starter()), '')
  assert.equal(knes.setCode(guide('change-the-game').match(/```\n([^]*?)```/)[1]), '')
})

test('agents can read every topic, and the first one names them all', () => {
  const [, list] = readFileSync(at('src/main/webapp/agent.js'), 'utf8').match(/const TOPICS = \[([^\]]*)\]/)
  const topics = [...list.matchAll(/'([^']+)'/g)].map(([, topic]) => topic).filter((topic) => topic !== 'start').sort()
  const files = readdirSync(at('build/site/guide')).map((name) => name.replace('.md', ''))
  assert.deepEqual(files.filter((name) => name !== 'mario-ace').sort(), topics)
  assert.deepEqual([...guide('mario-ace').split('## The topics')[1].matchAll(/^\| `([a-z-]+)` \|/gm)].map(([, topic]) => topic).sort(), topics)
})

test('agents are told which names the include files take', () => {
  const told = (file) => new Set(guide('limits').match(new RegExp(`^- \`${file}\`: \`([^\`]*)\``, 'm'))[1].split(' '))
  const colours = `palette: .byte ${Array(32).fill(0)}`
  const screen = `.include "console.inc"\n.include "screen.inc"\nsetup: rts\nmain: jmp main\n${colours}\n`
  const mine = new Set(['setup', 'main', 'palette', 'figures'])
  const without = (names, ...others) => [...names].filter((name) => !others.some((other) => other.has(name))).sort()
  const both = namesOf(screen)
  assert.deepEqual([...told('console.inc'), ...told('screen.inc')].sort(), without(both, mine))
  const kit = without(namesOf(`${screen}.include "kit.inc"\nfigures:`), both, mine).filter((name) => !name.startsWith('k_'))
  assert.deepEqual([...told('kit.inc')].sort(), kit)
})

test('another game cannot be used for them', () => {
  knes.loadRom(demo())
  knes.runFrame()
  assert.equal(knes.aceStage(), 'NO_GAME')
  assert.equal(knes.runAce(0, ''), false)
})

test('fast forward is only for the way to the glitch, and stopping ends it', () => {
  knes.setFastForward(true)
  knes.loadRom(lookalike())
  knes.runFrame()
  assert.equal(knes.isHurrying(), false)
  knes.runAce(0, '')
  knes.runFrame()
  assert.equal(knes.isHurrying(), true)
  knes.stopAce()
  assert.equal(knes.isHurrying(), false)
  assert.equal(knes.aceStage(), 'READY')
  knes.setFastForward(false)
})

test('a tape with nothing we know on it is refused by name', () => {
  assert.match(knes.loadTape('odd.r08', new Int8Array(3)), /pairs of bytes/)
  assert.match(knes.loadTape('empty.r08', new Int8Array(100)), /^empty\.r08 is not a tape/)
  assert.equal(knes.runAce(knes.aceCount() + 1, ''), false)
})

test('a text keeps what the game has letters for', () => {
  assert.equal(knes.aceCleanText('zażółć! 12?'), 'ZA! 12')
})

test('the page about the exploit reads bytes as the emulator does', async () => {
  const { instructionAt, lengthOf, read } = await import(at('build/site/bytes.js'))
  const source = readFileSync(at('../knes-emulator/src/main/kotlin/knes/emulator/CpuInfo.kt'), 'utf8')
  const known = [...source.matchAll(/setOp\(INS_(\w+), (0x\w+), ADDR_\w+, (\d)/g)]
  assert.ok(known.length > 200)
  for (const [, name, opcode, length] of known) {
    assert.deepEqual([instructionAt(Number(opcode)), lengthOf(Number(opcode))], [name, Number(length)], opcode)
  }
  for (let opcode = 0; opcode < 256; opcode++) assert.match(read([opcode, 0x87, 0]).words, /\.$/)

  assert.equal(read([0x20, 0x17, 0x19]).code, 'JSR $1917')
  assert.equal(read([0x0f, 0x72, 0x1f]).code, 'SLO $1F72')
  assert.equal(0x1806 + 0xb3 - 0x100, 0x17b9)
})

test('the seven presses the page shows are those of the tape', async () => {
  const { ENDING } = await import(at('build/site/toy.js'))
  assert.equal(knes.loadRom(demo()), true)
  const tape = new Uint8Array(knes.aceTape(0, '').buffer)
  assert.deepEqual([...tape.slice(2 * knes.aceGlitchAt(), 2 * knes.aceGlitchAt() + 14)], ENDING.flat())
})

// The game itself is not in the repository, so this runs only where somebody has put it.
const SMB = new URL('../../../../roms/smb.nes', import.meta.url)

test('every program gets into Super Mario Bros.', { skip: !existsSync(SMB) }, async () => {
  const todo = [...Array(knes.aceCount()).keys()]
  const failures = []
  const workers = Math.ceil(availableParallelism() / 2)
  await Promise.all(Array.from({ length: workers }, async () => {
    while (todo.length) {
      const index = todo.shift()
      const stage = await new Promise((resolve, reject) => {
        const worker = new Worker(new URL('ace-worker.mjs', import.meta.url), { workerData: { rom: SMB.href, index } })
        worker.once('message', resolve)
        worker.once('error', reject)
      })
      if (stage !== 'DONE') failures.push(`${knes.aceTitle(index)}: ${stage}`)
    }
  }))
  assert.deepEqual(failures, [])
})

test('the guided tour says what the console has in its memory', { skip: !existsSync(SMB) }, async () => {
  const { STOPS } = await import(at('build/site/tour.js'))
  // What the words at each stop claim: the list, the brick number, the state, the sounds, the task.
  const claims = [
    { 0x7be: 0x17 },
    { 0x300: 62, 0x3ee: 1, 0x117: 0x28, 0x118: 0x0f, 0x119: 0x72, 0x11a: 0x1f, 0x11b: 0x40 },
    { 0x300: 86, 0x3ee: 0x47 },
    { 0x3ee: 0x47 },
    { 0x3ee: 0x46, 0x6d: 3 },
    { 0x7bd: 0x20, 0x7be: 0x17, 0x7bf: 0x19 },
    { 0x1d: 0x40, 0x772: 3 },
    { 0x7bd: 0x20, 0x7be: 0x17, 0x7bf: 0x19, 0x772: 6 },
  ]
  assert.equal(claims.length, STOPS.length)
  assert.equal(knes.loadRom(new Int8Array(readFileSync(SMB))), true)
  while (knes.aceStage() !== 'READY') knes.runFrame()
  assert.equal(knes.runAce(0, ''), true)
  STOPS.forEach(({ at: stop, title }, i) => {
    while (knes.acePosition() < stop) assert.equal(knes.runFrame(), true)
    const ram = new Uint8Array(knes.consoleRam().buffer)
    for (const [address, value] of Object.entries(claims[i])) assert.equal(ram[address], value, `${title}, ${Number(address).toString(16)}`)
  })
})
