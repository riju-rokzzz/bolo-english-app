import type { Delivery, Fluency } from './types'

type WebkitWindow = Window & { webkitAudioContext?: typeof AudioContext }

let audioCtx: AudioContext | null = null

/** Decodes a recording and resamples it to 16 kHz mono 16-bit WAV, the format the speech services want. */
export async function toWav16k(blob: Blob): Promise<{ wav: ArrayBuffer; samples: Float32Array; rate: number }> {
  const Ctx = window.AudioContext ?? (window as WebkitWindow).webkitAudioContext
  if (!Ctx) throw new Error('This browser cannot process audio.')
  audioCtx = audioCtx ?? new Ctx()
  const decoded = await audioCtx.decodeAudioData(await blob.arrayBuffer())
  const rate = 16000
  const length = Math.ceil(decoded.duration * rate)
  const offline = new OfflineAudioContext(1, length, rate)
  const source = offline.createBufferSource()
  source.buffer = decoded
  source.connect(offline.destination)
  source.start()
  const samples = (await offline.startRendering()).getChannelData(0)

  const wav = new ArrayBuffer(44 + samples.length * 2)
  const view = new DataView(wav)
  const text = (offset: number, s: string) => [...s].forEach((c, i) => view.setUint8(offset + i, c.charCodeAt(0)))
  text(0, 'RIFF')
  view.setUint32(4, 36 + samples.length * 2, true)
  text(8, 'WAVE')
  text(12, 'fmt ')
  view.setUint32(16, 16, true)
  view.setUint16(20, 1, true)
  view.setUint16(22, 1, true)
  view.setUint32(24, rate, true)
  view.setUint32(28, rate * 2, true)
  view.setUint16(32, 2, true)
  view.setUint16(34, 16, true)
  text(36, 'data')
  view.setUint32(40, samples.length * 2, true)
  for (let i = 0; i < samples.length; i++) {
    const s = Math.max(-1, Math.min(1, samples[i]))
    view.setInt16(44 + i * 2, s < 0 ? s * 0x8000 : s * 0x7fff, true)
  }
  return { wav, samples, rate }
}

/**
 * Signal analysis of the learner's delivery, done on the device: speaking rate, pauses, pitch movement and
 * loudness variation. It costs nothing and works without any pronunciation model.
 */
