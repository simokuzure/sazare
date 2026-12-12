export type ScoreTone = 'perfect' | 'excellent' | 'good' | 'danger' | 'muted'

export function getScoreTone(score: number | null | undefined): ScoreTone {
  if (score == null || !Number.isFinite(score)) return 'muted'
  if (score === 100) return 'perfect'
  if (score >= 80) return 'excellent'
  if (score >= 60) return 'good'
  return 'danger'
}

export function scoreToneClassName(score: number | null | undefined, className?: string) {
  return [className, 'score-value', `is-${getScoreTone(score)}`].filter(Boolean).join(' ')
}

// One grading mark per score band, stamped like a teacher's red seal.
export const SCORE_SEAL_BY_TONE: Record<ScoreTone, string> = {
  perfect: '満',
  excellent: '優',
  good: '良',
  danger: '再',
  muted: '',
}

export function formatScore(score: number | null | undefined) {
  return score == null ? '-' : score.toFixed(2)
}
