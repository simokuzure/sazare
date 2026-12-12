import type { ReactNode } from 'react'
import { formatScore, getScoreTone, SCORE_SEAL_BY_TONE, scoreToneClassName } from '../utils/score'

const MAX_SCORE = 100

type ScoreSummaryProps = {
  label: string
  score: number | null
  badge?: ReactNode
}

export default function ScoreSummary({ label, score, badge }: ScoreSummaryProps) {
  const tone = getScoreTone(score)

  return (
    <div className={`score-summary is-${tone}`}>
      <div className="score-summary-copy">
        <span>{label}</span>
        <strong className={scoreToneClassName(score)}>
          {formatScore(score)}
          <small>/ {MAX_SCORE}</small>
        </strong>
        {badge ? <div className="score-summary-badge">{badge}</div> : null}
      </div>
      <span className="score-seal" aria-hidden="true">
        <span className="score-seal-mark">{SCORE_SEAL_BY_TONE[tone] || '—'}</span>
      </span>
    </div>
  )
}
