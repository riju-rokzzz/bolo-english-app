import { Fragment, useCallback, useEffect, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import { ApiError, api, auth, keyStore } from './api'
import { analyzeDelivery, fluencyScore, toWav16k } from './audio'
import { HistoryDialog, PlacementDialog, ReportDialog, SettingsDialog } from './Dialogs'
import { GreetOptions, GreetStrip, SceneCard, SceneDoneCard, greetKeys, greetLabel } from './Greet'
import type { LookupRequest } from './Lookup'
import { SidePanel } from './SidePanel'
import type { LastTurn } from './SidePanel'
import { RoomStrip, SpeakTimer } from './Room'
import { beatProgress, playBeat, resetVoiceWarning, speak, stopSpeaking } from './speech'
import type { SpeakContext as VoiceContext } from './speech'
import type {
  Accent,
  Catalog,
  Delivery,
  ErrorItem,
  Extra,
  FeedbackOptions,
  FocusView,
  GreetScene,
  Keys,
  LevelProgress,
  LevelStatus,
  Me,
  ModeId,
  PlacementResult,
  RoomTopic,
  Report,
  SayMode,
  SceneDone,
  SessionView,
  Settings,
  Tutor,
  Turn,
  Utterance,
  VoiceSource,
} from './types'
import { Avatar, Icon, Say, SpeakContext, cap, gradeClass, useTheme } from './ui'

type Chip = { text: string; cls: string }

type ChatItem =
  | { id: number; kind: 'sys'; text: string }
  | { id: number; kind: 'user'; text: string; chips?: Chip[] }
  | { id: number; kind: 'tutor'; text: string; tutorId: string; named?: boolean }
  | { id: number; kind: 'drill'; text: string }
  | { id: number; kind: 'coach'; errors: ErrorItem[]; natural?: string; words: string[] }
  | { id: number; kind: 'scene'; scene: GreetScene; number: number; total: number; tutorId: string }
  | { id: number; kind: 'sceneDone'; done: SceneDone }

type NewItem = ChatItem extends infer T ? (T extends ChatItem ? Omit<T, 'id'> : never) : never

type Dialog =
  | null
  | { type: 'settings' }
  | { type: 'history' }
  | { type: 'report'; report: Report; turns: Turn[]; mode: ModeId; progress?: LevelProgress }
  | { type: 'placement'; result: PlacementResult }

const MIC_HINTS: Record<string, string> = {
  NotAllowedError:
    'Microphone permission denied. Allow the microphone for this site or app in your browser or phone settings, then try again.',
  NotFoundError: 'No microphone found. Plug one in or check your sound input settings.',
  NotReadableError: 'The microphone is in use by another app (a call or meeting?). Close it and try again.',
  SecurityError: 'The microphone is blocked here. Open the app over HTTPS in Chrome, Edge or Safari.',
}

/** The "pick one for me" entry of the motion and topic lists; the server chooses when it gets an id it does not know. */
const SURPRISE = 'surprise'

const message = (e: unknown) => (e instanceof ApiError || e instanceof Error ? e.message : String(e))

function feedbackOptions(s: Settings): FeedbackOptions {
  const { strict, allErrors, better, wordChoice, construction, pronFix, newWords, coachCard } = s
  return { strict, allErrors, better, wordChoice, construction, pronFix, newWords, coachCard }
}

/** The voice that can actually be used now: the learner's preference, or the next best when its key is missing. */
function usableVoice(preferred: VoiceSource, keys: Keys): VoiceSource {
  if (preferred === 'openai' && !keys.openai) return keys.groq ? 'groq' : 'browser'
  if (preferred === 'groq' && !keys.groq) return keys.openai ? 'openai' : 'browser'
  return preferred
}

export function TutorScreen({ catalog, me, onSignOut }: { catalog: Catalog; me: Me; onSignOut: () => void }) {
  const [settings, setSettings] = useState<Settings>(me.settings)
  const [keys, setKeys] = useState<Keys>(keyStore.get)
  // "say it": the server's own pronunciation service when it has one; otherwise Sarvam, with the learner's key
  const sayMode: SayMode | null = catalog.features?.pronunciation ? 'sounds' : keys.sarvam ? 'words' : null
  // the level is saved with the account; `standing` is the server's view of it and of the streak towards the next one
  // a backend from before levels were saved sends none: start at Intermediate with no progress to show
  const [standing, setStanding] = useState<LevelStatus>(
    () => me.level ?? { level: 'B1', levelName: 'Intermediate', next: null, nextName: null, streak: 0, needed: 0 },
  )
  const [level, setLevel] = useState(standing.level)
  const [scenario, setScenario] = useState('casual')
  const [topic, setTopic] = useState('Any topic')
  const [side, setSide] = useState<'for' | 'against' | 'random'>('for')
  // debate and group discussion: who is speaking now, and the seconds left before the discussion moves on by itself
  const [speaking, setSpeaking] = useState<string | null>(null)
  const [countdown, setCountdown] = useState<number | null>(null)
  const [session, setSession] = useState<SessionView | null>(null)
  const [items, setItems] = useState<ChatItem[]>([])
  const [turns, setTurns] = useState<Turn[]>([])
  const [last, setLast] = useState<LastTurn | null>(null)
  const [focus, setFocus] = useState<FocusView>(me.focus)
  const [busy, setBusy] = useState(false)
  const [finishing, setFinishing] = useState(false)
  const [status, setStatus] = useState('')
  const [recording, setRecording] = useState(false)
  const [audioBroken, setAudioBroken] = useState(false)
  const [typed, setTyped] = useState('')
  const [controlsOpen, setControlsOpen] = useState(false)
  const [theme, toggleTheme] = useTheme()
  // the word the learner last tapped in the chat, for the lookup card
  const [lookup, setLookup] = useState<LookupRequest | null>(null)
  const lookUp = useCallback((word: string, context: string) => setLookup((prev) => ({ word, context, n: (prev?.n ?? 0) + 1 })), [])
  const [dialog, setDialog] = useState<Dialog>(() => {
    const k = keyStore.get()
    return k.claude || k.groq || k.openai ? null : { type: 'settings' }
  })

  const mode = settings.mode
  const tutor = catalog.tutors.find((t) => t.id === settings.tutor) ?? catalog.tutors[0]
  const active = session?.status === 'ACTIVE'
  const placement = active && session.kind === 'placement'
  const exam = active && session.kind === 'practice' && session.mode === 'exam'
  const examFinished = !!session?.exam?.finished
  // an exam and a level check promise no help: the word lookup waits until they are over
  const lookupOff = placement || exam
  const voice = usableVoice(settings.voiceSrc, keys)
  const pronOn = settings.pron && !audioBroken && !!keys.openai
  // the debate or group discussion of the current session, if it is one
  const room = session?.room
  const roomLive = active && !!room
  // a greetings practice that is running: its scenes cannot be changed mid-way
  const greetLive = active && !!session?.greet
  const greetMode = mode === 'greet' && catalog.greet ? catalog.greet : null
  // debate motions or discussion topics when one of those modes is picked; beginners get the simply worded ones
  const roomTopics: RoomTopic[] | null = mode === 'debate' ? catalog.debate.motions : mode === 'gd' ? catalog.gd.topics : null
  const scenarioKeys = roomTopics
    ? [SURPRISE, ...roomTopics.filter((t) => t.basic || (level !== 'A1' && level !== 'A2')).map((t) => t.id)]
    : greetMode
      ? greetKeys(greetMode, level)
      : mode === 'exam'
      ? Object.keys(catalog.examTopics)
      : (catalog.scenarioTracks[level] ?? catalog.scenarioTracks.default)
  const showTopic = mode !== 'exam' && !roomTopics && !greetMode && catalog.topicScenarios.includes(scenario)
  const levelName = (code: string) => catalog.levels.find((l) => l.code === code)?.name ?? code
  const scenarioLabel = (key: string) => {
    if (roomTopics) return key === SURPRISE ? '🎲 Surprise me' : (roomTopics.find((t) => t.id === key)?.text ?? key)
    if (greetMode) return greetLabel(greetMode, key)
    return mode === 'exam' ? 'Exam topics: ' + (catalog.examTopics[key] ?? key).split(' (')[0] : cap((catalog.scenarios[key] ?? key).split(' – ')[0])
  }

  // what asynchronous work (a reply arriving, a key press) needs to read as it is now, not as it was when it started
  const live = useRef({ settings, keys, tutor, voice, pronOn, level })
  live.current = { settings, keys, tutor, voice, pronOn, level }
  const sessionRef = useRef<SessionView | null>(null)
  const busyRef = useRef(false)
  const nextId = useRef(1)
  // one tutor request at a time, in the order asked; anything from before a restart is dropped
  const epoch = useRef(0)
  const lock = useRef<Promise<unknown>>(Promise.resolve())
  const chatEl = useRef<HTMLDivElement>(null)
  const mic = useRef<{ stream: MediaStream | null; recorder: MediaRecorder | null; chunks: Blob[]; start: number; holding: boolean }>({
    stream: null,
    recorder: null,
    chunks: [],
    start: 0,
    holding: false,
  })

  const updateSession = (s: SessionView | null) => {
    sessionRef.current = s
    setSession(s)
  }
  const setBusyNow = (value: boolean) => {
    busyRef.current = value
    setBusy(value)
  }
  const push = useCallback((item: NewItem) => {
    const id = nextId.current++
    setItems((list) => [...list, { ...item, id } as ChatItem])
    return id
  }, [])
  const sys = useCallback((text: string) => push({ kind: 'sys', text }), [push])

  useEffect(() => {
    chatEl.current?.scrollTo({ top: chatEl.current.scrollHeight })
  }, [items])

  // the scenario list depends on the mode and the level; keep the selection inside it
  useEffect(() => {
    if (!scenarioKeys.includes(scenario)) setScenario(scenarioKeys[0])
  }, [scenarioKeys, scenario])

  const saveSettings = (patch: Partial<Settings>) => {
    setSettings((prev) => ({ ...prev, ...patch }))
    api.updateSettings(patch).catch(() => {})
  }

  // ================= Speaking =================

  const say = useCallback(
    (text: string, slow = false, source?: VoiceSource, as?: Tutor, accent?: Accent) => {
      const speaker = as ?? live.current.tutor
      return speak(text, slow, {
        source: source ?? live.current.voice,
        tutor: speaker,
        accent: accent ?? live.current.settings.accent,
        fetchAudio: (t, s, src) => api.tts(t, s, src, speaker.id),
        onStatus: setStatus,
        onNotice: sys,
      })
    },
    [sys],
  )
  const sayFromPanel = useCallback(
    (text: string, slow?: boolean, as?: string) => void say(text, slow, undefined, catalog.tutors.find((t) => t.id === as)),
    [say, catalog],
  )

  const tutorSays = (text: string, tutorId: string) => {
    push({ kind: 'tutor', text, tutorId })
    return live.current.settings.autoSpeak ? say(text) : Promise.resolve()
  }

  // ================= Sessions =================

  const withLock = <T,>(fn: (e: number) => Promise<T>) => {
    const e = epoch.current
    const p = lock.current.then(() => (e === epoch.current ? fn(e) : undefined))
    lock.current = p.catch(() => {})
    return p
  }

  // ================= Debate and group discussion =================

  const countdownTimer = useRef<number | null>(null)
  const stopCountdown = () => {
    if (countdownTimer.current !== null) window.clearInterval(countdownTimer.current)
    countdownTimer.current = null
    setCountdown(null)
  }

  /** A group discussion does not wait for the learner: a few seconds after a beat it carries on without them. */
  const armCountdown = () => {
    stopCountdown()
    const s = sessionRef.current
    if (!s || s.status !== 'ACTIVE' || s.room?.type !== 'gd' || s.room.phase !== 'discussion') return
    if (busyRef.current || mic.current.holding || mic.current.recorder?.state === 'recording') return
    let left = catalog.gd.silenceSeconds
    setCountdown(left)
    countdownTimer.current = window.setInterval(() => {
      left -= 1
      if (left > 0) setCountdown(left)
      else pass()
    }, 1000)
  }

  /** Takes the session as the server now has it, and says so when a debate or discussion reaches a new stage. */
  const updateRoomSession = (next: SessionView) => {
    const before = sessionRef.current?.room
    updateSession(next)
    const now = next.room
    if (!now) return
    if (now.finished && !before?.finished)
      sys(now.type === 'debate' ? '✅ Debate over. Press Finish & report for the verdict.' : '✅ Discussion over. Press Finish & report for your scorecard.')
    else if (now.phase === 'summary' && before?.phase !== 'summary')
      sys('🧾 Time is up. Summarise the discussion in under a minute – or press Pass to skip.')
  }

  /**
   * Plays one beat: each line appears as its speaker starts, so a line the learner cut off before it began is
   * never shown. Afterwards a group discussion starts counting down to its next beat.
   */
  const roomSays = (utterances: Utterance[], e: number) => {
    const current = sessionRef.current?.room
    const cast = current?.type === 'gd' ? current.participants : []
    const ctxFor = (id: string): VoiceContext => {
      const speaker = catalog.tutors.find((t) => t.id === id) ?? live.current.tutor
      const place = cast.findIndex((p) => p.id === id)
      return {
        source: live.current.voice,
        tutor: speaker,
        slot: place < 0 ? undefined : place + 1,
        accent: live.current.settings.accent,
        fetchAudio: (t, s, src) => api.tts(t, s, src, speaker.id),
        onStatus: setStatus,
        onNotice: sys,
      }
    }
    const shown = (i: number) => {
      if (e !== epoch.current || i < 0) return
      push({ kind: 'tutor', text: utterances[i].text, tutorId: utterances[i].speaker, named: true })
      setSpeaking(utterances[i].speaker)
    }
    return playBeat(utterances, ctxFor, shown, live.current.settings.autoSpeak).then(() => {
      if (e !== epoch.current) return
      setSpeaking(null)
      armCountdown()
    })
  }

  /** The learner lets the discussion go on without them (or skips the summary). */
  const pass = () => {
    const current = sessionRef.current
    if (!current || current.status !== 'ACTIVE' || current.room?.type !== 'gd' || current.room.finished) return
    stopCountdown()
    const heard = beatProgress()
    stopSpeaking()
    void withLock(async (e) => {
      const s = sessionRef.current
      if (!s || s.status !== 'ACTIVE' || !s.room || s.room.finished) return
      setBusyNow(true)
      setStatus('The others are speaking…')
      try {
        const res = await api.advance(s.id, heard)
        if (e !== epoch.current) return
        updateRoomSession(res.session)
        // not busy any more by the time the beat ends, so the next countdown can start
        setBusyNow(false)
        void roomSays(res.utterances, e)
      } catch (err) {
        if (e === epoch.current) sys('⚠️ ' + message(err))
      } finally {
        if (e === epoch.current) {
          setBusyNow(false)
          setStatus('')
        }
      }
    })
  }

  const begin = async (kind: 'practice' | 'placement') => {
    const e = ++epoch.current
    stopSpeaking()
    stopCountdown()
    setSpeaking(null)
    lock.current = Promise.resolve()
    setItems([])
    setTurns([])
    setLast(null)
    updateSession(null)
    setControlsOpen(false)
    setBusyNow(true)
    setStatus('Starting…')
    await ensureMic()
    if (kind === 'placement')
      sys('🧭 Level check: 6 questions, about 5 minutes. Answer each one aloud as fully as you can. There is no feedback until the end.')
    else if (mode === 'debate') {
      sys(`${catalog.modes[mode].label} · ${levelName(level)}`)
      sys('⚔️ You make four speeches: opening, two rebuttals and closing. Hold the mic for each one – the timer is a guide. Feedback and the verdict come at the end.')
    } else if (mode === 'gd') {
      sys(`${catalog.modes[mode].label} · ${levelName(level)}`)
      sys('👥 Three participants and a moderator. Hold the mic to jump in at any moment, even while someone is speaking. If you stay silent, the discussion carries on without you. Feedback comes at the end.')
    } else if (mode === 'greet') {
      sys(`${catalog.modes[mode].label} · ${levelName(level)} · ${scenarioLabel(scenario)}`)
      sys('👋 Short scenes. Read each card, then greet or reply out loud in the tone it asks for. You get feedback after every line.')
    } else {
      sys(`${cap(mode)} mode · ${levelName(level)} · ${scenarioLabel(scenario)}`)
      if (mode === 'exam')
        sys('📝 The examiner will ask questions. Answer fully – aim for 2-4 sentences in Part 1, speak for 1-2 minutes in Part 2. Feedback comes at the end.')
    }
    try {
      const res = await api.startSession({
        kind,
        mode,
        level,
        scenario,
        topic: showTopic ? topic : 'Any topic',
        side: kind === 'practice' && mode === 'debate' ? side : undefined,
        tutorId: tutor.id,
        options: feedbackOptions(settings),
      })
      if (e !== epoch.current) return
      updateSession(res.session)
      if (res.focus) setFocus(res.focus)
      const opened = res.session.room
      if (opened) {
        sys(opened.type === 'debate' ? `Motion: “${opened.title}”. You argue ${opened.side === 'for' ? 'FOR' : 'AGAINST'} it.` : `Topic: “${opened.title}”`)
        // not busy any more by the time the opening ends, so a discussion can start counting down
        setBusyNow(false)
        void roomSays(res.utterances ?? [{ speaker: res.session.tutorId, text: res.reply }], e)
      } else {
        const g = res.session.greet
        if (g?.scene) push({ kind: 'scene', scene: g.scene, number: g.index + 1, total: g.total, tutorId: res.session.tutorId })
        // in a scene the learner opens, nobody has spoken yet
        if (res.reply) void tutorSays(res.reply, res.session.tutorId)
      }
    } catch (err) {
      if (e === epoch.current) sys('⚠️ ' + message(err))
    } finally {
      if (e === epoch.current) {
        setBusyNow(false)
        setStatus('')
      }
    }
  }

  const sendUser = (text: string, extra: Extra = {}) => {
    if (!sessionRef.current || !text.trim()) return Promise.resolve()
    if (busyRef.current) setStatus('One moment…')
    return withLock(async (e) => {
      const s = sessionRef.current
      if (!s || s.status !== 'ACTIVE') return
      setBusyNow(true)
      setStatus('Thinking…')
      // in a debate or discussion the learner may speak while a beat is still playing: say how much of it they heard
      const heard = s.room ? beatProgress() : undefined
      if (s.room) {
        stopCountdown()
        stopSpeaking()
      }
      const bubble = push({ kind: 'user', text })
      try {
        const res = await api.turn(s.id, text, extra, heard)
        if (e !== epoch.current) return
        updateRoomSession(res.session)
        if (res.nonEnglish) sys("🌐 That wasn't in English – try saying it in English. The tutor will help you find the words.")

        if (s.kind === 'placement') {
          if (res.placementResult) setDialog({ type: 'placement', result: res.placementResult })
          else if (res.reply) void tutorSays(res.reply, res.session.tutorId)
          return
        }

        const r = res.feedback ?? {}
        const isExam = s.mode === 'exam'
        const turn = res.turn
        if (turn) setTurns((list) => [...list, turn])
        if (s.room) {
          // like a test: the turn is graded, but nothing is shown until the report
          if (res.focus) setFocus(res.focus)
          setBusyNow(false)
          void roomSays(res.utterances ?? [], e)
          return
        }
        setLast({ feedback: r, extra, missed: res.drillMissed ?? [] })
        if (res.focus) setFocus(res.focus)

        const now = live.current.settings
        if (!isExam) {
          const g = r.grades ?? {}
          const chips: Chip[] = [
            { text: `G ${g.grammar ?? '–'}`, cls: gradeClass(g.grammar) },
            { text: `V ${g.vocabulary ?? '–'}`, cls: gradeClass(g.vocabulary) },
            { text: `C ${g.coherence ?? '–'}`, cls: gradeClass(g.coherence) },
          ]
          if (extra.pron?.pronunciation) chips.push({ text: `P ${extra.pron.pronunciation}`, cls: gradeClass(extra.pron.pronunciation) })
          if (extra.fluency) chips.push({ text: `F ${extra.fluency.score} · ${extra.fluency.wpm} wpm`, cls: gradeClass(extra.fluency.score) })
          if (r.etiquette?.score != null) chips.push({ text: `E ${r.etiquette.score}`, cls: gradeClass(r.etiquette.score) })
          if (r.off_task) chips.push({ text: '↩ back to practice', cls: 'mid' })
          setItems((list) => list.map((item) => (item.id === bubble && item.kind === 'user' ? { ...item, chips } : item)))

          if (r.drill) push({ kind: 'drill', text: r.drill })
          const errors = r.errors ?? []
          const issues = extra.pron?.issues ?? []
          if (now.coachCard && (errors.length || r.word_choice?.length || issues.length))
            push({
              kind: 'coach',
              errors: errors.slice(0, 3),
              natural: now.better ? r.improved?.natural : undefined,
              words: issues.map((i) => i.word),
            })
        }

        const spoken = tutorSays(r.reply ?? '', res.session.tutorId)
        const drill = !isExam && now.autoSpeak ? r.drill : null
        // the sentence to repeat is read out, slowly, once the tutor's reply has finished
        if (drill)
          void spoken.then(() => {
            if (e === epoch.current) void say(drill, true)
          })
        if (res.session.exam?.finished) sys('✅ Test complete. Press Finish & report for your band scores.')
        const done = res.sceneDone
        if (done) {
          // the scene's last words are heard first; then its verdict, the next scene's card and that scene's first line
          const g = res.session.greet
          void spoken.then(() => {
            if (e !== epoch.current) return
            push({ kind: 'sceneDone', done })
            if (g?.scene) push({ kind: 'scene', scene: g.scene, number: g.index + 1, total: g.total, tutorId: res.session.tutorId })
            else sys('✅ All scenes done. Press Finish & report for your report.')
            if (res.opening) void tutorSays(res.opening, res.session.tutorId)
          })
        }
      } catch (err) {
        if (e === epoch.current) sys('⚠️ ' + message(err))
      } finally {
        if (e === epoch.current) {
          setBusyNow(false)
          setStatus('')
        }
      }
    })
  }

  /** A change made while a conversation is running: the tutor acknowledges it and carries on. */
  const steer = (kind: 'tutor' | 'level' | 'topic' | 'scenario', value: string) => {
    const current = sessionRef.current
    if (!current || current.status !== 'ACTIVE' || current.kind === 'placement') return
    if (current.room || current.greet || (kind !== 'tutor' && current.mode === 'exam')) return
    void withLock(async (e) => {
      const s = sessionRef.current
      if (!s || s.status !== 'ACTIVE') return
      setBusyNow(true)
      setStatus('Thinking…')
      try {
        const res = await api.steer(s.id, kind, value)
        if (e !== epoch.current) return
        updateSession(res.session)
        void tutorSays(res.reply, res.session.tutorId)
      } catch (err) {
        if (e === epoch.current) sys('⚠️ ' + message(err))
      } finally {
        if (e === epoch.current) {
          setBusyNow(false)
          setStatus('')
        }
      }
    })
  }

  const finish = async () => {
    const s = sessionRef.current
    if (!s) return
    if (!turns.length) {
      sys('Say something first!')
      return
    }
    stopCountdown()
    stopSpeaking()
    setStatus('Writing report…')
    setFinishing(true)
    try {
      const res = await api.finish(s.id)
      updateSession(res.session)
      if (res.level) setStanding(res.level)
      const p = res.progress
      setDialog({ type: 'report', report: res.report, turns: res.turns, mode: s.mode, progress: p })
      sys('Session finished – it is saved under 🕘 History. Press Start session for a new one.')
      if (p?.outcome === 'promoted' && p.next) {
        // the server has already moved the learner up; the menu follows
        setLevel(p.next)
        sys(`🎉 Level up! You have moved from ${p.levelName} to ${p.nextName}. Your next session starts there.`)
      } else if (p?.outcome === 'track_ready')
        sys(`🎓 You are ready for a Proficient track. Choose Business, Academic or Orator from the Level menu.`)
    } catch (err) {
      sys('⚠️ ' + message(err))
    } finally {
      setFinishing(false)
      setStatus('')
    }
  }

  // ================= Recording =================

  const ensureMic = async (): Promise<MediaStream | null> => {
    const m = mic.current
    if (m.stream && m.stream.getTracks().some((t) => t.readyState === 'live')) return m.stream
    if (!navigator.mediaDevices?.getUserMedia) {
      sys('🎤 This browser cannot use the microphone here. Use Chrome, Edge or Safari over HTTPS – you can still type.')
      return null
    }
    try {
      m.stream = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true } })
      return m.stream
    } catch (e) {
      const error = e as DOMException
      sys('🎤 ' + (MIC_HINTS[error.name] ?? `Microphone error: ${error.name} – ${error.message}`) + ' You can still type your answers.')
      return null
    }
  }

  const handleRecording = async (blob: Blob, duration: number) => {
    const e = epoch.current
    setStatus('Transcribing…')
    setBusyNow(true)
    try {
      const { wav, samples, rate } = await toWav16k(blob)
      const data = await api.transcribe(wav, live.current.level, live.current.pronOn)
      setBusyNow(false)
      if (e !== epoch.current) return
      if (data.pronunciationError !== undefined) pronunciationFailed(data.pronunciationError)
      if (!data.text.trim()) {
        setStatus("Didn't catch that")
        armCountdown()
        return
      }
      let delivery: Delivery | null = null
      try {
        delivery = analyzeDelivery(samples, rate, data.text)
      } catch {
        // the analysis is a bonus; the turn goes ahead without it
      }
      await sendUser(data.text, {
        pron: data.pronunciation,
        fluency: fluencyScore(data.text, duration, delivery, live.current.settings.strict),
        delivery,
      })
    } catch (err) {
      setBusyNow(false)
      if (e === epoch.current) {
        sys('⚠️ ' + message(err))
        setStatus('')
      }
    }
  }

  const pronunciationWarned = useRef(false)
  const pronunciationFailed = (reason: string) => {
    if (/model_not_found|does not exist|do not have access/i.test(reason)) {
      setAudioBroken(true)
      sys('ℹ️ The pronunciation model is not available on this OpenAI key – continuing without it. (Settings → Advanced to change the model.)')
    } else if (/429|quota|credits|401|403|invalid.*key/i.test(reason)) {
      setAudioBroken(true)
      sys(
        `ℹ️ OpenAI pronunciation listening is off for this session (${/credit|quota/i.test(reason) ? 'no OpenAI credit' : 'key problem'}). Delivery analysis and transcript checks continue.`,
      )
    } else if (!pronunciationWarned.current) {
      pronunciationWarned.current = true
      sys('⚠️ Pronunciation check failed: ' + reason)
    }
  }

  const startRec = async () => {
    const m = mic.current
    const s = sessionRef.current
    if (!s || s.status !== 'ACTIVE' || s.exam?.finished || s.room?.finished || s.greet?.finished || busyRef.current || m.recorder?.state === 'recording') return
    stopCountdown()
    stopSpeaking()
    m.holding = true
    try {
      const stream = await ensureMic()
      if (!stream || !m.holding) return
      m.chunks = []
      const recorder = new MediaRecorder(stream)
      m.recorder = recorder
      recorder.ondataavailable = (ev) => {
        if (ev.data.size) m.chunks.push(ev.data)
      }
      recorder.onstop = () => {
        const duration = (Date.now() - m.start) / 1000
        if (duration < 0.6) {
          setStatus('Too short')
          armCountdown()
          return
        }
        void handleRecording(new Blob(m.chunks, { type: recorder.mimeType }), duration)
      }
      recorder.start()
      m.start = Date.now()
      setRecording(true)
      setStatus('Recording')
    } catch (err) {
      sys('🎤 Recording error: ' + message(err))
      setStatus('')
    }
  }

  const stopRec = () => {
    const m = mic.current
    m.holding = false
    if (m.recorder?.state === 'recording') m.recorder.stop()
    setRecording(false)
  }

  // Space is push-to-talk whenever the learner is not typing or using a control
  const rec = useRef({ startRec, stopRec })
  rec.current = { startRec, stopRec }
  const dialogOpen = useRef(false)
  dialogOpen.current = dialog !== null
  useEffect(() => {
    const typing = (target: EventTarget | null) => target instanceof HTMLElement && /^(INPUT|TEXTAREA|SELECT|BUTTON)$/.test(target.tagName)
    const down = (e: KeyboardEvent) => {
      if (e.code !== 'Space' || e.repeat || dialogOpen.current || typing(e.target)) return
      e.preventDefault()
      void rec.current.startRec()
    }
    const up = (e: KeyboardEvent) => {
      if (e.code === 'Space' && !typing(e.target)) rec.current.stopRec()
    }
    document.addEventListener('keydown', down)
    document.addEventListener('keyup', up)
    return () => {
      document.removeEventListener('keydown', down)
      document.removeEventListener('keyup', up)
    }
  }, [])

  // release the microphone and stop any speech when the screen goes away
  useEffect(
    () => () => {
      stopSpeaking()
      if (countdownTimer.current !== null) window.clearInterval(countdownTimer.current)
      mic.current.stream?.getTracks().forEach((t) => t.stop())
    },
    [],
  )

  // ================= Controls =================

  const practising = active && !placement && !exam && !roomLive && !greetLive

  const chooseMode = (m: ModeId) => {
    saveSettings({ ...catalog.modes[m].preset, mode: m })
    if (active) sys(`${catalog.modes[m].label} will apply when you press Restart.`)
  }
  const chooseTutor = (t: Tutor) => {
    if (t.id === tutor.id) return
    saveSettings({ tutor: t.id, voice: t.voice })
    if (roomLive || greetLive) sys(`${t.name} will be your tutor from the next session.`)
    else if (active && !placement) {
      sys(`👋 ${t.name} has joined as your tutor.`)
      steer('tutor', t.id)
    }
  }
  /** Sets the level here and on the account. `source` says when it comes from an accepted level check. */
  const saveLevel = (code: string, source?: 'placement', sessionId?: number) => {
    setLevel(code)
    api
      .setLevel(code, source, sessionId)
      .then(setStanding)
      .catch((e) => sys('⚠️ Your level was not saved to your account: ' + message(e)))
  }
  const chooseLevel = (code: string) => {
    saveLevel(code)
    if (practising) steer('level', code)
  }
  const chooseScenario = (key: string) => {
    setScenario(key)
    if (!catalog.topicScenarios.includes(key)) setTopic('Any topic')
    if (practising) steer('scenario', key)
  }
  const chooseTopic = (value: string) => {
    setTopic(value)
    if (practising) steer('topic', value)
  }

  const saveFromDialog = (next: Settings, nextKeys: Keys) => {
    keyStore.set(nextKeys)
    setKeys(keyStore.get())
    setSettings(next)
    setAudioBroken(false)
    api.updateSettings(next).catch((e) => sys('⚠️ Settings were not saved to your account: ' + message(e)))
  }
  const forgetWeak = async () => {
    try {
      setFocus(await api.forgetWeak())
      sys('🧹 Weak-point memory cleared.')
    } catch (e) {
      sys('⚠️ ' + message(e))
    }
  }
  const signOut = () => {
    epoch.current++
    stopCountdown()
    stopSpeaking()
    auth.setToken(null)
    onSignOut()
  }

  const brain = settings.provider === 'claude' ? 'Claude' : settings.provider === 'groq' ? 'Groq' : 'OpenAI'
  const ears = settings.provider === 'openai' ? 'OpenAI' : keys.groq ? 'Groq Whisper' : keys.openai ? 'OpenAI' : 'Groq Whisper'
  const engines = `Brain: ${brain} · Ears: ${ears}${pronOn ? ' + OpenAI pronunciation' : ' · pronunciation listening off'}`
  const canTalk = active && !examFinished && !room?.finished && !session?.greet?.finished
  const gdLive = roomLive && room?.type === 'gd' && !room.finished
  const idleHint = gdLive && !recording && !speaking ? 'Your turn, or Pass' : ''

  return (
    <SpeakContext.Provider value={sayFromPanel}>
      <div className="app">
        <header className="topbar">
          <div className="brand">
            <img className="logo" src="/icon.svg" alt="" />
            <div className="name">{catalog.brand.name}</div>
          </div>
          {standing.nextName && standing.level === level && (
            <span className="streak" title={`Strong sessions in a row at ${standing.levelName}. ${standing.needed} move you up.`}>
              <Icon name="star" size={14} />
              <span className="streak-dots" aria-hidden="true">
                {Array.from({ length: standing.needed }, (_, i) => (
                  <i key={i} className={i < standing.streak ? 'on' : ''} />
                ))}
              </span>
              {standing.streak}/{standing.needed}
              <span className="streak-goal"> towards {standing.nextName}</span>
            </span>
          )}
          <div className="top-actions">
            <button type="button" className="ghost" onClick={() => setDialog({ type: 'history' })}>
              <Icon name="history" /> <span className="label">History</span>
            </button>
            <button type="button" className="ghost" onClick={() => setDialog({ type: 'settings' })}>
              <Icon name="settings" /> <span className="label">Settings</span>
            </button>
            <button
              type="button"
              className="ghost icon-only"
              aria-label={theme === 'dark' ? 'Switch to the light theme' : 'Switch to the dark theme'}
              title={theme === 'dark' ? 'Light theme' : 'Dark theme'}
              onClick={toggleTheme}
            >
              <Icon name={theme === 'dark' ? 'sun' : 'moon'} />
            </button>
            <span className="me" title={`${me.user.name} · ${me.user.email}`} aria-hidden="true">
              {(me.user.name.trim()[0] ?? '?').toUpperCase()}
            </span>
          </div>
        </header>

        <section className="setup" aria-label="Session setup">
          <div className="setup-main">
            <div className="mode" role="group" aria-label="Mode">
              {(Object.keys(catalog.modes) as ModeId[]).map((m) => (
                <button key={m} type="button" className={m === mode ? 'on' : ''} aria-pressed={m === mode} onClick={() => chooseMode(m)}>
                  {catalog.modes[m].label}
                </button>
              ))}
            </div>
            <div className="session-actions">
              <button type="button" className="controls-toggle" aria-expanded={controlsOpen} onClick={() => setControlsOpen(!controlsOpen)}>
                <Icon name="sliders" size={16} /> Options
              </button>
              <button type="button" disabled={!active || placement || finishing} onClick={() => void finish()}>
                <Icon name="flag" size={16} /> Finish &amp; report
              </button>
              <button type="button" className="primary" onClick={() => void begin('practice')}>
                <Icon name={session ? 'refresh' : 'play'} size={16} /> {session ? 'Restart' : 'Start session'}
              </button>
            </div>
          </div>

          <div className={`controls ${controlsOpen ? 'open' : ''}`}>
            <div className="field">
              <span className="field-label">Tutor · {tutor.name}</span>
              <div className="tutors">
                {catalog.tutors.map((t) => (
                  <button key={t.id} type="button" className={`tpick ${t.id === tutor.id ? 'on' : ''}`} title={t.name} aria-label={`Tutor ${t.name}`} aria-pressed={t.id === tutor.id} onClick={() => chooseTutor(t)}>
                    <Avatar tutor={t} />
                  </button>
                ))}
              </div>
            </div>
            <div className="field">
              <span className="field-label">Level</span>
              <div className="field-row">
                <select aria-label="Level" value={level} onChange={(e) => chooseLevel(e.target.value)}>
                  {catalog.levels.map((l) => (
                    <option key={l.code} value={l.code}>
                      {l.name}
                    </option>
                  ))}
                </select>
                <button type="button" title="Not sure of your level? Take a 5-minute spoken check" onClick={() => void begin('placement')}>
                  <Icon name="compass" size={16} /> Check
                </button>
              </div>
            </div>
            <div className="field grow">
              <span className="field-label">
                {mode === 'debate' ? 'Motion' : mode === 'gd' ? 'Discussion topic' : mode === 'exam' ? 'Test topic' : greetMode ? 'Situation' : 'Scenario'}
              </span>
              <select aria-label="Scenario" value={scenarioKeys.includes(scenario) ? scenario : scenarioKeys[0]} onChange={(e) => chooseScenario(e.target.value)}>
                {greetMode ? (
                  <GreetOptions greet={greetMode} level={level} />
                ) : (
                  scenarioKeys.map((key) => (
                    <option key={key} value={key}>
                      {scenarioLabel(key)}
                    </option>
                  ))
                )}
              </select>
            </div>
            {mode === 'debate' && (
              <div className="field">
                <span className="field-label">Your side</span>
                <select aria-label="Your side" title="Which side of the motion you argue" value={side} onChange={(e) => setSide(e.target.value as typeof side)}>
                  <option value="for">For</option>
                  <option value="against">Against</option>
                  <option value="random">🎲 Either</option>
                </select>
              </div>
            )}
            {showTopic && (
              <div className="field">
                <span className="field-label">Topic</span>
                <select aria-label="Topic" title="Topic the conversation should steer towards" value={topic} onChange={(e) => chooseTopic(e.target.value)}>
                  {catalog.topics.map((t) => (
                    <option key={t}>{t}</option>
                  ))}
                </select>
              </div>
            )}
            <div className="field">
              <span className="field-label">Tutor's voice</span>
              <div className="field-row">
                <select aria-label="Tutor voice" title="Who speaks the tutor's replies" value={voice} onChange={(e) => saveSettings({ voiceSrc: e.target.value as VoiceSource })}>
                  <option value="groq" disabled={!keys.groq}>
                    Groq voice (free)
                  </option>
                  <option value="browser">Browser voice</option>
                  <option value="openai" disabled={!keys.openai}>
                    OpenAI voice
                  </option>
                </select>
                <label className="toggle">
                  <input type="checkbox" checked={settings.autoSpeak} onChange={(e) => saveSettings({ autoSpeak: e.target.checked })} /> Speak replies
                </label>
              </div>
            </div>
          </div>

          <div className="hint">
            <span>{catalog.modes[mode].hint}</span>
            <span className="meta">{engines}</span>
          </div>
        </section>

        {roomLive && room && <RoomStrip room={room} catalog={catalog} speaking={speaking} countdown={countdown} />}
        {greetLive && session?.greet && (
          <GreetStrip greet={session.greet} tutor={catalog.tutors.find((t) => t.id === session.tutorId) ?? tutor} tones={catalog.greet?.tones} />
        )}

        <main>
          <div id="chat" ref={chatEl} aria-live="polite">
            {!session && items.length === 0 && (
              <div className="welcome">
                <Avatar tutor={tutor} className="welcome-av" />
                <span className="welcome-eyebrow">
                  {catalog.modes[mode].label} · {catalog.levels.find((l) => l.code === level)?.name ?? level}
                </span>
                <h2>Practise speaking with {tutor.name}</h2>
                <p>Choose a mode, your level and a scenario above. Then hold the mic button (or Space) and talk – typing works too.</p>
                {greetMode ? (
                  <ol className="welcome-steps">
                    <li>
                      <Icon name="chat" size={20} />
                      <b>Read the scene</b>
                      <span>Who you meet, where, and the tone to use.</span>
                    </li>
                    <li>
                      <Icon name="mic" size={20} />
                      <b>Say hello your way</b>
                      <span>Greet, welcome or reply out loud.</span>
                    </li>
                    <li>
                      <Icon name="ear" size={20} />
                      <b>See the better way</b>
                      <span>Each scene ends with the line that fits best.</span>
                    </li>
                  </ol>
                ) : (
                  <ol className="welcome-steps">
                    <li>
                      <Icon name="mic" size={20} />
                      <b>Speak</b>
                      <span>Hold the mic and answer out loud.</span>
                    </li>
                    <li>
                      <Icon name="chat" size={20} />
                      <b>Get corrected</b>
                      <span>Every turn shows your mistakes and a better way to say it.</span>
                    </li>
                    <li>
                      <Icon name="chart" size={20} />
                      <b>Move up</b>
                      <span>Finish for a report. Strong sessions raise your level.</span>
                    </li>
                  </ol>
                )}
                {keys.claude || keys.groq || keys.openai ? (
                  <button type="button" className="primary big" onClick={() => void begin('practice')}>
                    <Icon name="play" size={16} /> Start session
                  </button>
                ) : (
                  <>
                    <button type="button" className="primary big" onClick={() => setDialog({ type: 'settings' })}>
                      Add your API key
                    </button>
                    <p className="exp">A free Groq key is enough. Keys stay on this device.</p>
                  </>
                )}
              </div>
            )}
            {items.map((item) => (
              <ChatBubble key={item.id} item={item} catalog={catalog} pronFix={settings.pronFix} sayCheck={sayMode} onWord={lookupOff ? undefined : lookUp} />
            ))}
          </div>
          <SidePanel
            focus={focus}
            last={last}
            turns={turns}
            options={feedbackOptions(settings)}
            pronOn={pronOn}
            dimmed={placement || exam || roomLive}
            level={level}
            lang={settings.myLang ?? 'none'}
            lookup={lookup}
            lookupOff={lookupOff}
            sayCheck={sayMode}
          />
        </main>

        <footer>
          <button
            type="button"
            id="talk"
            className={recording ? 'rec' : ''}
            disabled={!canTalk}
            onPointerDown={(e) => {
              e.preventDefault()
              void startRec()
            }}
            onPointerUp={stopRec}
            onPointerLeave={stopRec}
            onPointerCancel={stopRec}
            onContextMenu={(e) => e.preventDefault()}
          >
            {recording ? (
              <>
                <span className="waves" aria-hidden="true">
                  <i />
                  <i />
                  <i />
                  <i />
                </span>
                Listening…
              </>
            ) : (
              <>
                <Icon name="mic" size={20} /> Hold to talk
              </>
            )}
          </button>
          {recording && roomLive && room?.type === 'debate' && room.timeLimit && <SpeakTimer limit={room.timeLimit} onExpire={stopRec} />}
          {gdLive && (
            <button
              type="button"
              disabled={busy || recording}
              title={room?.phase === 'summary' ? 'End the discussion without giving a summary' : 'Let the others carry on without you'}
              onClick={pass}
            >
              <Icon name="skip" size={16} /> {room?.phase === 'summary' ? 'Skip summary' : 'Pass'}
            </button>
          )}
          <div className="composer">
            <input
              id="text"
              aria-label="Type your answer"
              placeholder="…or type here and press Enter"
              value={typed}
              disabled={!canTalk}
              onChange={(e) => {
                // typing is taking the floor: the discussion waits
                stopCountdown()
                setTyped(e.target.value)
              }}
              onKeyDown={(e) => {
                if (e.key === 'Enter' && typed.trim()) {
                  void sendUser(typed)
                  setTyped('')
                }
              }}
            />
            <button
              type="button"
              className="send"
              aria-label="Send"
              title="Send"
              disabled={!canTalk || !typed.trim()}
              onClick={() => {
                void sendUser(typed)
                setTyped('')
              }}
            >
              <Icon name="send" size={18} />
            </button>
          </div>
          <span id="status" role="status">
            {status || (busy ? 'Thinking…' : countdown !== null ? `Continues in ${countdown}…` : idleHint)}
          </span>
        </footer>
      </div>

      {dialog?.type === 'settings' && (
        <SettingsDialog
          catalog={catalog}
          user={me.user}
          settings={settings}
          keys={keys}
          onClose={() => setDialog(null)}
          onSave={(s, k) => {
            saveFromDialog(s, k)
            setDialog(null)
          }}
          onTestVoice={(s, k) => {
            saveFromDialog(s, k)
            resetVoiceWarning()
            const speaker = catalog.tutors.find((t) => t.id === s.tutor) ?? tutor
            void say('Hello! If you can hear this, your voice setup is working.', false, usableVoice(s.voiceSrc, keyStore.get()), speaker, s.accent)
          }}
          onForget={() => void forgetWeak()}
          onSignOut={signOut}
        />
      )}
      {dialog?.type === 'history' && <HistoryDialog catalog={catalog} onClose={() => setDialog(null)} />}
      {dialog?.type === 'report' && (
        <ReportDialog
          report={dialog.report}
          turns={dialog.turns}
          mode={dialog.mode}
          catalog={catalog}
          progress={dialog.progress}
          onStay={() => {
            const p = dialog.progress
            if (!p) return
            saveLevel(p.level)
            sys(`Level kept at ${p.levelName}.`)
          }}
          onClose={() => setDialog(null)}
        />
      )}
      {dialog?.type === 'placement' && (
        <PlacementDialog
          result={dialog.result}
          onSet={() => {
            saveLevel(dialog.result.level, 'placement', sessionRef.current?.id)
            setDialog(null)
            sys(`✅ Level set to ${dialog.result.levelName}. Press Start session to begin.`)
          }}
          onKeep={() => {
            setDialog(null)
            sys('Level unchanged. Press Start session to begin.')
          }}
        />
      )}
    </SpeakContext.Provider>
  )
}

