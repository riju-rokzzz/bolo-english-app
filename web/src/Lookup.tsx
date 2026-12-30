import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { api } from './api'
import type { SayMode, WordEntry } from './types'
import { SayCheck } from './SayCheck'
import { Say } from './ui'

/** A word the learner tapped in the chat; `n` changes with every tap, so the same word can be asked for twice. */
export type LookupRequest = { word: string; context?: string; n: number }

type State =
  | { status: 'idle' }
  | { status: 'loading'; word: string }
  | { status: 'done'; entry: WordEntry }
  | { status: 'error'; message: string }

type Props = {
  request: LookupRequest | null
  level: string
  /** the learner's own language from Settings ('none' for English only); the entry is translated into it */
  lang: string
  /** an exam or a level check is running: no help until it is over */
  off: boolean
  /** how the word and its example can be said back and checked; null when they cannot */
  sayCheck: SayMode | null
}

/** The "Look up a word" card: how a word is said and what it means, without leaving the conversation. */
export function Lookup({ request, level, lang, off, sayCheck }: Props) {
  const [text, setText] = useState('')
  const [state, setState] = useState<State>({ status: 'idle' })
  // entries already fetched in this session, so looking a word up again costs nothing
  const cache = useRef(new Map<string, WordEntry>())
  // only the latest lookup may show its result
  const latest = useRef(0)
  const section = useRef<HTMLElement>(null)

  const run = async (raw: string, context?: string) => {
    const word = raw.trim().replace(/\s+/g, ' ')
    if (!word) return
    const mine = ++latest.current
    const key = `${level}|${lang}|${word.toLowerCase()}|${context ?? ''}`
    const known = cache.current.get(key)
    if (known) {
      setState({ status: 'done', entry: known })
      return
    }
    setState({ status: 'loading', word })
    try {
      const entry = await api.lookup(word, level, context)
      cache.current.set(key, entry)
      if (mine === latest.current) setState({ status: 'done', entry })
    } catch (e) {
      if (mine === latest.current) setState({ status: 'error', message: e instanceof Error ? e.message : String(e) })
    }
  }

  // a word tapped in the chat
  const runRef = useRef(run)
  runRef.current = run
  useEffect(() => {
    if (!request || off) return
    setText(request.word)
    section.current?.scrollIntoView({ block: 'nearest' })
    void runRef.current(request.word, request.context)
  }, [request, off])

  const submit = (e: FormEvent) => {
    e.preventDefault()
    void run(text)
  }
  const entry = state.status === 'done' ? state.entry : null

  return (
    <section ref={section} className="lookup">
      <h3>Look up a word</h3>
      <div className="card">
        {off ? (
          'Word help is off during a test. It comes back when the test is over.'
        ) : (
          <>
            <form className="lookup-form" onSubmit={submit}>
              <input
                aria-label="Word to look up"
                placeholder="Type a word, or tap one in the chat"
                maxLength={60}
                autoCapitalize="none"
                autoComplete="off"
                spellCheck={false}
                value={text}
                onChange={(e) => setText(e.target.value)}
              />
              <button type="submit" disabled={!text.trim() || state.status === 'loading'}>
                Look up
              </button>
            </form>
            <div aria-live="polite">
              {state.status === 'loading' && <div className="exp gap">Looking up “{state.word}”…</div>}
              {state.status === 'error' && <div className="form-error gap">{state.message}</div>}
              {entry && !entry.found && (
                <div className="gap">
                  “{entry.word}” does not look like an English word.
                  {entry.suggestion && (
                    <>
                      {' '}
                      Did you mean{' '}
                      <button
                        type="button"
                        className="link"
                        onClick={() => {
                          setText(entry.suggestion!)
                          void run(entry.suggestion!)
                        }}
                      >
                        {entry.suggestion}
                      </button>
                      ?
                    </>
                  )}
                </div>
              )}
              {entry?.found && (
                <div className="entry">
                  <div>
                    <b className="headword">{entry.word}</b>
                    {entry.part && <span className="tag">{entry.part}</span>}
                  </div>
                  {(entry.respelling || entry.ipa) && (
                    <div className="sounds">
                      {entry.respelling && <b>{entry.respelling}</b>}
                      {entry.respelling && entry.ipa && ' · '}
                      {entry.ipa}
                    </div>
                  )}
                  <div className="listen">
                    <Say text={entry.word} slow={false} label="🔊 hear it" />
                    <Say text={entry.word} label="🐢 slowly" />
                  </div>
                  {sayCheck ? (
                    <SayCheck key={entry.word} target={entry.word} mode={sayCheck} />
                  ) : (
                    <div className="exp">Add a Sarvam AI key in ⚙ Settings to say the word and have it checked.</div>
                  )}
                  <div className="gap">{entry.meaning}</div>
                  {entry.translation && (
                    <div className="translation">
                      <span className="tag">{entry.translationLanguage ?? 'translation'}</span>
                      {entry.translation}
                    </div>
                  )}
                  {entry.example && (
                    <div className="exp">
                      “{entry.example}”
                      <Say text={entry.example} slow={false} />
                      {sayCheck && <SayCheck key={entry.example} target={entry.example} mode={sayCheck} label="🎤 Say the sentence" />}
                    </div>
                  )}
                  {entry.tip && <div className="exp">💡 {entry.tip}</div>}
                </div>
              )}
            </div>
          </>
        )}
      </div>
    </section>
  )
}
