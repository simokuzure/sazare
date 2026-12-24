import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import './index.css'
import App from './App.tsx'
import AppErrorBoundary from './components/AppErrorBoundary.tsx'
import { LanguageProvider } from './i18n/LanguageContext.tsx'

// Serif web fonts for devices without Noto Serif. Their ~200 KB of unicode-range rules load
// separately so they never delay the first paint; the font files are fetched only when used.
void import('@fontsource-variable/noto-serif-sc')
void import('@fontsource-variable/noto-serif-jp')

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <LanguageProvider>
      <AppErrorBoundary>
        <App />
      </AppErrorBoundary>
    </LanguageProvider>
  </StrictMode>,
)
