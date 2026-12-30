import { CenterCut, MonoCheck } from './centercut.js'

registerProcessor('voice', class extends AudioWorkletProcessor {
  constructor() {
    super()
    this.cut = new CenterCut(sampleRate)
    this.check = new MonoCheck(sampleRate)
    this.target = 0
    this.mono = false
    this.port.onmessage = ({ data }) => {
      if ('amount' in data) this.target = data.amount
      if (data.song) { this.check.reset(); this.mono = false }
    }
  }

  process([input], [output]) {
    const [left, right] = output
    if (input.length) { left.set(input[0]); right.set(input[1] ?? input[0]) }
    if (input.length && this.target > 0) {
      const mono = this.check.add(left, right)
      if (mono !== null) { this.mono = mono; this.port.postMessage({ mono }) }
    }
    this.cut.process(left, right, this.mono ? 0 : this.target)
    return true
  }
})
