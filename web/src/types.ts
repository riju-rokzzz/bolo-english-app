export type Tutor = {
  id: string
  name: string
  gender: 'f' | 'm'
  voice: string
  gvoice: string
  skin: string
  hair: string
  style: 'long' | 'bob' | 'curly' | 'short' | 'turban'
  extra: 'bindi' | 'glasses' | 'earrings' | 'beard'
  bg: string
}

export type Level = { code: string; name: string; desc: string; focus: string }

export type ModeId = 'free' | 'coach' | 'exam' | 'debate' | 'gd' | 'greet'
export type ProviderId = 'claude' | 'groq' | 'openai'
export type VoiceSource = 'groq' | 'openai' | 'browser'
export type Accent = 'indian' | 'neutral'

/** Strictness and the feedback toggles; a mode presets them and Settings can override each one. */
export type FeedbackOptions = {
  strict: string
  allErrors: boolean
  better: boolean
  wordChoice: boolean
  construction: boolean
  pronFix: boolean
  newWords: boolean
  coachCard: boolean
}

export type Settings = FeedbackOptions & {
  provider: ProviderId
  claudeChat: string
  groqChat: string
  chat: string
  stt: string
  audio: string
  tts: string
  voice: string
  voiceSrc: VoiceSource
  /** how the tutor sounds, where the voice can be steered: the browser's voices and the OpenAI voice */
  accent: Accent
  /** the learner's own language, for a translation in the word lookup; 'none' for English only */
  myLang: string
  tutor: string
  mode: ModeId
  autoSpeak: boolean
  pron: boolean
}

export type ModelOption = { id: string; label: string }

export type Catalog = {
  brand: { name: string }
  tutors: Tutor[]
  levels: Level[]
  scenarios: Record<string, string>
  scenarioTracks: Record<string, string[]>
  topics: string[]
  topicScenarios: string[]
  examTopics: Record<string, string>
  debate: { timeLimits: Record<string, number>; motions: RoomTopic[] }
  gd: { minutes: number; maxBeats: number; silenceSeconds: number; roles: Record<string, string>; topics: RoomTopic[] }
  /** greetings practice; missing when the backend is older than the app */
  greet?: GreetCatalog
  placement: { cefr: string; q: string }[]
  modes: Record<ModeId, { label: string; hint: string; preset: FeedbackOptions }>
  strictLabels: Record<string, string>
  providers: { id: ProviderId; label: string }[]
  models: Record<ProviderId, ModelOption[]>
  /** the languages a looked-up word can be translated into; missing when the backend is older than the app */
  languages?: { id: string; name: string; label: string }[]
  voices: string[]
  defaultSettings: Settings
  /** what this server can do beyond the basics; missing when the backend is older than the app */
  features?: { pronunciation: boolean }
}

/** The learner's own provider keys. They live on this device only and ride along with each AI request. */
export type Keys = { claude: string; groq: string; openai: string; sarvam: string }

/** What the "say it" check heard, with each word of the target marked. */
export type SpokenCheck = { target: string; heard: string; match: boolean; words: { word: string; ok: boolean }[] }

/** A sound that went wrong, in plain letters: what it should be, what it sounded like (null: not heard), how to make it. */
export type SoundIssue = { expected: string; heard: string | null; tip: string | null }

/** The "say it" check sound by sound: a score out of 100 for the whole and for each word, with the sounds to work on. */
export type PronunciationCheck = {
  target: string
  score: number
  match: boolean
  words: { word: string; score: number; ok: boolean; issues: SoundIssue[] }[]
}

/**
 * How "say it" checks the learner: 'sounds' scores every sound with the server's own pronunciation service,
 * 'words' marks the words Sarvam heard, with the learner's Sarvam key.
 */
export type SayMode = 'sounds' | 'words'

export type User = { id: number; email: string; name: string }

export type FocusView = { focus: { group: string; label: string; clean: number }[]; improved: string[] }

/** Where the learner stands: their level, what comes next, and the strong sessions in a row towards it. */
export type LevelStatus = {
  level: string
  levelName: string
  /** the level one step up; null at Advanced (the learner picks a track) and on a Proficient track */
  next: string | null
  /** what the learner is working towards, in words; null when there is nothing above */
  nextName: string | null
  streak: number
  needed: number
}

