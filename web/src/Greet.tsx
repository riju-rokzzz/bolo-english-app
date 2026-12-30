import { SayCheck } from './SayCheck'
import type { GreetCatalog, GreetReport, GreetScene, GreetSetting, GreetSituation, GreetView, SayMode, SceneDone, Tutor } from './types'
import { Avatar, Say } from './ui'

const LADDER = ['A1', 'A2', 'B1', 'B2', 'C1']
const SETTINGS: GreetSetting[] = ['school', 'family', 'office']

/**
 * Whether a learner at this level is offered the situation. On the ladder its own lowest level decides; on a
 * Proficient track a situation that names tracks is only for those. The server applies the same rule.
 */
export function situationOffered(s: GreetSituation, level: string): boolean {
  const at = LADDER.indexOf(level)
  if (at >= 0) return at >= LADDER.indexOf(s.minLevel)
  return !s.tracks.length || s.tracks.includes(level)
}

/** What can be picked for a greetings practice: the three mixes first, then each situation the level offers. */
export function greetKeys(greet: GreetCatalog, level: string): string[] {
  return [...Object.keys(greet.options), ...greet.situations.filter((s) => situationOffered(s, level)).map((s) => s.id)]
}

/** The name of a mix or a situation, for the picker, the opening line of a session and the history. */
export function greetLabel(greet: GreetCatalog | undefined, key: string): string {
  return greet?.options[key] ?? greet?.situations.find((s) => s.id === key)?.label ?? key
}

/** The options of the Situation picker: the mixes, then the situations grouped by where they happen. */
export function GreetOptions({ greet, level }: { greet: GreetCatalog; level: string }) {
  const offered = greet.situations.filter((s) => situationOffered(s, level))
  return (
    <>
      {Object.entries(greet.options).map(([key, label]) => (
        <option key={key} value={key}>
          {label}
        </option>
      ))}
      {SETTINGS.map((setting) => {
        const group = offered.filter((s) => s.setting === setting)
        if (!group.length) return null
        return (
          <optgroup key={setting} label={greet.settings[setting]}>
            {group.map((s) => (
              <option key={s.id} value={s.id}>
                {s.label} · {greet.tones[s.tone]}
              </option>
            ))}
          </optgroup>
        )
      })}
    </>
  )
}

function TonePill({ tone, label }: { tone: GreetScene['tone']; label?: string }) {
  return <span className={`tone-pill ${tone}`}>{label ?? tone}</span>
}

/** The bar above the chat during a greetings practice: which scene this is, where and when it plays, and who the tutor is in it. */
export function GreetStrip({ greet, tutor, tones }: { greet: GreetView; tutor: Tutor; tones?: GreetCatalog['tones'] }) {
  const scene = greet.scene
  if (!scene) {
    return (
      <div className="room" aria-label="Greetings practice">
        <div className="room-what">
          <div className="room-title">👋 All {greet.total} scenes done</div>
          <div className="exp">Press Finish &amp; report for your report</div>
        </div>
      </div>
    )
  }
  return (
    <div className="room" aria-label="Greetings practice">
      <div className="room-what">
        <div className="room-title">
          Scene {greet.index + 1} of {greet.total} · {scene.label}
        </div>
        <div className="exp">
          <TonePill tone={scene.tone} label={tones?.[scene.tone]} /> {scene.place} · {scene.clock} ·{' '}
          {scene.opens === 'learner' ? 'you speak first' : 'they speak first'}
        </div>
      </div>
      <div className="room-cast">
        <div className="room-person on greet-person">
          <Avatar tutor={tutor} />
          <span className="room-name">{tutor.name}</span>
          <span className="exp">{scene.who}</span>
        </div>
      </div>
    </div>
  )
}

type SceneCardProps = {
  scene: GreetScene
  number: number
  total: number
  tutor: Tutor
  tones?: GreetCatalog['tones']
  /** how each phrase can be said back and checked; null when it cannot */
  sayCheck: SayMode | null
}

