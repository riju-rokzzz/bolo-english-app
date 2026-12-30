import { useEffect, useRef, useState } from 'react'
import { api } from './api'
import { toWav16k } from './audio'
import { stopSpeaking } from './speech'
import type { PronunciationCheck, SayMode, SpokenCheck } from './types'

type Result = { mode: 'sounds'; check: PronunciationCheck } | { mode: 'words'; check: SpokenCheck }

type State =
  | { status: 'idle' }
  | { status: 'recording' }
  | { status: 'checking' }
  | { status: 'done'; result: Result }
  | { status: 'error'; message: string }

/** Longest recording, so a forgotten microphone does not run on. */
const MAX_MS = 15000

async function check(mode: SayMode, wav: ArrayBuffer, target: string): Promise<Result> {
  return mode === 'sounds'
    ? { mode, check: await api.checkPronunciation(wav, target) }
    : { mode, check: await api.checkSpoken(wav, target) }
}

/**
 * "Say it": the learner says the word or sentence and it is checked. In 'sounds' mode the server's pronunciation
 * service scores every sound and names the ones that went wrong; in 'words' mode Sarvam writes down what it heard
 * and the words it did not hear are marked.
 */
export function SayCheck({ target, mode, label = '🎤 Say it' }: { target: string; mode: SayMode; label?: string }) {
  const [state, setState] = useState<State>({ status: 'idle' })
  const recorder = useRef<MediaRecorder | null>(null)
  const timer = useRef(0)
  const alive = useRef(true)

  useEffect(() => {
    alive.current = true
    return () => {
      // leaving the card mid-recording: stop the microphone and drop the recording
      alive.current = false
      window.clearTimeout(timer.current)
      if (recorder.current?.state === 'recording') recorder.current.stop()
    }
  }, [])

  const show = (next: State) => {
    if (alive.current) setState(next)
  }

  const start = async () => {
    stopSpeaking()
    let stream: MediaStream
    try {
      stream = await navigator.mediaDevices.getUserMedia({ audio: true })
    } catch {
      show({ status: 'error', message: 'The microphone is not available. Allow it for this page and try again.' })
      return
    }
    const release = () => stream.getTracks().forEach((t) => t.stop())
    if (!alive.current) return release()
    const chunks: Blob[] = []
    const rec = new MediaRecorder(stream)
    recorder.current = rec
    rec.ondataavailable = (e) => {
      if (e.data.size) chunks.push(e.data)
    }
    rec.onstop = async () => {
      release()
      window.clearTimeout(timer.current)
      if (!alive.current) return
      setState({ status: 'checking' })
      try {
        const { wav } = await toWav16k(new Blob(chunks, { type: rec.mimeType }))
        show({ status: 'done', result: await check(mode, wav, target) })
      } catch (e) {
        show({ status: 'error', message: e instanceof Error ? e.message : String(e) })
      }
    }
    rec.start()
    timer.current = window.setTimeout(() => rec.state === 'recording' && rec.stop(), MAX_MS)
    setState({ status: 'recording' })
  }

  const stop = () => {
    if (recorder.current?.state === 'recording') recorder.current.stop()
  }

  const result = state.status === 'done' ? state.result : null
  return (
    <div className="saycheck">
      {state.status === 'recording' ? (
        <button type="button" className="say recording" onClick={stop}>
          ⏹ Stop
        </button>
      ) : (
        <button type="button" className="say" onClick={() => void start()} disabled={state.status === 'checking'}>
          {result || state.status === 'error' ? '🎤 Try again' : label}
        </button>
      )}
      <span aria-live="polite">
        {state.status === 'recording' && <span className="exp"> Listening… press Stop when you are done.</span>}
        {state.status === 'checking' && <span className="exp"> Checking…</span>}
        {state.status === 'error' && <span className="form-error"> {state.message}</span>}
        {result?.mode === 'words' && <WordsHeard check={result.check} />}
        {result?.mode === 'sounds' && <SoundsHeard check={result.check} />}
      </span>
    </div>
  )
}

/** Sarvam's answer: understood, or the words it did not hear. */
function WordsHeard({ check }: { check: SpokenCheck }) {
  if (!check.heard) return <span className="exp"> Didn’t catch that. Speak a little louder and try again.</span>
  if (check.match) return <span className="heard ok"> ✓ Understood: “{check.heard}”</span>
  return (
    <span className="heard">
      {' '}
      Heard “{check.heard}”.
      {check.words.length > 1 && (
        <>
          {' '}
          Not heard:{' '}
          {check.words
            .filter((w) => !w.ok)
            .map((w, i) => (
              <b key={i} className="missed">
                {w.word}
              </b>
            ))}
        </>
      )}
    </span>
  )
}

/** The pronunciation service's answer: a score, each word marked, and the sounds to work on with a tip for each. */
function SoundsHeard({ check }: { check: PronunciationCheck }) {
  const issues = check.words.flatMap((w) => w.issues.map((issue) => ({ word: w.word, ...issue })))
  return (
    <span className="heard">
      {' '}
      <b className={check.match ? 'ok' : undefined}>
        {check.match ? '✓ Well said' : 'Score'} {check.score}/100
      </b>
      {check.words.length > 1 && (
        <span className="said-words">
          {check.words.map((w, i) => (
            <span key={i} className={w.ok ? 'ok' : 'missed'} title={`${w.score}/100`}>
              {w.word}
            </span>
          ))}
        </span>
      )}
      {issues.length > 0 && (
        <span className="sound-issues">
          {issues.map((issue, i) => (
            <span key={i} className="sound-issue">
              {check.words.length > 1 && <b>{issue.word}: </b>}
              {issue.heard === null ? (
                <>“{issue.expected}” was not heard.</>
              ) : (
                <>
                  “{issue.expected}” sounded like “{issue.heard}”.
                </>
              )}
              {issue.tip && <span className="exp"> 💡 {issue.tip}</span>}
            </span>
          ))}
        </span>
      )}
    </span>
  )
}