/** How one finished session counted towards the next level. Decided by the server from the grades. */
export type LevelProgress = Omit<LevelStatus, 'level' | 'levelName'> & {
  /** the level the session was practised at */
  level: string
  levelName: string
  outcome: 'promoted' | 'track_ready' | 'progress' | 'hold' | 'not_counted' | 'other_level' | 'top'
  counted: boolean
  strong: boolean
  turns: number
  words: number
  scores: Partial<Record<GradeKey | 'core', number | null>>
  reasons: string[]
}

/** `level` is missing when the backend is older than the app (it did not save levels yet). */
export type Me = { user: User; settings: Settings; focus: FocusView; level?: LevelStatus }
export type AuthResult = Me & { token: string }

export type SessionView = {
  id: number
  kind: 'practice' | 'placement'
  mode: ModeId
  level: string
  scenario: string
  topic: string
  tutorId: string
  status: 'ACTIVE' | 'FINISHED'
  options: FeedbackOptions
  exam?: { part: number; turn: number; finished: boolean }
  placement?: { index: number; total: number }
  room?: RoomView
  greet?: GreetView
  startedAt: string
  finishedAt?: string
  turns?: number
  hasReport?: boolean
}

export type ErrorItem = { type: string; original: string; corrected: string; why: string }
export type WordChoice = { used: string; better: string; why: string }
export type PronGuess = { heard: string; meant: string; sound: string }

/** What the model returns for one learner turn. */
export type Feedback = {
  reply?: string
  errors?: ErrorItem[]
  word_choice?: WordChoice[]
  improved?: { natural?: string; advanced?: string } | null
  construction_tip?: string | null
  new_words?: string[]
  grades?: { grammar?: number; vocabulary?: number; coherence?: number }
  grade_note?: string
  off_task?: boolean
  etiquette?: { score?: number; area?: string; note?: string } | null
  drill?: string | null
  pronunciation_guess?: PronGuess[]
  exam_part?: number
  exam_finished?: boolean
}

export type PronIssue = { word: string; heard: string; tip: string }
export type Pron = { pronunciation: number; intonation: number; issues?: PronIssue[]; praise?: string }

export type Delivery = {
  wpm: number
  articulation_wpm: number
  speech_ratio: number
  pauses: number
  long_pauses: number
  longest_pause_s: number
  pitch_median_hz: number
  pitch_range_semitones: number
  pitch_variation: number
  loudness_variation_db: number
  intonation: number | null
  notes: string[]
}

export type Fluency = { score: number; wpm: number; fillers: number; duration: number }

/** The app's own measurements of a recording, sent with the turn. */
export type Extra = { pron?: Pron | null; fluency?: Fluency; delivery?: Delivery | null }

export type GradeKey = 'grammar' | 'vocabulary' | 'coherence' | 'pronunciation' | 'fluency'

export type Turn = {
  text: string
  grades: Partial<Record<GradeKey, number | null>>
  errors: ErrorItem[]
  word_choice: WordChoice[]
  pronunciation_issues: PronIssue[]
  wpm: number | null
  fillers: number | null
  duration_s: number | null
  exam_part?: number
  delivery?: Delivery
}

export type PlacementResult = {
  level: string
  levelName: string
  grammar: number | null
  vocabulary: number | null
  coherence: number | null
  pronunciation: number | null
  fluency: number | null
  questions: { designedFor: string; cefr: string; note: string }[]
}

export type Report = {
  overall?: string
  bands?: {
    fluency_coherence: number
    lexical_resource: number
    grammatical_range_accuracy: number
    pronunciation: number
    overall: number
  } | null
  aspects?: Partial<Record<GradeKey, string>>
  patterns?: string[]
  practice_words?: string[]
  model_answers?: string[]
  vocabulary?: string[]
  level_advice?: string
  next_focus?: string
  debate?: DebateReport
  gd?: GdReport
  greet?: GreetReport
  phrases?: string[]
  talk?: TalkStats
}

export type StartResponse = { session: SessionView; reply: string; utterances?: Utterance[]; focus?: FocusView }

export type TurnResponse = {
  session: SessionView
  reply?: string
  feedback?: Feedback
  turn?: Turn
  nonEnglish?: boolean
  drillMissed?: string[]
  focus?: FocusView
  placementResult?: PlacementResult
  /** debate and group discussion: the AI lines of this beat, in speaking order */
  utterances?: Utterance[]
  /** greetings practice: the scene this line ended, with its verdict */
  sceneDone?: SceneDone
  /** greetings practice: the first line of the next scene, when the other person has it */
  opening?: string
}

