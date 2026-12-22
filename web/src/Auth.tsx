import { useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError, api } from './api'
import type { AuthResult, Catalog } from './types'
import { Icon } from './ui'

export function AuthScreen({ catalog, onSignedIn }: { catalog: Catalog; onSignedIn: (result: AuthResult) => void }) {
  const [mode, setMode] = useState<'login' | 'register'>('login')
  const [name, setName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    setError('')
    setBusy(true)
    try {
      onSignedIn(mode === 'login' ? await api.login(email, password) : await api.register(email, password, name))
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Something went wrong. Please try again.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="auth">
      <section className="auth-hero">
        <div className="brand">
          <img className="logo" src="/icon.svg" alt="" />
          <div className="name">{catalog.brand.name}</div>
        </div>
        <h1>Speak English with confidence.</h1>
        <p>Practise spoken English with a tutor that listens, corrects you and remembers what you keep getting wrong.</p>
        <ul className="auth-points">
          <li>
            <Icon name="mic" size={20} />
            <div>
              <b>Talk, don't type</b>
              <span>Hold the mic and have a real conversation, a debate or a group discussion.</span>
            </div>
          </li>
          <li>
            <Icon name="ear" size={20} />
            <div>
              <b>Corrections on every turn</b>
              <span>Grammar, word choice, pronunciation and fluency, each scored out of 10.</span>
            </div>
          </li>
          <li>
            <Icon name="chart" size={20} />
            <div>
              <b>A level that moves with you</b>
              <span>A report after each session, and strong sessions in a row take you up a level.</span>
            </div>
          </li>
        </ul>
      </section>
      <form className="auth-card" onSubmit={submit}>
        <h2>{mode === 'login' ? 'Welcome back' : 'Create your account'}</h2>
        <p className="exp">{mode === 'login' ? 'Sign in to carry on where you left off.' : 'It takes a minute. Your sessions and level are saved to your account.'}</p>
        {mode === 'register' && (
          <label>
            Your name
            <input value={name} onChange={(e) => setName(e.target.value)} autoComplete="name" required maxLength={80} />
          </label>
        )}
        <label>
          Email
          <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} autoComplete="email" required />
        </label>
        <label>
          Password {mode === 'register' && <span className="exp">(at least 8 characters)</span>}
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
            required
            minLength={mode === 'register' ? 8 : undefined}
          />
        </label>
        {error && (
          <div className="form-error" role="alert">
            {error}
          </div>
        )}
        <button className="primary big" disabled={busy}>
          {busy ? 'Please wait…' : mode === 'login' ? 'Sign in' : 'Create account'}
        </button>
        <button
          type="button"
          className="link"
          onClick={() => {
            setMode(mode === 'login' ? 'register' : 'login')
            setError('')
          }}
        >
          {mode === 'login' ? 'New here? Create an account' : 'Already have an account? Sign in'}
        </button>
      </form>
    </div>
  )
}
