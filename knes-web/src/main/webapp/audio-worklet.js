// Plays what player.js sends, on the audio thread.
//
// The console and the sound card run on different clocks, so the queue would slowly run
// dry or pile up. Reading it up to half a percent faster or slower, too little to hear,
// keeps it at the same length instead.

const TARGET = 2205 // frames to keep queued: 50 ms
const CAPACITY = 8820
const MAX_BEND = 0.005

class KnesAudio extends AudioWorkletProcessor {
  constructor(options) {
    super()
    this.step = options.processorOptions.sampleRate / sampleRate
    this.samples = new Float32Array(CAPACITY * 2)
    this.read = 0 // in frames, with a fraction
    this.queued = 0
    this.playing = false
    this.port.onmessage = ({ data }) => this.enqueue(data)
  }

  enqueue(chunk) {
    const frames = chunk.length / 2
    if (this.queued + frames > CAPACITY - 2) {
      // Far too late already: start again from here.
      this.queued = 0
    }
    let write = (Math.floor(this.read) + Math.ceil(this.queued)) % CAPACITY
    for (let i = 0; i < chunk.length; i += 2) {
      this.samples[2 * write] = chunk[i]
      this.samples[2 * write + 1] = chunk[i + 1]
      write = (write + 1) % CAPACITY
    }
    this.queued += frames
  }

  process(_, [output]) {
    const left = output[0]
    const right = output[1] ?? left
    if (!this.playing && this.queued < TARGET) return true
    this.playing = true

    const off = (this.queued - TARGET) / TARGET
    const step = this.step * (1 + Math.max(-1, Math.min(1, off)) * MAX_BEND)
    for (let i = 0; i < left.length; i++) {
      if (this.queued < 2) {
        // Ran dry. The rest of the block stays silent; wait for a full queue again.
        this.playing = false
        break
      }
      const at = Math.floor(this.read)
      const next = (at + 1) % CAPACITY
      const t = this.read - at
      left[i] = this.samples[2 * at] * (1 - t) + this.samples[2 * next] * t
      right[i] = this.samples[2 * at + 1] * (1 - t) + this.samples[2 * next + 1] * t
      this.read = (this.read + step) % CAPACITY
      this.queued -= step
    }
    return true
  }
}

registerProcessor('knes-audio', KnesAudio)
