import type { Extra, Feedback, FeedbackOptions, FocusView, GradeKey, SayMode, Turn } from './types'
import { Lookup } from './Lookup'
import type { LookupRequest } from './Lookup'
import { Bar, Say, cap } from './ui'

export type LastTurn = { feedback: Feedback; extra: Extra; missed: string[] }

const GRADE_KEYS: GradeKey[] = ['grammar', 'vocabulary', 'coherence', 'pronunciation', 'fluency']

export function averages(turns: Turn[]): Partial<Record<GradeKey, string>> {
  const out: Partial<Record<GradeKey, string>> = {}
  for (const k of GRADE_KEYS) {
    const values = turns.map((t) => t.grades[k]).filter((x): x is number => x != null)
    if (values.length) out[k] = (values.reduce((a, b) => a + b, 0) / values.length).toFixed(1)
  }
  return out
}

type Props = {
  focus: FocusView
  last: LastTurn | null
  turns: Turn[]
  options: FeedbackOptions
  /** whether the OpenAI audio model is listening to recordings */
  pronOn: boolean
  /** an exam, a level check, a debate or a group discussion is running: feedback is held back until the end */
  dimmed: boolean
  /** the learner's level, for the word lookup */
  level: string
  /** the learner's own language, for the word lookup */
  lang: string
  /** a word tapped in the chat */
  lookup: LookupRequest | null
  /** an exam or a level check is running: the word lookup is off as well */
  lookupOff: boolean
  /** how looked-up words can be said back and checked; null when they cannot */
  sayCheck: SayMode | null
}

export function SidePanel({ focus, last, turns, options, pronOn, dimmed, level, lang, lookup, lookupOff, sayCheck }: Props) {
  const r = last?.feedback
  const extra = last?.extra
  const grades = {
    grammar: r?.grades?.grammar,
    vocabulary: r?.grades?.vocabulary,
    coherence: r?.grades?.coherence,
    pronunciation: extra?.pron?.pronunciation,
    fluency: extra?.fluency?.score,
  }
  const avg = averages(turns)
  const errors = r?.errors ?? []
  const wordChoice = r?.word_choice ?? []
  const showBetter = options.better || options.construction

  return (
    <aside>
      <Lookup request={lookup} level={level} lang={lang} off={lookupOff} sayCheck={sayCheck} />
      <div className={dimmed ? 'feedback dimmed' : 'feedback'} aria-hidden={dimmed}>
      <section>
        <h3>Working on</h3>
        <div className="card">
          {!focus.focus.length && !focus.improved.length && 'No clear weak points yet – keep talking.'}
          {focus.focus.map((f) => (
            <div className="err" key={f.group + f.label}>
              <span className="tag">{f.group}</span>
              {f.label}
              {f.clean > 0 && (
                <span className="exp inline">
                  ✓ {f.clean} clean turn{f.clean > 1 ? 's' : ''}
                </span>
              )}
            </div>
          ))}
          {focus.improved.length > 0 && <div className="exp good">👏 Improved: {focus.improved.join(', ')}</div>}
        </div>
      </section>

      <section>
        <h3>This turn</h3>
        <div className="card">
          {GRADE_KEYS.map((k) => (
            <Bar key={k} label={cap(k)} value={grades[k]} />
          ))}
          <div className="exp">
            {r?.grade_note}
            {r?.etiquette?.score != null && ` · Etiquette ${r.etiquette.score}/10: ${r.etiquette.note ?? ''}`}
          </div>
        </div>
      </section>

      <section>
        <h3>Mistakes</h3>
        <div className="card">
          {!last && "Speak and I'll flag your mistakes here."}
          {last && !errors.length && <span className="good">✓ No mistakes this turn.</span>}
          {errors.map((e, i) => (
            <div className="err" key={i}>
              <span className="tag">{e.type}</span>
              <span className="orig">{e.original}</span> → <span className="fix">{e.corrected}</span>
              <Say text={e.corrected} slow={false} />
              <div className="exp">{e.why}</div>
            </div>
          ))}
        </div>
      </section>

      {showBetter && (
        <section>
          <h3>Say it better</h3>
          <div className="card">
            {!last && '—'}
            {last && !(options.better && (r?.improved?.natural || r?.improved?.advanced)) && !(options.construction && r?.construction_tip) &&
              'That was already natural. 👍'}
            {options.better && r?.improved?.natural && (
              <div>
                <span className="tag">natural</span>
                {r.improved.natural}
                <Say text={r.improved.natural} slow={false} />
              </div>
            )}
            {options.better && r?.improved?.advanced && (
              <div className="gap">
                <span className="tag">next level</span>
                {r.improved.advanced}
                <Say text={r.improved.advanced} slow={false} />
              </div>
            )}
            {options.construction && r?.construction_tip && <div className="exp gap">🏗️ {r.construction_tip}</div>}
          </div>
        </section>
      )}

      {options.wordChoice && (
        <section>
          <h3>Word choice</h3>
          <div className="card">
            {!last && '—'}
            {last && !wordChoice.length && 'Good word choices. 👍'}
            {wordChoice.map((w, i) => (
              <div className="err" key={i}>
                <span className="used">{w.used}</span> → <span className="fix">{w.better}</span>
                <Say text={w.better} slow={false} />
                <div className="exp">{w.why}</div>
              </div>
            ))}
          </div>
        </section>
      )}

      <section>
        <h3>Pronunciation</h3>
        <div className="card pron">
          <PronunciationCard last={last} pronOn={pronOn} pronFix={options.pronFix} />
        </div>
      </section>

      {options.newWords && (
        <section>
          <h3>New words</h3>
          <div className="card">{r?.new_words?.length ? r.new_words.join(' · ') : '—'}</div>
        </section>
      )}

      <section>
        <h3>Session average</h3>
        <div className="card">
          {!turns.length && 'No turns yet.'}
          {turns.length > 0 && (
            <>
              {turns.length} turn{turns.length === 1 ? '' : 's'}
              {GRADE_KEYS.filter((k) => avg[k]).map((k) => (
                <span key={k}>
                  {' · '}
                  {cap(k).slice(0, 4)} <b>{avg[k]}</b>
                </span>
              ))}
            </>
          )}
        </div>
      </section>
      </div>
    </aside>
  )
}

