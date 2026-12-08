import { lazy, Suspense, useCallback, useRef, useState } from 'react'
import type { LeaveGuard } from './types/chatImport'
import PracticePage from './pages/PracticePage'
import type { Question } from './types/question'
import AppErrorBoundary from './components/AppErrorBoundary'
import NavIcon, { type NavIconName } from './components/NavIcon'
import './App.css'
import { useLanguage } from './i18n/LanguageContext'

const AnswerRecordsPage = lazy(() => import('./pages/AnswerRecordsPage'))
const LearningStatisticsPage = lazy(() => import('./pages/LearningStatisticsPage'))
const QuestionManagementPage = lazy(() => import('./pages/QuestionManagementPage'))
const ReviewPage = lazy(() => import('./pages/ReviewPage'))

type PageKey = NavIconName

function App() {
  const { english, learningMode, setLearningMode, t } = useLanguage()
  const [activePage, setActivePage] = useState<PageKey>('practice')
  const reviewLeaveGuard = useRef<LeaveGuard | null>(null)
  const handleReviewGuardChange = useCallback((guard: LeaveGuard | null) => { reviewLeaveGuard.current = guard }, [])
  const [questionDetailTarget, setQuestionDetailTarget] = useState<number | null>(null)
  const [practiceTarget, setPracticeTarget] = useState<{ question: Question; revision: number } | null>(null)
  const navItems: { key: PageKey; label: string }[] = [
    { key: 'practice', label: t('practice') },
    { key: 'reviews', label: t('reviewCards') },
    { key: 'answerRecords', label: t('answerHistory') },
    { key: 'questions', label: t('questionManagement') },
    { key: 'statistics', label: t('learningAnalytics') },
  ]

  function handleNavigate(page: PageKey) {
    if (page !== activePage && activePage === 'reviews' && reviewLeaveGuard.current && !reviewLeaveGuard.current()) return
    setQuestionDetailTarget(null)
    setActivePage(page)
  }

  function handleOpenQuestion(questionId: number) {
    if (activePage === 'reviews' && reviewLeaveGuard.current && !reviewLeaveGuard.current()) return
    setQuestionDetailTarget(questionId)
    setActivePage('questions')
  }

  function handlePracticeQuestion(question: Question) {
    if (activePage === 'reviews' && reviewLeaveGuard.current && !reviewLeaveGuard.current()) return
    setPracticeTarget((current) => ({ question, revision: (current?.revision ?? 0) + 1 }))
    setQuestionDetailTarget(null)
    setActivePage('practice')
  }

  const initialPracticeQuestion = practiceTarget?.question.questionType.includes(learningMode)
    ? practiceTarget.question
    : null

  return (
    <div className="app-shell">
      <a className="skip-link" href="#main-workspace">
        {english ? 'Skip to main content' : '跳到主要内容'}
      </a>
      <header className="app-header">
        <div className="app-header-inner">
          <div className="title-group">
            <button type="button" className="brand-link" onClick={() => handleNavigate('practice')} aria-label={t('backToPractice')}>
              <span className="brand-logo-image" aria-hidden="true" />
              <span className="brand-copy">
                <h1>{t('appTitle')}</h1>
                <span className="brand-tagline">{t('appTagline')}</span>
              </span>
            </button>
          </div>

          <div className="header-actions">
            <label className="language-select">
              <span className="sr-only">{t('learningMode')}</span>
              <select
                value={learningMode}
                aria-label={t('learningMode')}
                onChange={(event) => {
                  const mode = event.target.value === 'EN_TO_JA' ? 'EN_TO_JA' : 'ZH_TO_JA'
                  if (mode !== learningMode && activePage === 'reviews' && reviewLeaveGuard.current && !reviewLeaveGuard.current()) return
                  setLearningMode(mode)
                }}
              >
                <option value="ZH_TO_JA">{english ? 'ZH → JP' : '中 → 日'}</option>
                <option value="EN_TO_JA">EN → JP</option>
              </select>
              <svg viewBox="0 0 16 16" aria-hidden="true">
                <path d="m4 6 4 4 4-4" />
              </svg>
            </label>

            <nav className="top-nav" aria-label={t('mainNavigation')}>
              {navItems.map((item) => (
                <button
                  key={item.key}
                  type="button"
                  className={activePage === item.key ? 'nav-button is-active' : 'nav-button'}
                  aria-current={activePage === item.key ? 'page' : undefined}
                  onClick={() => handleNavigate(item.key)}
                >
                  <NavIcon name={item.key} />
                  <span className="nav-label">{item.label}</span>
                </button>
              ))}
            </nav>
          </div>
        </div>
      </header>

      <main id="main-workspace" className="workspace" tabIndex={-1}>
        <div hidden={activePage !== 'practice'}>
          <PracticePage key={`${learningMode}-${practiceTarget?.revision ?? 0}`} active={activePage === 'practice'} initialQuestion={initialPracticeQuestion} />
        </div>
        <AppErrorBoundary key={`${activePage}-${learningMode}`} scope="module">
          <Suspense fallback={<div className="surface" role="status">{english ? 'Loading page…' : '页面加载中…'}</div>}>
            {activePage === 'answerRecords' ? <AnswerRecordsPage key={learningMode} onOpenQuestion={handleOpenQuestion} /> : null}
            {activePage === 'statistics' ? <LearningStatisticsPage key={learningMode} /> : null}
            {activePage === 'questions' ? <QuestionManagementPage key={learningMode} initialQuestionId={questionDetailTarget} onPracticeQuestion={handlePracticeQuestion} /> : null}
            {activePage === 'reviews' ? <ReviewPage key={learningMode} onLeaveGuardChange={handleReviewGuardChange} /> : null}
          </Suspense>
        </AppErrorBoundary>
      </main>
    </div>
  )
}

export default App
