import type { Accent, Heard, Tutor, Utterance, VoiceSource } from './types'

let currentAudio: HTMLAudioElement | null = null
let currentUrl: string | null = null
let speakId = 0
let voiceWarned = false
// how far the latest beat of a debate or group discussion got before it ended or was stopped
let beat: Heard = { heard: 0, cut: false }

export function stopSpeaking() {
  speakId++
  if (currentAudio) {
    currentAudio.pause()
    currentAudio = null
  }
  if (currentUrl) {
    URL.revokeObjectURL(currentUrl)
    currentUrl = null
  }
  if ('speechSynthesis' in window) speechSynthesis.cancel()
}

/** Lets the "voice failed" notice show again, e.g. after the learner pressed Test voice. */
export function resetVoiceWarning() {
  voiceWarned = false
}

export type SpeakContext = {
  source: VoiceSource
  tutor: Tutor
  /** the speaker's place in a group, so that two people of one gender still get different browser voices */
  slot?: number
  /** the accent to aim for; only the browser's voices and the OpenAI voice can follow it */
  accent?: Accent
  /** Fetches the tutor's voice from the server (Groq or OpenAI). */
  fetchAudio: (text: string, slow: boolean, source: 'groq' | 'openai') => Promise<Blob>
  onStatus: (status: string) => void
  onNotice: (message: string) => void
}

/**
 * Says the text in the tutor's voice and resolves when it has finished (or was superseded by a newer call).
 * A failing cloud voice falls back to the browser's own voice, with one notice.
 */
export async function speak(text: string, slow: boolean, ctx: SpeakContext): Promise<void> {
  stopSpeaking()
  await sayOne(text, slow, ctx, speakId, null)
}

/**
 * Plays the lines of one beat one after another, each in its speaker's voice. The cloud audio of every line is
 * requested up front, so there is no gap between speakers. Stops when anything else starts or stops speech.
 *
 * @param onIndex called with a line's index as it starts, and with -1 once the whole beat was played
 * @param aloud   false when replies are not spoken: the lines are shown at once and count as heard
 */
export async function playBeat(
  utterances: Utterance[],
  ctxFor: (speakerId: string) => SpeakContext,
  onIndex: (i: number) => void,
  aloud: boolean,
): Promise<void> {
  stopSpeaking()
  const mine = speakId
  if (!aloud) {
    utterances.forEach((_, i) => onIndex(i))
    beat = { heard: utterances.length, cut: false }
    onIndex(-1)
    return
  }
  beat = { heard: 0, cut: false }
  const contexts = utterances.map((u) => ctxFor(u.speaker))
  const audio = utterances.map((u, i) => {
    const source = contexts[i].source
    // a failure is kept as a value: it is dealt with when that line's turn comes
    return source === 'browser' ? null : contexts[i].fetchAudio(u.text, false, source).catch((e: unknown) => e as Error)
  })
  for (let i = 0; i < utterances.length; i++) {
    if (mine !== speakId) return
    beat = { heard: i + 1, cut: true }
    onIndex(i)
    await sayOne(utterances[i].text, false, contexts[i], mine, audio[i])
    if (mine !== speakId) return // stopped part-way: this line stays marked as cut
    beat = { heard: i + 1, cut: false }
  }
  onIndex(-1)
}

/** How much of the latest beat was played: the lines that started, and whether the last of them was cut off. */
export function beatProgress(): Heard {
  return { ...beat }
}

/**
 * One line, in the cloud voice or the browser's.
 *
 * @param mine    the speech this line belongs to; it is dropped as soon as a newer one has started
 * @param fetched the line's cloud audio when it was requested ahead (a beat), or null to request it now
 */
