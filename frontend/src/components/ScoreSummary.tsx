import { formatScore, getScoreTone, scoreToneClassName, type ScoreTone } from '../utils/score'

const MAX_SCORE = 100
const RING_RADIUS = 26
const RING_CIRCUMFERENCE = 2 * Math.PI * RING_RADIUS

// A single grading mark per score band, stamped like a teacher's red seal.
const SEAL_BY_TONE: Record<ScoreTone, string> = {
  perfect: '満',
  excellent: '優',
  good: '良',
  danger: '再',
  muted: '—',
}

type ScoreSummaryProps = {
  label: string
  score: number
}

export default function ScoreSummary({ label, score }: ScoreSummaryProps) {
  const tone = getScoreTone(score)
  const ratio = Math.min(Math.max(score / MAX_SCORE, 0), 1)

  return (
    <div className={`score-summary is-${tone}`}>
      <svg className="score-ring" viewBox="0 0 64 64" aria-hidden="true">
        <circle className="score-ring-track" cx="32" cy="32" r={RING_RADIUS} />
        <circle
          className="score-ring-value"
          cx="32"
          cy="32"
          r={RING_RADIUS}
          strokeDasharray={`${RING_CIRCUMFERENCE * ratio} ${RING_CIRCUMFERENCE}`}
        />
      </svg>
      <div className="score-summary-copy">
        <span>{label}</span>
        <strong className={scoreToneClassName(score)}>
          {formatScore(score)}
          <small>/ {MAX_SCORE}</small>
        </strong>
      </div>
      <span className="score-seal" aria-hidden="true">
        <span className="score-seal-mark">{SEAL_BY_TONE[tone]}</span>
      </span>
    </div>
  )
}