function PronunciationCard({ last, pronOn, pronFix }: { last: LastTurn | null; pronOn: boolean; pronFix: boolean }) {
  if (!last) {
    return (
      <>
        {pronOn
          ? 'Waiting for your first recording…'
          : 'Delivery is measured on your device; likely mispronounced words are inferred from the transcript. Add an OpenAI key for full sound-level listening.'}
      </>
    )
  }
  const { feedback, extra, missed } = last
  const p = extra.pron
  const d = extra.delivery
  const guesses = (feedback.pronunciation_guess ?? []).filter(
    (g) => g.heard && g.meant && g.heard.toLowerCase() !== g.meant.toLowerCase(),
  )
  const nothing = !p && !guesses.length && !missed.length && !d
  return (
    <>
      {p && (
        <>
          <div>
            Clarity <b>{p.pronunciation}/10</b> · Intonation <b>{p.intonation}/10</b>
          </div>
          {!!p.issues?.length && (
            <ul>
              {p.issues.map((issue, i) => (
                <li key={i}>
                  <b className="warn">{issue.word}</b> – {issue.heard}
                  {pronFix && <Say text={issue.word} />}
                  <br />
                  <span className="exp">💡 {issue.tip}</span>
                </li>
              ))}
            </ul>
          )}
          {p.praise && <div className="exp">👏 {p.praise}</div>}
        </>
      )}
      {!p && extra.fluency && pronOn && "The pronunciation model didn't respond this turn."}
      {(guesses.length > 0 || missed.length > 0) && (
        <div className={p ? 'divided' : ''}>
          <b>Likely mispronounced</b> <span className="exp">(from what the speech recogniser heard)</span>
          <ul>
            {guesses.map((g, i) => (
              <li key={`g${i}`}>
                heard <span className="used">{g.heard}</span> → meant <b>{g.meant}</b>
                {pronFix && <Say text={g.meant} />} <span className="exp">{g.sound}</span>
              </li>
            ))}
            {missed.map((w) => (
              <li key={`m${w}`}>
                drill word not recognised: <b>{w}</b>
                {pronFix && <Say text={w} />}
              </li>
            ))}
          </ul>
        </div>
      )}
      {d && (
        <div className="exp divided">
          <b className="strong">Delivery</b> (measured) · {d.articulation_wpm} wpm · {d.pauses} pauses
          {d.long_pauses ? ` (${d.long_pauses} long)` : ''} · pitch range {d.pitch_range_semitones} st
          {d.intonation != null && (
            <>
              {' '}
              · intonation <b>{d.intonation}/10</b>
            </>
          )}
          {d.notes.length > 0 && (
            <ul>
              {d.notes.map((note) => (
                <li key={note}>{note}</li>
              ))}
            </ul>
          )}
        </div>
      )}
      {nothing && 'Typed turns are not checked for pronunciation – hold the mic to speak.'}
    </>
  )
}