export function analyzeDelivery(x: Float32Array, rate: number, text: string): Delivery {
  const hop = Math.round(rate * 0.02)
  const win = Math.round(rate * 0.04)
  const n = Math.max(0, Math.floor((x.length - win) / hop))
  const rms = new Float32Array(n)
  const f0 = new Float32Array(n)
  for (let i = 0; i < n; i++) {
    let s = 0
    const o = i * hop
    for (let j = 0; j < win; j++) s += x[o + j] * x[o + j]
    rms[i] = Math.sqrt(s / win)
  }
  const sorted = Array.from(rms).sort((a, b) => a - b)
  const noise = sorted[Math.floor(n * 0.1)] || 0
  const peak = sorted[Math.floor(n * 0.95)] || 0
  const threshold = Math.max(noise * 3, peak * 0.12, 0.004)
  const voiced = Array.from(rms, (r) => r > threshold)

  // pitch by normalised autocorrelation, 70–400 Hz
  const minLag = Math.round(rate / 400)
  const maxLag = Math.round(rate / 70)
  for (let i = 0; i < n; i++) {
    if (!voiced[i]) continue
    const o = i * hop
    let best = 0
    let bestLag = 0
    let e0 = 0
    for (let j = 0; j < win; j++) e0 += x[o + j] * x[o + j]
    if (e0 < 1e-6) continue
    for (let lag = minLag; lag <= maxLag; lag++) {
      let c = 0
      let e1 = 0
      for (let j = 0; j < win - lag; j++) {
        c += x[o + j] * x[o + j + lag]
        e1 += x[o + j + lag] * x[o + j + lag]
      }
      const r = c / Math.sqrt(e0 * e1 + 1e-9)
      if (r > best) {
        best = r
        bestLag = lag
      }
    }
    if (best > 0.6 && bestLag) f0[i] = rate / bestLag
  }

  // pauses: runs of silence of 300 ms or more, ignoring the lead-in and the tail
  const first = voiced.indexOf(true)
  const last = voiced.lastIndexOf(true)
  const pauses: number[] = []
  let run = 0
  if (first >= 0) {
    for (let i = first; i <= last; i++) {
      if (!voiced[i]) run++
      else {
        if (run * 0.02 >= 0.3) pauses.push(run * 0.02)
        run = 0
      }
    }
  }
  const speechFrames = first >= 0 ? voiced.slice(first, last + 1).filter(Boolean).length : 0
  const speechSec = speechFrames * 0.02
  const totalSec = Math.max(0.02, (last - first + 1) * 0.02)
  const words = (text || '').trim().split(/\s+/).filter(Boolean).length
  const wpm = Math.round(words / (totalSec / 60))
  const articulation = Math.round(words / (Math.max(speechSec, 0.5) / 60))

  // pitch statistics in semitones
  const pitches = Array.from(f0).filter((v) => v > 0)
  let pitchMedian = 0
  let pitchRange = 0
  let pitchStd = 0
  if (pitches.length > 10) {
    const st = pitches.map((v) => 12 * Math.log2(v / 100)).sort((a, b) => a - b)
    const q = (p: number) => st[Math.floor((st.length - 1) * p)]
    pitchMedian = Math.round(100 * Math.pow(2, q(0.5) / 12))
    pitchRange = +(q(0.9) - q(0.1)).toFixed(1)
    const mean = st.reduce((a, b) => a + b, 0) / st.length
    pitchStd = +Math.sqrt(st.reduce((a, b) => a + (b - mean) ** 2, 0) / st.length).toFixed(1)
  }

  // loudness dynamics over voiced frames, a proxy for stress and emphasis
  const db: number[] = []
  for (let i = 0; i < n; i++) if (voiced[i]) db.push(20 * Math.log10(rms[i] + 1e-6))
  const dbMean = db.reduce((a, b) => a + b, 0) / Math.max(db.length, 1)
  const dbStd = +Math.sqrt(db.reduce((a, b) => a + (b - dbMean) ** 2, 0) / Math.max(db.length, 1)).toFixed(1)

  const intonation =
    pitches.length > 10 ? (pitchStd < 1.2 ? 3 : pitchStd < 2 ? 5 : pitchStd < 3 ? 7 : pitchStd < 5 ? 9 : 8) : null
  const longPauses = pauses.filter((p) => p >= 1).length
  const pauseRate = pauses.length / (totalSec / 60)
  const notes: string[] = []
  if (intonation != null && intonation <= 4) notes.push('quite flat / monotone – vary your pitch to show emphasis')
  if (intonation != null && intonation >= 8) notes.push('lively, expressive intonation')
  if (longPauses >= 2) notes.push(`${longPauses} long pauses (≥1 s) – you are searching for words`)
  else if (pauseRate > 12) notes.push('many short pauses – speech is choppy')
  else if (pauses.length <= 2 && words > 12) notes.push('smooth, continuous delivery')
  if (articulation > 190) notes.push('rushing – slow down and articulate')
  if (articulation < 95 && words > 6) notes.push('slow articulation – aim for a steadier flow')
  if (dbStd < 2.5 && words > 8) notes.push('very even loudness – stress key words more')

  return {
    wpm,
    articulation_wpm: articulation,
    speech_ratio: +(speechSec / totalSec).toFixed(2),
    pauses: pauses.length,
    long_pauses: longPauses,
    longest_pause_s: +Math.max(0, ...pauses).toFixed(1),
    pitch_median_hz: pitchMedian,
    pitch_range_semitones: pitchRange,
    pitch_variation: pitchStd,
    loudness_variation_db: dbStd,
    intonation,
    notes,
  }
}

export function fluencyScore(text: string, duration: number, d: Delivery | null, strict: string): Fluency {
  const words = text.trim().split(/\s+/).filter(Boolean)
  const fillers = (text.match(/\b(um+|uh+|erm+|hmm+|like,|you know,|basically,|actually,)\b/gi) || []).length
  const wpm = d?.wpm || Math.round(words.length / (duration / 60))
  let score = 10
  if (d) {
    score -= Math.min(3, d.long_pauses)
    if (d.pauses / (duration / 60) > 12) score -= 1
    if (d.speech_ratio < 0.55 && words.length > 6) score -= 1
  }
  if (wpm < 60) score -= 4
  else if (wpm < 90) score -= 2
  else if (wpm < 110) score -= 1
  if (wpm > 200) score -= 2
  else if (wpm > 175) score -= 1
  score -= Math.min(4, fillers)
  if (strict === 'strict') {
    if (words.length < 12) score -= 2
    if (wpm < 100) score -= 1
  }
  if (words.length < 4) score = Math.min(score, 5)
  return { score: Math.max(1, score), wpm, fillers, duration: +duration.toFixed(1) }
}