const SENTENCE = /[^.!?]+[.!?]*\s*|[.!?]+\s*/g
const WORD = /[A-Za-z]+(?:['’-][A-Za-z]+)*/g

/** A tutor's line with every word tappable; a tap hands over the word and the sentence it stands in. */
function Words({ text, onWord }: { text: string; onWord: (word: string, context: string) => void }) {
  return (
    <>
      {(text.match(SENTENCE) ?? [text]).map((sentence, i) => {
        const parts: ReactNode[] = []
        let at = 0
        for (const m of sentence.matchAll(WORD)) {
          if (m.index > at) parts.push(sentence.slice(at, m.index))
          parts.push(
            <span key={m.index} className="w" onClick={() => onWord(m[0], sentence.trim())}>
              {m[0]}
            </span>,
          )
          at = m.index + m[0].length
        }
        parts.push(sentence.slice(at))
        return <Fragment key={i}>{parts}</Fragment>
      })}
    </>
  )
}

type BubbleProps = {
  item: ChatItem
  catalog: Catalog
  pronFix: boolean
  /** how a scene's phrases can be said back and checked; null when they cannot */
  sayCheck: SayMode | null
  /** looks a tapped word up; missing while word help is off */
  onWord?: (word: string, context: string) => void
}

function ChatBubble({ item, catalog, pronFix, sayCheck, onWord }: BubbleProps) {
  switch (item.kind) {
    case 'scene':
      return (
        <SceneCard
          scene={item.scene}
          number={item.number}
          total={item.total}
          tutor={catalog.tutors.find((t) => t.id === item.tutorId) ?? catalog.tutors[0]}
          tones={catalog.greet?.tones}
          sayCheck={sayCheck}
        />
      )
    case 'sceneDone':
      return <SceneDoneCard done={item.done} />
    case 'sys':
      return <div className="msg sys">{item.text}</div>
    case 'user':
      return (
        <div className="msg user">
          {item.text}
          {item.chips && (
            <div className="chips">
              {item.chips.map((c) => (
                <span key={c.text} className={`chip ${c.cls}`}>
                  {c.text}
                </span>
              ))}
            </div>
          )}
        </div>
      )
    case 'tutor': {
      const tutor = catalog.tutors.find((t) => t.id === item.tutorId) ?? catalog.tutors[0]
      return (
        <div className="msg tutor">
          <Avatar tutor={tutor} className="av" />
          <div className="body">
            {item.named && <div className="who">{tutor.name}</div>}
            {onWord ? <Words text={item.text} onWord={onWord} /> : item.text}
            <Say text={item.text} slow={false} label="🔊 replay" as={item.named ? tutor.id : undefined} />
          </div>
        </div>
      )
    }
    case 'drill':
      return (
        <div className="msg card">
          <div className="exp">🎯 Repeat after me</div>
          <div className="drill">
            {item.text}
            <Say text={item.text} />
          </div>
          <div className="exp">Hold the mic and say it – I'll check it.</div>
        </div>
      )
    case 'coach':
      return (
        <div className="msg card">
          <div className="exp">🎯 Coach</div>
          {item.errors.map((e, i) => (
            <div key={i}>
              <span className="orig">{e.original}</span> → <span className="fix">{e.corrected}</span>
            </div>
          ))}
          {item.natural && (
            <div className="gap">
              💬 {item.natural}
              <Say text={item.natural} slow={false} />
            </div>
          )}
          {item.words.length > 0 && (
            <div className="gap">
              🗣️{' '}
              {item.words.map((w, i) => (
                <span key={w + i}>
                  {i > 0 && ' · '}
                  <b>{w}</b>
                  {pronFix && <Say text={w} />}
                </span>
              ))}
            </div>
          )}
        </div>
      )
  }
}