/** The card that opens a scene in the chat: where, when, who, what to do, and phrases to do it with. */
export function SceneCard({ scene, number, total, tutor, tones, sayCheck }: SceneCardProps) {
  return (
    <div className="msg scene-card">
      <div className="scene-head">
        <span className="scene-count">
          Scene {number} of {total}
        </span>
        <TonePill tone={scene.tone} label={tones?.[scene.tone]} />
      </div>
      <div className="scene-title">{scene.label}</div>
      <dl className="scene-facts">
        <dt>Where</dt>
        <dd>
          {scene.place} · {scene.clock}
        </dd>
        <dt>Who</dt>
        <dd>
          {scene.who} <span className="exp inline">played by {tutor.name}</span>
        </dd>
        <dt>Your goal</dt>
        <dd>{scene.goal}</dd>
      </dl>
      {scene.phrases.length > 0 && (
        <>
          <div className="scene-sub">Phrases you can use</div>
          <ul className="scene-phrases">
            {scene.phrases.map((phrase) => (
              <li key={phrase}>
                <span className="phrase">{phrase}</span>
                {/* a blank for the learner's own name cannot be read out or checked */}
                {!phrase.includes('___') && (
                  <>
                    <Say text={phrase} slow={false} />
                    {sayCheck && <SayCheck target={phrase} mode={sayCheck} />}
                  </>
                )}
              </li>
            ))}
          </ul>
        </>
      )}
      <div className="scene-cue">
        {scene.opens === 'learner' ? 'You speak first. Hold the mic and greet them.' : `${tutor.name} speaks first. Listen, then reply.`}
      </div>
    </div>
  )
}

/** The card that closes a scene: how it went, and the line that would have been best. */
export function SceneDoneCard({ done }: { done: SceneDone }) {
  const good = done.tone_ok && done.time_ok
  return (
    <div className={`msg scene-done ${good ? 'good' : 'redo'}`}>
      <div className="scene-done-head">
        {good ? '✓' : '↻'} {done.label}
      </div>
      {!done.tone_ok && <div>The tone did not suit this person.</div>}
      {!done.time_ok && <div>The greeting did not suit the time of day.</div>}
      {done.note && <div>{done.note}</div>}
      {done.better && (
        <div className="gap">
          <span className="tag">better way</span>
          {done.better}
          <Say text={done.better} slow={false} />
        </div>
      )}
    </div>
  )
}

const VERDICTS = { good: 'Good', almost: 'Almost', redo: 'Try again' }

/** The part of a report that only a greetings practice has: scene by scene, and the phrases to keep and to practise. */
export function GreetReportBody({ greet }: { greet?: GreetReport }) {
  if (!greet) return null
  const scenes = greet.scenes ?? []
  const phrase = (x: string) => String(x).split(/ [–-] /)[0]
  return (
    <>
      {scenes.length > 0 && (
        <>
          <h4>Scenes</h4>
          <table className="plain">
            <thead>
              <tr>
                <th>Scene</th>
                <th>You said</th>
                <th>A better line</th>
              </tr>
            </thead>
            <tbody>
              {scenes.map((s, i) => (
                <tr key={i}>
                  <td>
                    {s.title}
                    <br />
                    {s.verdict && <span className={`verdict-pill ${s.verdict}`}>{VERDICTS[s.verdict] ?? s.verdict}</span>}{' '}
                    {s.tone && <span className="muted">{s.tone}</span>}
                  </td>
                  <td className="muted">{s.said}</td>
                  <td>
                    {s.better}
                    {s.better && <Say text={s.better} slow={false} />}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
      {!!greet.phrases_mastered?.length && (
        <>
          <h4>Phrases you used well</h4>
          <ul>
            {greet.phrases_mastered.map((x, i) => (
              <li key={i}>
                {x}
                <Say text={phrase(x)} slow={false} />
              </li>
            ))}
          </ul>
        </>
      )}
      {!!greet.phrases_to_practise?.length && (
        <>
          <h4>Phrases to practise</h4>
          <ul>
            {greet.phrases_to_practise.map((x, i) => (
              <li key={i}>
                {x}
                <Say text={phrase(x)} slow={false} />
              </li>
            ))}
          </ul>
        </>
      )}
    </>
  )
}
