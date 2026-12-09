import type { CapacitorConfig } from '@capacitor/cli'

// The Android and iOS apps are this same web build inside a native shell.
const config: CapacitorConfig = {
  appId: 'com.boloenglish.app',
  appName: 'Bolo English',
  webDir: 'dist',
  server: {
    // the WebView origin is https://localhost on Android and capacitor://localhost on iOS;
    // both are in the backend's allowed origins (APP_CORS_ORIGINS)
    androidScheme: 'https',
  },
}

export default config
