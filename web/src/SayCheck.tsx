import { useEffect, useRef, useState } from 'react'
import { api } from './api'
import { toWav16k } from './audio'
import { stopSpeaking } from './speech'
import type { SpokenCheck } from './types'

type State =
  | { status: 'idle' }
  | { status: 'recording' }
  | { status: 'checking' }
  | { status: 'done'; result: SpokenCheck }
  | { status: 'error'; message: string }

/** Longest recording, so a forgotten microphone does not run on. */
const MAX_MS = 15000

/**
 * "Say it": the learner says the word or sentence, Sarvam writes down what it heard, and the words it did
 * not hear are marked. It tells whether the learner was understood, not which sound was off.
 */
export function SayCheck({ target, label = '🎤 Say it' }: { target: string; label?: string }) {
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
        show({ status: 'done', result: await api.checkSpoken(wav, target) })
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
        {result && !result.heard && <span className="exp"> Didn’t catch that. Speak a little louder and try again.</span>}
        {result?.heard && result.match && <span className="heard ok"> ✓ Understood: “{result.heard}”</span>}
        {result?.heard && !result.match && (
          <span className="heard">
            {' '}
            Heard “{result.heard}”.
            {result.words.length > 1 && (
              <>
                {' '}
                Not heard:{' '}
                {result.words
                  .filter((w) => !w.ok)
                  .map((w, i) => (
                    <b key={i} className="missed">
                      {w.word}
                    </b>
                  ))}
              </>
            )}
          </span>
        )}
      </span>
    </div>
  )
}
