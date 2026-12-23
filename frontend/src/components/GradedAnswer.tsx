import type { AnswerErrorAnalysis, AnswerScores } from '../types/review'
import { useLanguage } from '../i18n/LanguageContext'
import AnnotatedAnswer from './AnnotatedAnswer'
import ScoreSummary from './ScoreSummary'

export type ScoreLabels = Record<keyof AnswerScores, string>

type GradedReview = {
  userAnswerId: number
  totalScore: number
  scores: AnswerScores
  errorAnalysis: AnswerErrorAnalysis[]
}

type GradedAnswerProps = {
  label: string
  answer: string
  review: GradedReview | null
  scoreLabels: ScoreLabels
  suggestion?: { label: string; content: string } | null
}

const SCORE_KEYS: (keyof AnswerScores)[] = [
  'grammarVocabularyScore',
  'naturalFluencyScore',
  'scenarioAdaptationScore',
  'informationCompletenessScore',
]

export function GradedScores({ scores, labels }: { scores: AnswerScores; labels: ScoreLabels }) {
  return (
    <dl className="graded-scores">
      {SCORE_KEYS.map((key) => (
        <div key={key}>
          <dt>{labels[key]}</dt>
          <dd>{scores[key]}</dd>
          <meter min={0} max={100} value={scores[key]} aria-hidden="true" />
        </div>
      ))}
    </dl>
  )
}

export default function GradedAnswer({ label, answer, review, scoreLabels, suggestion }: GradedAnswerProps) {
  const { text } = useLanguage()
  return (
    <section className="submitted-answer graded-answer">
      <span className="label">{label}</span>
      <AnnotatedAnswer answer={answer} errors={review?.errorAnalysis ?? []} />
      {suggestion ? (
        <figure className="best-expression">
          <figcaption>{suggestion.label}</figcaption>
          <p lang="ja">{suggestion.content}</p>
        </figure>
      ) : null}
      {review ? <ScoreSummary key={review.userAnswerId} label={text('总分', 'Total score')} score={review.totalScore} /> : null}
      {review ? <GradedScores scores={review.scores} labels={scoreLabels} /> : null}
    </section>
  )
}
