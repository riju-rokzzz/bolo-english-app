import { useEffect, useState } from 'react'
import { ApiError, api } from './api'
import { averages } from './SidePanel'
import { TalkBar } from './Room'
import { GreetReportBody, greetLabel } from './Greet'
import type { Catalog, GradeKey, Keys, LevelProgress, ModeId, PlacementResult, Report, SessionDetail, SessionView, Settings, Turn, User } from './types'
import { Bar, Modal, Say, cap } from './ui'

const GRADE_KEYS: GradeKey[] = ['grammar', 'vocabulary', 'coherence', 'pronunciation', 'fluency']
const GD_SKILLS = ['initiative', 'building', 'listening', 'assertiveness', 'summary'] as const
const REPORT_TITLES: Partial<Record<ModeId, string>> = {
  exam: 'Speaking test report',
  debate: 'Debate report',
  gd: 'Group discussion report',
  greet: 'Greetings practice report',
}

// ================= Settings =================

type SettingsProps = {
  catalog: Catalog
  user: User
  settings: Settings
  keys: Keys
  onSave: (settings: Settings, keys: Keys) => void
  onTestVoice: (settings: Settings, keys: Keys) => void
  onForget: () => void
  onSignOut: () => void
  onClose: () => void
}

const TOGGLES: [keyof Settings, string][] = [
  ['allErrors', 'List every mistake (not just the main one)'],
  ['better', '"Say it better" rewrites'],
  ['wordChoice', 'Word-choice suggestions'],
  ['construction', 'Sentence-construction tips'],
  ['pron', 'Grade pronunciation from my audio'],
  ['pronFix', 'Correct pronunciation (🔊 hear the word)'],
  ['newWords', 'Teach new words'],
  ['coachCard', 'Show coaching card in the chat too'],
]

