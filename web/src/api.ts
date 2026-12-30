import type {
  AdvanceResponse,
  AuthResult,
  Catalog,
  Extra,
  FeedbackOptions,
  FinishResponse,
  FocusView,
  Heard,
  Keys,
  PronunciationCheck,
  SpokenCheck,
  LevelStatus,
  Me,
  SessionDetail,
  SessionView,
  Settings,
  StartResponse,
  SteerResponse,
  Transcription,
  TurnResponse,
  VoiceSource,
  WordEntry,
} from './types'

// Empty in development: /api is proxied by Vite. A production or mobile build points at the deployed backend.
const BASE = (import.meta.env.VITE_API_URL ?? '').replace(/\/$/, '')

const TOKEN_KEY = 'boloEnglishToken'
const KEYS_KEY = 'boloEnglishKeys'
// the names these were saved under before the app was renamed; moved over once, so nobody is signed out by the rename
const OLD_NAMES: Record<string, string> = { [TOKEN_KEY]: 'horibolToken', [KEYS_KEY]: 'horibolKeys' }

export class ApiError extends Error {
  readonly status: number
  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

function read(key: string): string | null {
  try {
    return localStorage.getItem(key)
  } catch {
    return null
  }
}

function write(key: string, value: string | null) {
  try {
    if (value === null) localStorage.removeItem(key)
    else localStorage.setItem(key, value)
  } catch {
    // private browsing or blocked storage: the value simply lasts for this page only
  }
}

for (const [name, old] of Object.entries(OLD_NAMES)) {
  const saved = read(old)
  if (saved !== null && read(name) === null) write(name, saved)
  if (saved !== null) write(old, null)
}

let token = read(TOKEN_KEY)
let keys: Keys = { claude: '', groq: '', openai: '', sarvam: '' }
try {
  keys = { ...keys, ...JSON.parse(read(KEYS_KEY) ?? '{}') }
} catch {
  // unreadable saved keys are ignored
}
let onSignedOut: () => void = () => {}

export const auth = {
  hasToken: () => !!token,
  setToken(value: string | null) {
    token = value
    write(TOKEN_KEY, value)
  },
  /** Called when the server no longer accepts the login token. */
  onSignedOut(handler: () => void) {
    onSignedOut = handler
  },
}

export const keyStore = {
  get: (): Keys => ({ ...keys }),
  set(next: Keys) {
    keys = { claude: next.claude.trim(), groq: next.groq.trim(), openai: next.openai.trim(), sarvam: (next.sarvam ?? '').trim() }
    write(KEYS_KEY, JSON.stringify(keys))
  },
}

type Options = { method?: string; json?: unknown; form?: FormData; withKeys?: boolean; withSarvam?: boolean }

async function send(path: string, options: Options = {}): Promise<Response> {
  const headers: Record<string, string> = {}
  if (token) headers.Authorization = `Bearer ${token}`
  if (options.json !== undefined) headers['Content-Type'] = 'application/json'
  if (options.withKeys) {
    if (keys.claude) headers['X-Claude-Key'] = keys.claude
    if (keys.groq) headers['X-Groq-Key'] = keys.groq
    if (keys.openai) headers['X-OpenAI-Key'] = keys.openai
  }
  // only the "say it" check uses Sarvam, so the key travels with nothing else
  if (options.withSarvam && keys.sarvam) headers['X-Sarvam-Key'] = keys.sarvam
  let response: Response
  try {
    response = await fetch(BASE + path, {
      method: options.method ?? (options.json !== undefined || options.form ? 'POST' : 'GET'),
      headers,
      body: options.form ?? (options.json !== undefined ? JSON.stringify(options.json) : undefined),
    })
  } catch {
    throw new ApiError(0, 'Cannot reach the server. Check your internet connection and try again.')
  }
  if (response.ok) return response

  let message = ''
  try {
    message = (await response.json())?.error?.message ?? ''
  } catch {
    // no JSON body
  }
  if (response.status === 401 && !path.startsWith('/api/auth/')) {
    auth.setToken(null)
    onSignedOut()
    throw new ApiError(401, 'Your sign-in has expired. Please sign in again.')
  }
  // a gateway error with no message of our own means the request never reached the backend
  if (!message && response.status >= 502 && response.status <= 504)
    message = import.meta.env.DEV
      ? 'The backend is not running. Start it with "mvn spring-boot:run" in the backend folder, then try again.'
      : 'The server is starting up or unavailable. Wait a minute and try again.'
  throw new ApiError(response.status, message || `Request failed (${response.status}).`)
}

async function json<T>(path: string, options?: Options): Promise<T> {
  return (await send(path, options)).json() as Promise<T>
}

export type StartRequest = {
  kind: 'practice' | 'placement'
  mode?: string
  level?: string
  scenario?: string
  topic?: string
  /** debate: the learner's side */
  side?: 'for' | 'against' | 'random'
  tutorId: string
  options?: FeedbackOptions
}

export const api = {
  catalog: () => json<Catalog>('/api/catalog'),
  register: (email: string, password: string, name: string) =>
    json<AuthResult>('/api/auth/register', { json: { email, password, name } }),
  login: (email: string, password: string) => json<AuthResult>('/api/auth/login', { json: { email, password } }),
  me: () => json<Me>('/api/me'),
  updateSettings: (patch: Partial<Settings>) => json<Settings>('/api/me/settings', { method: 'PUT', json: patch }),
  forgetWeak: () => json<FocusView>('/api/me/weak', { method: 'DELETE' }),
  /** Saves the learner's level. `source` is 'placement' when a level check result was accepted. */
  setLevel: (level: string, source?: 'placement', sessionId?: number) =>
    json<LevelStatus>('/api/me/level', { method: 'PUT', json: { level, source, sessionId } }),

  startSession: (request: StartRequest) => json<StartResponse>('/api/sessions', { json: request, withKeys: true }),
  /** @param heard debate and group discussion: how much of the beat that was playing the learner heard */
  turn: (id: number, text: string, extra: Extra, heard?: Heard) =>
    json<TurnResponse>(`/api/sessions/${id}/turn`, { json: { text, extra, ...heard }, withKeys: true }),
  /** A group discussion carries on without the learner. */
  advance: (id: number, heard?: Heard) => json<AdvanceResponse>(`/api/sessions/${id}/advance`, { json: { ...heard }, withKeys: true }),
  steer: (id: number, kind: 'tutor' | 'level' | 'topic' | 'scenario', value: string) =>
    json<SteerResponse>(`/api/sessions/${id}/steer`, { json: { kind, value }, withKeys: true }),
  finish: (id: number) => json<FinishResponse>(`/api/sessions/${id}/finish`, { json: {}, withKeys: true }),
  history: () => json<SessionView[]>('/api/sessions'),
  detail: (id: number) => json<SessionDetail>(`/api/sessions/${id}`),
  deleteSession: async (id: number) => {
    await send(`/api/sessions/${id}`, { method: 'DELETE' })
  },

  /** @param context the sentence the word came from, so the meaning fits it */
  lookup: (word: string, level: string, context?: string) =>
    json<WordEntry>('/api/dictionary/lookup', { json: { word, level, context }, withKeys: true }),

  transcribe(wav: ArrayBuffer, level: string, assess: boolean) {
    const form = new FormData()
    form.append('file', new Blob([wav], { type: 'audio/wav' }), 'speech.wav')
    form.append('level', level)
    form.append('assess', String(assess))
    return json<Transcription>('/api/speech/transcribe', { form, withKeys: true })
  },
  /** The "say it" check: Sarvam writes down what it heard and the words of `target` come back marked. */
  checkSpoken(wav: ArrayBuffer, target: string) {
    const form = new FormData()
    form.append('file', new Blob([wav], { type: 'audio/wav' }), 'speech.wav')
    form.append('target', target)
    return json<SpokenCheck>('/api/speech/check', { form, withSarvam: true })
  },
  /** The "say it" check sound by sound, by the server's own pronunciation service: no key of the learner's is sent. */
  checkPronunciation(wav: ArrayBuffer, target: string) {
    const form = new FormData()
    form.append('file', new Blob([wav], { type: 'audio/wav' }), 'speech.wav')
    form.append('target', target)
    return json<PronunciationCheck>('/api/speech/pronunciation', { form })
  },
  async tts(text: string, slow: boolean, source: Exclude<VoiceSource, 'browser'>, tutorId: string): Promise<Blob> {
    return (await send('/api/speech/tts', { json: { text, slow, source, tutorId }, withKeys: true })).blob()
  },
}
