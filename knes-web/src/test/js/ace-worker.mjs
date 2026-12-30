// One console for knes.test.mjs: the module has only one, and a program needs a minute of its time.

import { readFileSync } from 'node:fs'
import { parentPort, workerData } from 'node:worker_threads'

const knes = await import(new URL('../../../build/site/knes.js', import.meta.url))

function until(stages, frames) {
  while (!stages.includes(knes.aceStage()) && frames-- > 0) {
    if (!knes.runFrame()) return 'CRASHED'
    knes.takeAudio()
  }
  return knes.aceStage()
}

knes.loadRom(new Int8Array(readFileSync(new URL(workerData.rom))))
until(['READY'], 100)
knes.runAce(workerData.index, 'HELLO FROM NODE')
let stage = until(['DONE', 'FAILED'], 3700)
if (stage === 'DONE') stage = until(['FAILED'], 300) // it should also keep running
parentPort.postMessage(stage)
