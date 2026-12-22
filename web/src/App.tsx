import { useEffect, useState } from 'react'
import { ApiError, api, auth } from './api'
import { AuthScreen } from './Auth'
import { TutorScreen } from './Tutor'
import type { Catalog, Me } from './types'

type State =
  | { phase: 'loading' }
  | { phase: 'error'; message: string }
  | { phase: 'signedOut'; catalog: Catalog }
  | { phase: 'ready'; catalog: Catalog; me: Me }

export default function App() {
  const [state, setState] = useState<State>({ phase: 'loading' })
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    let cancelled = false
    setState({ phase: 'loading' })
    ;(async () => {
      try {
        const catalog = await api.catalog()
        document.title = catalog.brand.name
        // a login that the server stops accepting mid-session drops back to the sign-in screen
        auth.onSignedOut(() => !cancelled && setState({ phase: 'signedOut', catalog }))
        if (!auth.hasToken()) {
          if (!cancelled) setState({ phase: 'signedOut', catalog })
          return
        }
        const me = await api.me()
        if (!cancelled) setState({ phase: 'ready', catalog, me })
      } catch (e) {
        if (cancelled) return
        if (e instanceof ApiError && e.status === 401) return // onSignedOut has already switched the screen
        setState({ phase: 'error', message: e instanceof Error ? e.message : 'Could not start the app.' })
      }
    })()
    return () => {
      cancelled = true
    }
  }, [attempt])

  if (state.phase === 'loading')
    return (
      <div className="splash" role="status">
        <img className="splash-logo" src="/icon.svg" alt="" />
        <span className="spinner" aria-hidden="true" />
        <span className="exp">Loading…</span>
      </div>
    )
  if (state.phase === 'error')
    return (
      <div className="splash">
        <img className="splash-logo" src="/icon.svg" alt="" />
        <p>{state.message}</p>
        <button className="primary" onClick={() => setAttempt(attempt + 1)}>
          Try again
        </button>
      </div>
    )
  if (state.phase === 'signedOut')
    return (
      <AuthScreen
        catalog={state.catalog}
        onSignedIn={(result) => {
          auth.setToken(result.token)
          setState({ phase: 'ready', catalog: state.catalog, me: result })
        }}
      />
    )
  return (
    <TutorScreen
      key={state.me.user.id}
      catalog={state.catalog}
      me={state.me}
      onSignOut={() => setState({ phase: 'signedOut', catalog: state.catalog })}
    />
  )
}