export function SettingsDialog({ catalog, user, settings, keys, onSave, onTestVoice, onForget, onSignOut, onClose }: SettingsProps) {
  const [s, setS] = useState<Settings>(settings)
  const [k, setK] = useState<Keys>(keys)
  const set = <K extends keyof Settings>(key: K, value: Settings[K]) => setS((prev) => ({ ...prev, [key]: value }))
  const text = (key: 'chat' | 'stt' | 'audio' | 'tts') => (
    <input value={s[key]} onChange={(e) => set(key, e.target.value)} spellCheck={false} />
  )

  return (
    <Modal onClose={onClose} label="Settings">
      <h2>Settings</h2>
      <p className="exp">
        Your API keys are stored only on this device. Each request carries them to the {catalog.brand.name} server, which
        passes them to the provider and does not store them.
      </p>

      <fieldset>
        <legend>Provider</legend>
        <label>
          Who powers the tutor
          <select value={s.provider} onChange={(e) => set('provider', e.target.value as Settings['provider'])}>
            {catalog.providers.map((p) => (
              <option key={p.id} value={p.id}>
                {p.label}
              </option>
            ))}
          </select>
        </label>
        <label>
          Claude API key <span className="exp">(platform.claude.com → API keys)</span>
          <input type="password" placeholder="sk-ant-..." value={k.claude} onChange={(e) => setK({ ...k, claude: e.target.value })} autoComplete="off" />
        </label>
        <label>
          Claude model
          <select value={s.claudeChat} onChange={(e) => set('claudeChat', e.target.value)}>
            {catalog.models.claude.map((m) => (
              <option key={m.id} value={m.id}>
                {m.label}
              </option>
            ))}
          </select>
        </label>
        <label>
          Groq API key <span className="exp">(free at console.groq.com → API Keys)</span>
          <input type="password" placeholder="gsk_..." value={k.groq} onChange={(e) => setK({ ...k, groq: e.target.value })} autoComplete="off" />
        </label>
        <label>
          Groq model
          <select value={s.groqChat} onChange={(e) => set('groqChat', e.target.value)}>
            {catalog.models.groq.map((m) => (
              <option key={m.id} value={m.id}>
                {m.label}
              </option>
            ))}
          </select>
        </label>
        <label>
          OpenAI API key <span className="exp">(optional unless OpenAI powers the tutor: enables natural voice and pronunciation listening)</span>
          <input type="password" placeholder="sk-..." value={k.openai} onChange={(e) => setK({ ...k, openai: e.target.value })} autoComplete="off" />
        </label>
        <label>
          Sarvam AI key <span className="exp">(optional, dashboard.sarvam.ai: adds the “Say it” check to looked-up words)</span>
          <input type="password" placeholder="sk_..." value={k.sarvam} onChange={(e) => setK({ ...k, sarvam: e.target.value })} autoComplete="off" />
        </label>
      </fieldset>

      {!!catalog.languages?.length && (
        <fieldset>
          <legend>Your language</legend>
          <label>
            Show looked-up words in
            <select value={catalog.languages.some((l) => l.id === s.myLang) ? s.myLang : 'none'} onChange={(e) => set('myLang', e.target.value)}>
              {catalog.languages.map((l) => (
                <option key={l.id} value={l.id}>
                  {l.label}
                </option>
              ))}
            </select>
          </label>
          <p className="exp">When you look up a word, its meaning is also given in this language. The conversation stays in English.</p>
        </fieldset>
      )}

      <fieldset>
        <legend>Evaluation</legend>
        <label>
          Strictness
          <select value={s.strict} onChange={(e) => set('strict', e.target.value)}>
            {Object.entries(catalog.strictLabels).map(([id, label]) => (
              <option key={id} value={id}>
                {label}
              </option>
            ))}
          </select>
        </label>
        <div className="grid2">
          {TOGGLES.map(([key, label]) => (
            <label className="toggle" key={key}>
              <input type="checkbox" checked={!!s[key]} onChange={(e) => setS((prev) => ({ ...prev, [key]: e.target.checked }))} /> {label}
            </label>
          ))}
        </div>
        <p className="exp">Choosing a mode at the top presets these; you can override any of them here.</p>
      </fieldset>

      <fieldset>
        <legend>Voice &amp; OpenAI models</legend>
        <label>
          Tutor's accent
          <select value={s.accent === 'neutral' ? 'neutral' : 'indian'} onChange={(e) => set('accent', e.target.value === 'neutral' ? 'neutral' : 'indian')}>
            <option value="indian">Indian English</option>
            <option value="neutral">Neutral (the voice's own accent)</option>
          </select>
        </label>
        <p className="exp">Applies to the browser voice and the OpenAI voice. The Groq voices have one fixed accent.</p>
        <label>
          OpenAI tutor brain
          <select value={catalog.models.openai.some((m) => m.id === s.chat) ? s.chat : ''} onChange={(e) => e.target.value && set('chat', e.target.value)}>
            {!catalog.models.openai.some((m) => m.id === s.chat) && <option value="">Custom: {s.chat}</option>}
            {catalog.models.openai.map((m) => (
              <option key={m.id} value={m.id}>
                {m.label}
              </option>
            ))}
          </select>
        </label>
        <p className="exp">The tutor's OpenAI and Groq voices follow the tutor you pick at the top.</p>
        <details>
          <summary className="exp">Advanced: OpenAI model names</summary>
          <div className="grid2">
            <label>Chat {text('chat')}</label>
            <label>Speech-to-text {text('stt')}</label>
            <label>Pronunciation (audio) {text('audio')}</label>
            <label>Text-to-speech {text('tts')}</label>
          </div>
        </details>
      </fieldset>

      <fieldset>
        <legend>Account</legend>
        <p>
          {user.name} · <span className="exp">{user.email}</span>
        </p>
        <div className="row">
          <button type="button" onClick={onForget} title="Clear the remembered weak points">
            Forget my weak points
          </button>
          <button type="button" onClick={onSignOut}>
            Sign out
          </button>
        </div>
      </fieldset>

      <div className="actions">
        <button type="button" onClick={() => onTestVoice(s, k)}>
          🔊 Test voice
        </button>
        <button type="button" onClick={onClose}>
          Cancel
        </button>
        <button type="button" className="primary" onClick={() => onSave(s, k)}>
          Save
        </button>
      </div>
    </Modal>
  )
}

// ================= End-of-session report =================

type ReportProps = {
  report: Report
  turns: Turn[]
  mode: ModeId
  catalog: Catalog
  /** how the session counted towards the next level; sessions from before that was tracked have none */
  progress?: LevelProgress | null
  /** undoes a promotion; only offered in the report shown right after the session */
  onStay?: () => void
}

export function ReportBody({ report, turns, mode, catalog, progress, onStay }: ReportProps) {
  const avg = averages(turns)
  const bands = report.bands
  // a move up is news and goes to the top; anything else sits with the level advice
  const headline = progress?.outcome === 'promoted' || progress?.outcome === 'track_ready'
  return (
    <>
      <h2>{REPORT_TITLES[mode] ?? 'Session report'}</h2>
      <p>{report.overall}</p>
      {progress && headline && <LevelBlock progress={progress} onStay={onStay} />}
      <RoomReport report={report} catalog={catalog} />
      <GreetReportBody greet={report.greet} />
      {bands && (
        <>
          <h4>IELTS-style band scores</h4>
          <div className="bands">
            <div className="band">{bands.overall}</div>
            <div>
              Fluency &amp; Coherence <b>{bands.fluency_coherence}</b>
              <br />
              Lexical Resource <b>{bands.lexical_resource}</b>
              <br />
              Grammatical Range &amp; Accuracy <b>{bands.grammatical_range_accuracy}</b>
              <br />
              Pronunciation <b>{bands.pronunciation}</b>
            </div>
          </div>
          <p className="exp">Estimated by AI against the public band descriptors – indicative, not an official score.</p>
        </>
      )}
      <h4>
        Scores (avg of {turns.length} turn{turns.length === 1 ? '' : 's'}, /10)
      </h4>
      {GRADE_KEYS.map((k) => (
        <Bar key={k} label={cap(k)} value={avg[k] ? +avg[k] : null} />
      ))}
      <h4>Feedback by aspect</h4>
      <ul>
        {GRADE_KEYS.filter((k) => report.aspects?.[k]).map((k) => (
          <li key={k}>
            <b>{cap(k)}:</b> {report.aspects?.[k]}
          </li>
        ))}
      </ul>
      <List title="Patterns to fix" items={report.patterns} />
      {!!report.model_answers?.length && (
        <>
          <h4>Model answers</h4>
          <ul>
            {report.model_answers.map((x, i) => (
              <li key={i}>
                {x}
                <Say text={x} slow={false} />
              </li>
            ))}
          </ul>
        </>
      )}
      {!!report.practice_words?.length && (
        <>
          <h4>Words to practise saying</h4>
          <ul>
            {report.practice_words.map((x, i) => (
              <li key={i}>
                {x}
                <Say text={String(x).split(/ [–-] /)[0]} />
              </li>
            ))}
          </ul>
        </>
      )}
      {!!report.phrases?.length && (
        <>
          <h4>Phrases to learn</h4>
          <ul>
            {report.phrases.map((x, i) => (
              <li key={i}>
                {x}
                <Say text={String(x).split(/ [–-] /)[0]} slow={false} />
              </li>
            ))}
          </ul>
        </>
      )}
      <List title="Vocabulary to remember" items={report.vocabulary} />
      <h4>Level</h4>
      {progress && !headline && <LevelBlock progress={progress} />}
      <p>{report.level_advice}</p>
      <h4>Next time</h4>
      <p>{report.next_focus}</p>
    </>
  )
}

/** What the session did for the learner's level: a move up, a step towards one, or why it did not count. */
function LevelBlock({ progress: p, onStay }: { progress: LevelProgress; onStay?: () => void }) {
  const [stayed, setStayed] = useState(false)
  const title = {
    promoted: `🎉 Level up: ${p.levelName} → ${p.nextName}`,
    track_ready: '🎓 Ready for a Proficient track',
    progress: `⭐ Strong session: ${p.streak} of ${p.needed} in a row towards ${p.nextName}`,
    hold: `Staying at ${p.levelName} for now`,
    not_counted: 'This session did not count towards your level',
    other_level: 'This session did not count towards your level',
    top: '',
  }[p.outcome]
  if (!title) return null
  const note = {
    promoted: `You had ${p.needed} strong sessions in a row at ${p.levelName}. Your next session starts at ${p.nextName}.`,
    track_ready: `You had ${p.needed} strong sessions in a row at ${p.levelName}. Choose Business, Academic or Orator from the Level menu.`,
    progress: '',
    hold: p.nextName ? `${p.needed} strong sessions in a row move you up to ${p.nextName}. This one was not strong enough:` : '',
    not_counted: '',
    other_level: '',
    top: '',
  }[p.outcome]
  return (
    <div className={`levelup ${p.outcome}`}>
      <div className="head">{title}</div>
      {note && <p>{note}</p>}
      {p.reasons.length > 0 && (
        <ul>
          {p.reasons.map((r, i) => (
            <li key={i}>{r}</li>
          ))}
        </ul>
      )}
      {p.outcome === 'promoted' && onStay && !stayed && (
        <button
          type="button"
          onClick={() => {
            setStayed(true)
            onStay()
          }}
        >
          Stay at {p.levelName}
        </button>
      )}
      {stayed && <p className="exp">Level kept at {p.levelName}.</p>}
    </div>
  )
}

/** The parts of a report that only a debate or a group discussion has: the verdict or scorecard, and who talked how much. */
function RoomReport({ report, catalog }: { report: Report; catalog: Catalog }) {
  const { debate, gd, talk } = report
  if (!debate && !gd && !talk) return null
  const result =
    debate?.result === 'learner' ? '🏆 You won the debate' : debate?.result === 'opponent' ? 'Your opponent edged it' : 'Too close to call'
  const edge = { learner: 'You', opponent: 'Opponent', even: 'Even' }
  return (
    <>
      {debate && (
        <>
          <h4>Verdict</h4>
          <div className={`verdict ${debate.result ?? 'close'}`}>{result}</div>
          <p>{debate.verdict}</p>
          {!!debate.clashes?.length && (
            <>
              <h4>Point by point</h4>
              <table className="plain clashes">
                <thead>
                  <tr>
                    <th>Issue</th>
                    <th>You</th>
                    <th>Opponent</th>
                    <th>Edge</th>
                  </tr>
                </thead>
                <tbody>
                  {debate.clashes.map((c, i) => (
                    <tr key={i}>
                      <td>
                        <b>{c.issue}</b>
                      </td>
                      <td>{c.learner}</td>
                      <td className="muted">{c.opponent}</td>
                      <td>{edge[c.edge] ?? c.edge}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </>
          )}
          {debate.best_moment && (
            <>
              <h4>Your best moment</h4>
              <p>{debate.best_moment}</p>
            </>
          )}
          <List title="Points you left unanswered" items={debate.missed} />
        </>
      )}
      {gd && (
        <>
          <h4>Discussion skills (/10)</h4>
          {GD_SKILLS.map((k) => (
            <Bar key={k} label={cap(k)} value={gd.skills?.[k]} />
          ))}
          <p>{gd.notes}</p>
          <List title="Moments you could have joined" items={gd.missed} />
        </>
      )}
      {talk && (
        <>
          <h4>Share of talk</h4>
          <TalkBar talk={talk} tutors={catalog.tutors} />
          <p className="exp">
            You spoke {talk.learnerWords} words, {Math.round(talk.share * 100)}% of the talk
            {talk.entries && ` · joined ${talk.entries.self}× by yourself, ${talk.entries.invited}× when invited`}
            {talk.summaryGiven !== undefined && ` · summary ${talk.summaryGiven ? 'given' : 'skipped'}`}
          </p>
        </>
      )}
    </>
  )
}

function List({ title, items }: { title: string; items?: string[] }) {
  if (!items?.length) return null
  return (
    <>
      <h4>{title}</h4>
      <ul>
        {items.map((x, i) => (
          <li key={i}>{x}</li>
        ))}
      </ul>
    </>
  )
}

export function ReportDialog({ onClose, ...body }: ReportProps & { onClose: () => void }) {
  const [copied, setCopied] = useState(false)
  const copy = () => {
    const el = document.getElementById('report-body')
    if (!el) return
    navigator.clipboard?.writeText(el.innerText).then(() => setCopied(true)).catch(() => {})
  }
  return (
    <Modal onClose={onClose} label="Session report">
      <div id="report-body">
        <ReportBody {...body} />
      </div>
      <div className="actions">
        <button type="button" onClick={copy}>
          {copied ? 'Copied ✓' : 'Copy as text'}
        </button>
        <button type="button" className="primary" onClick={onClose}>
          Close
        </button>
      </div>
    </Modal>
  )
}

// ================= Level check result =================

export function PlacementBody({ result }: { result: PlacementResult }) {
  const score = (label: string, v: number | null) => (v == null ? null : ` · ${label} ${v.toFixed(1)}`)
  return (
    <>
      <h2>Your level: {result.levelName}</h2>
      <p>
        Based on six spoken answers. Grammar <b>{result.grammar?.toFixed(1) ?? '–'}</b> · Vocabulary <b>{result.vocabulary?.toFixed(1) ?? '–'}</b> ·
        Coherence <b>{result.coherence?.toFixed(1) ?? '–'}</b>
        {score('Pronunciation', result.pronunciation)}
        {score('Fluency', result.fluency)} (out of 10)
      </p>
      <h4>Question by question</h4>
      <table className="plain">
        <tbody>
          {result.questions.map((q, i) => (
            <tr key={i}>
              <td className="muted">
                Q{i + 1} ({q.designedFor === 'LONG' ? 'long turn' : q.designedFor})
              </td>
              <td>
                <b>{q.cefr}</b>
              </td>
              <td className="muted">{q.note}</td>
            </tr>
          ))}
        </tbody>
      </table>
      {result.level === 'C1' && (
        <p className="exp">You are at Advanced level – consider the Business, Academic or Orator track depending on your goal.</p>
      )}
      <p className="exp">The level check is a quick estimate. You can retake it any time, and change the level yourself from the dropdown.</p>
    </>
  )
}

export function PlacementDialog({ result, onSet, onKeep }: { result: PlacementResult; onSet: () => void; onKeep: () => void }) {
  return (
    <Modal onClose={onKeep} label="Level check result">
      <PlacementBody result={result} />
      <div className="actions">
        <button type="button" onClick={onKeep}>
          Keep my current level
        </button>
        <button type="button" className="primary" onClick={onSet}>
          Set level to {result.levelName}
        </button>
      </div>
    </Modal>
  )
}

// ================= History =================

export function HistoryDialog({ catalog, onClose }: { catalog: Catalog; onClose: () => void }) {
  const [sessions, setSessions] = useState<SessionView[] | null>(null)
  const [detail, setDetail] = useState<SessionDetail | null>(null)
  const [error, setError] = useState('')

  const fail = (e: unknown) => setError(e instanceof ApiError ? e.message : 'Could not load your sessions.')
  useEffect(() => {
    api.history().then(setSessions).catch(fail)
  }, [])

  const levelName = (code: string) => catalog.levels.find((l) => l.code === code)?.name ?? code
  const title = (s: SessionView) =>
    s.kind === 'placement'
      ? '🧭 Level check'
      : s.room
        ? `${catalog.modes[s.mode]?.label ?? s.mode} · ${levelName(s.level)} · ${s.room.title}`
        : s.mode === 'greet'
          ? `${catalog.modes[s.mode]?.label ?? s.mode} · ${levelName(s.level)} · ${greetLabel(catalog.greet, s.scenario)}`
        : `${catalog.modes[s.mode]?.label ?? s.mode} · ${levelName(s.level)} · ${cap((s.mode === 'exam' ? catalog.examTopics[s.scenario] : catalog.scenarios[s.scenario] ?? s.scenario).split(/ [–(]/)[0])}`
  const when = (iso: string) => new Date(iso).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })

  const remove = async (s: SessionView) => {
    if (!window.confirm('Delete this session and its report? This cannot be undone.')) return
    try {
      await api.deleteSession(s.id)
      setSessions((list) => list?.filter((x) => x.id !== s.id) ?? null)
      setDetail(null)
    } catch (e) {
      fail(e)
    }
  }

  if (detail) {
    const s = detail.session
    const report = detail.report
    return (
      <Modal onClose={onClose} label="Past session">
        <p className="exp">
          {title(s)} · {when(s.startedAt)}
        </p>
        {report && 'levelName' in report && <PlacementBody result={report} />}
        {report && !('levelName' in report) && <ReportBody report={report} turns={detail.turns} mode={s.mode} catalog={catalog} progress={detail.progress} />}
        {!report && <p className="exp">This session was not finished, so it has no report.</p>}
        <details>
          <summary className="exp">Transcript ({detail.messages.length} lines)</summary>
          <div className="transcript">
            {detail.messages.map((m, i) => (
              <p key={i}>
                <b>{m.role === 'user' ? 'You' : (catalog.tutors.find((t) => t.id === m.speaker)?.name ?? 'Tutor')}:</b> {m.content}
              </p>
            ))}
          </div>
        </details>
        <div className="actions">
          <button type="button" className="danger" onClick={() => remove(s)}>
            Delete
          </button>
          <button type="button" onClick={() => setDetail(null)}>
            Back
          </button>
          <button type="button" className="primary" onClick={onClose}>
            Close
          </button>
        </div>
      </Modal>
    )
  }

  return (
    <Modal onClose={onClose} label="Past sessions">
      <h2>Past sessions</h2>
      {error && <div className="form-error">{error}</div>}
      {!sessions && !error && <p className="exp">Loading…</p>}
      {sessions && !sessions.length && <p className="exp">No sessions yet. Start one and it will appear here.</p>}
      <div className="history">
        {sessions?.map((s) => (
          <button type="button" key={s.id} className="history-row" onClick={() => api.detail(s.id).then(setDetail).catch(fail)}>
            <span>{title(s)}</span>
            <span className="exp">
              {when(s.startedAt)} · {s.turns ?? 0} turn{s.turns === 1 ? '' : 's'}
              {s.hasReport ? ' · report' : ''}
            </span>
          </button>
        ))}
      </div>
      <div className="actions">
        <button type="button" className="primary" onClick={onClose}>
          Close
        </button>
      </div>
    </Modal>
  )
}