export type SteerResponse = { session: SessionView; reply: string }
export type FinishResponse = { session: SessionView; report: Report; turns: Turn[]; progress?: LevelProgress; level?: LevelStatus }

export type SessionDetail = {
  session: SessionView
  messages: { role: 'user' | 'assistant'; content: string; speaker?: string | null }[]
  turns: Turn[]
  report: Report | PlacementResult | null
  progress?: LevelProgress | null
}

/** One dictionary entry for a word the learner looked up. Everything but the word is missing when it was not found. */
export type WordEntry = {
  word: string
  found: boolean
  ipa?: string
  /** how to say it in plain letters, the stressed syllable in capitals */
  respelling?: string
  part?: string
  meaning?: string
  example?: string
  tip?: string
  /** the word in the learner's own language, when they chose one in Settings */
  translation?: string
  /** the English name of that language */
  translationLanguage?: string
  /** not found: the word that was probably meant */
  suggestion?: string
}

export type Transcription = { text: string; pronunciation: Pron | null; pronunciationError?: string }

// ================= Debate and group discussion =================

/** A debate motion or a group discussion topic; the basic ones are offered to beginners. */
export type RoomTopic = { id: string; text: string; basic: boolean }

// ---- greetings practice ----

export type GreetTone = 'formal' | 'polite' | 'friendly'
export type GreetSetting = 'school' | 'family' | 'office'

/** One situation of the catalog, as the picker needs it. */
export type GreetSituation = { id: string; label: string; setting: GreetSetting; tone: GreetTone; minLevel: string; tracks: string[] }

export type GreetCatalog = {
  sceneCount: Record<string, number>
  maxExchanges: number
  /** the mixes a session can be: mixed, full, office */
  options: Record<string, string>
  settings: Record<GreetSetting, string>
  tones: Record<GreetTone, string>
  situations: GreetSituation[]
}

/** A scene as it is played: the situation at a time of day, with the phrases for the learner's level. */
export type GreetScene = {
  id: string
  label: string
  setting: GreetSetting
  tone: GreetTone
  /** who says the first word */
  opens: 'learner' | 'tutor'
  time: string
  clock: string
  place: string
  /** who the tutor plays, as the learner sees them: "Your class teacher" */
  who: string
  goal: string
  phrases: string[]
}

/** Where a greetings practice stands; `scene` is missing once every scene is done. */
export type GreetView = { index: number; total: number; finished: boolean; scene?: GreetScene }

export type SceneDone = { id: string; label: string; tone_ok: boolean; time_ok: boolean; note: string; better: string }

export type GreetReport = {
  scenes?: { title: string; tone?: string; verdict?: 'good' | 'almost' | 'redo'; said?: string; better?: string }[]
  phrases_mastered?: string[]
  phrases_to_practise?: string[]
}

/** One spoken line of an AI voice. */
export type Utterance = { speaker: string; text: string }

export type RoomRole = 'opponent' | 'dominator' | 'quiet' | 'contrarian'

/** Where a debate or a group discussion stands and who is in it. */
export type RoomView = {
  type: 'debate' | 'gd'
  /** the motion or the topic */
  title: string
  /** debate: the learner's side */
  side?: 'for' | 'against'
  /** debate: the learner's next speech, 0-3; 4 when all were made */
  round?: number
  phase: 'opening' | 'rebuttal' | 'closing' | 'discussion' | 'summary' | 'done'
  /** debate: seconds for the learner's next speech */
  timeLimit?: number
  /** group discussion: when the moderator asks for the summary */
  endsAt?: string
  moderator?: string
  participants: { id: string; role: RoomRole }[]
  finished: boolean
}

/** How much of the beat that was playing the learner heard before speaking or passing. */
export type Heard = { heard: number; cut: boolean }

export type AdvanceResponse = { session: SessionView; reply: string; utterances: Utterance[] }

export type DebateReport = {
  result?: 'learner' | 'opponent' | 'close'
  verdict?: string
  clashes?: { issue: string; learner: string; opponent: string; edge: 'learner' | 'opponent' | 'even' }[]
  best_moment?: string
  missed?: string[]
}

export type GdReport = {
  skills?: Partial<Record<'initiative' | 'building' | 'listening' | 'assertiveness' | 'summary', number | null>>
  notes?: string
  missed?: string[]
}

/** Counted by the server from the stored lines, never by the model. */
export type TalkStats = {
  learnerWords: number
  share: number
  speakers: { id: string; words: number }[]
  entries?: { self: number; invited: number }
  summaryGiven?: boolean
}
