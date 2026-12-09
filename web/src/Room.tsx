import { useEffect, useRef, useState } from 'react'
import type { Catalog, RoomView, TalkStats, Tutor } from './types'
import { Avatar, cap } from './ui'

const clock = (seconds: number) => `${Math.floor(seconds / 60)}:${String(Math.floor(seconds % 60)).padStart(2, '0')}`

/** Re-renders once a second and returns the current time, for countdowns. */
function useNow(): number {
  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(timer)
  }, [])
  return now
}

/** Where the debate or discussion stands, in a few words. */
function Standing({ room, countdown }: { room: RoomView; countdown: number | null }) {
  const now = useNow()
  if (room.type === 'debate') {
    if (room.finished) return <>Debate over · press Finish &amp; report for the verdict</>
    return (
      <>
        You argue <b>{room.side === 'for' ? 'FOR' : 'AGAINST'}</b> · Speech {(room.round ?? 0) + 1} of 4 · {cap(room.phase)}
        {room.timeLimit ? ` · about ${clock(room.timeLimit)}` : ''}
      </>
    )
  }
  if (room.finished) return <>Discussion over · press Finish &amp; report for your scorecard</>
  if (room.phase === 'summary') return <>Time is up · summarise the discussion</>
  if (countdown !== null) return <>Jump in now – the discussion continues without you in {countdown}…</>
  const left = room.endsAt ? Math.max(0, (new Date(room.endsAt).getTime() - now) / 1000) : 0
  return <>⏱ {clock(left)} left · jump in whenever you have a point</>
}

/** The bar above the chat during a debate or group discussion: the motion or topic, who is in the room, who is speaking. */
type RoomStripProps = { room: RoomView; catalog: Catalog; speaking: string | null; countdown: number | null }

export function RoomStrip({ room, catalog, speaking, countdown }: RoomStripProps) {
  const people = [
    ...(room.moderator ? [{ id: room.moderator, role: 'moderator' }] : []),
    ...room.participants.map((p) => ({ id: p.id, role: p.role as string })),
  ]
  return (
    <div className="room" aria-label={room.type === 'debate' ? 'Debate' : 'Group discussion'}>
      <div className="room-what">
        <div className="room-title">
          {room.type === 'debate' ? '⚔️' : '👥'} {room.title}
        </div>
        <div className="exp">
          <Standing room={room} countdown={countdown} />
        </div>
      </div>
      <div className="room-cast">
        {people.map((p) => {
          const tutor = catalog.tutors.find((t) => t.id === p.id)
          if (!tutor) return null
          return (
            <div key={p.id} className={`room-person ${speaking === p.id ? 'on' : ''}`}>
              <Avatar tutor={tutor} />
              <span className="room-name">{tutor.name}</span>
              <span className="exp">{p.role}</span>
            </div>
          )
        })}
      </div>
    </div>
  )
}

/**
 * The countdown next to the mic while the learner makes a debate speech. The limit is a guide: the recording is
 * only stopped once the speech has run well past it.
 */
export function SpeakTimer({ limit, grace = 15, onExpire }: { limit: number; grace?: number; onExpire: () => void }) {
  const started = useRef(Date.now())
  const now = useNow()
  const expire = useRef(onExpire)
  expire.current = onExpire
  const elapsed = (now - started.current) / 1000
  const over = elapsed >= limit + grace
  useEffect(() => {
    if (over) expire.current()
  }, [over])
  const left = limit - elapsed
  return (
    <span className={`speak-timer ${left <= 0 ? 'over' : left <= 10 ? 'soon' : ''}`} role="timer">
      {left > 0 ? `${clock(left)} left` : `+${clock(-left)} over`}
    </span>
  )
}

/** Who talked how much: one bar, the learner's part first, then each AI speaker in their avatar colour. */
export function TalkBar({ talk, tutors }: { talk: TalkStats; tutors: Tutor[] }) {
  const total = talk.learnerWords + talk.speakers.reduce((sum, s) => sum + s.words, 0)
  if (!total) return null
  const parts = [
    { key: 'you', name: 'You', words: talk.learnerWords, colour: 'var(--accent)' },
    ...talk.speakers.map((s) => {
      const tutor = tutors.find((t) => t.id === s.id)
      return { key: s.id, name: tutor?.name ?? s.id, words: s.words, colour: tutor?.bg ?? 'var(--muted)' }
    }),
  ]
  return (
    <>
      <div className="talk" role="img" aria-label={parts.map((p) => `${p.name} ${Math.round((100 * p.words) / total)}%`).join(', ')}>
        {parts.map((p) => (
          <div key={p.key} style={{ width: `${(100 * p.words) / total}%`, background: p.colour }} title={`${p.name}: ${p.words} words`} />
        ))}
      </div>
      <div className="talk-key">
        {parts.map((p) => (
          <span key={p.key}>
            <i style={{ background: p.colour }} /> {p.name} {Math.round((100 * p.words) / total)}%
          </span>
        ))}
      </div>
    </>
  )
}