async function sayOne(text: string, slow: boolean, ctx: SpeakContext, mine: number, fetched: Promise<Blob | Error> | null): Promise<void> {
  if (ctx.source !== 'browser') {
    try {
      ctx.onStatus('Speaking…')
      const blob = await (fetched ?? ctx.fetchAudio(text, slow, ctx.source))
      if (blob instanceof Error) throw blob
      if (mine !== speakId) return // a newer utterance superseded this one
      currentUrl = URL.createObjectURL(blob)
      const audio = new Audio(currentUrl)
      currentAudio = audio
      await new Promise<void>((resolve, reject) => {
        audio.onended = () => resolve()
        audio.onpause = () => resolve() // stopped by stopSpeaking
        audio.onerror = () => reject(new Error('audio decode'))
        audio.play().catch(reject)
      })
      if (mine === speakId) ctx.onStatus('')
      return
    } catch (e) {
      if (mine !== speakId) return
      const error = e as Error
      if (/NotAllowedError|gesture|interact/i.test(`${error.name} ${error.message}`)) {
        ctx.onNotice('🔇 The browser blocked autoplay – tap 🔊 replay once.')
        ctx.onStatus('')
        return
      }
      if (!voiceWarned) {
        voiceWarned = true
        const label = ctx.source === 'groq' ? 'Groq' : 'OpenAI'
        const terms = ctx.source === 'groq' && /terms|accept|model_terms_required|403/i.test(error.message)
        ctx.onNotice(
          (terms
            ? '⚠️ The Groq voice needs a one-time terms acceptance: open the voice model in the Groq console playground, accept, then try again. '
            : `⚠️ ${label} voice failed (${error.message}). `) + 'Using the browser voice for now.',
        )
      }
    }
  }
  if (!('speechSynthesis' in window)) {
    ctx.onStatus('')
    return
  }
  await new Promise<void>((resolve) => {
    const utterance = new SpeechSynthesisUtterance(text)
    const indian = ctx.accent !== 'neutral'
    utterance.lang = indian ? 'en-IN' : 'en-US'
    utterance.rate = slow ? 0.7 : 0.95
    const voice = pickBrowserVoice(ctx.tutor.gender, ctx.slot ?? 0, indian)
    if (ctx.slot) utterance.pitch = [1, 0.85, 1.15][ctx.slot % 3]
    if (voice) utterance.voice = voice
    const done = () => {
      if (mine === speakId) ctx.onStatus('')
      resolve()
    }
    utterance.onend = done
    utterance.onerror = done
    ctx.onStatus('Speaking (browser voice)…')
    speechSynthesis.cancel()
    speechSynthesis.speak(utterance)
  })
}

/**
 * The device's best voice for a speaker. With `indian`, an Indian English voice wins over everything else when the
 * device has one; a device without one falls back to its other English voices.
 */
function pickBrowserVoice(gender: 'f' | 'm', slot: number, indian: boolean): SpeechSynthesisVoice | null {
  const voices = speechSynthesis.getVoices().filter((v) => /^en/i.test(v.lang))
  if (!voices.length) return null
  const female = /zira|heera|hazel|susan|aria|jenny|sonia|neerja|samantha|karen|moira|tessa|female|woman|libby|emma|ava|michelle|natasha/i
  const male = /david|mark|ravi|prabhat|george|ryan|guy|daniel|alex|fred|male|man\b|thomas|william|christopher|brian|andrew/i
  const want = gender === 'f' ? female : male
  const avoid = gender === 'f' ? male : female
  const score = (v: SpeechSynthesisVoice) =>
    (want.test(v.name) ? 4 : 0) +
    (avoid.test(v.name) ? -4 : 0) +
    (/natural|online|neural/i.test(v.name) ? 2 : 0) +
    (/en[-_]IN/i.test(v.lang) || /india/i.test(v.name) ? (indian ? 10 : -1) : 0)
  const ranked = voices.sort((a, b) => score(b) - score(a))
  // an Indian voice of the other gender still beats a foreign one of the right gender
  const top = score(ranked[0])
  const matching = ranked.filter((v) => want.test(v.name) && !avoid.test(v.name) && (!indian || top < 6 || score(v) >= 6))
  return matching.length ? matching[slot % matching.length] : ranked[0]
}

// voices load asynchronously in some browsers; asking once makes them available by the first reply
if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
  speechSynthesis.getVoices()
  speechSynthesis.onvoiceschanged = () => speechSynthesis.getVoices()
}
