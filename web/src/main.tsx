import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import '@fontsource-variable/plus-jakarta-sans'
import '@fontsource-variable/bricolage-grotesque'
import './styles.css'
import App from './App.tsx'
import { applyTheme, initialTheme } from './ui'

applyTheme(initialTheme())

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
)

// Installable on the web. Skipped inside the native apps (their files are already on the device) and in development.
const native = location.protocol === 'capacitor:' || (location.protocol === 'https:' && location.hostname === 'localhost')
if ('serviceWorker' in navigator && import.meta.env.PROD && !native) {
  window.addEventListener('load', () => {
    navigator.serviceWorker.register('/sw.js').catch(() => {})
  })
}
