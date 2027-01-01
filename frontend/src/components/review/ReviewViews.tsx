import { useState, type ReactNode } from 'react'
import { GradedScores } from '../GradedAnswer'
import ScoreSummary from '../ScoreSummary'
import SpeechInput from '../SpeechInput'
import { useSpeechInput } from '../../hooks/useSpeechInput'
import PageHeader from '../PageHeader'
import Illustration from '../Illustration'
import ExpressionVariantsPanel, { type SavedExpressions } from '../ExpressionVariantsPanel'
import ReviewList from '../ReviewList'
import StatusNotice from '../StatusNotice'
import { useLanguage } from '../../i18n/LanguageContext'
import type { PracticeNotice } from '../../types/api'
import type {
  DerivedGenerationStatus,
  ReviewAttemptHistory,
  ReviewAttemptResult,
  ReviewCardDetail,
  ReviewCycleProgress,
} from '../../types/review'
import type { ErrorCandidateState } from '../errorConfirmation'
import { scoreToneClassName } from '../../utils/score'
import { getTagDisplayName } from '../../utils/tag'
import { formatDateTime } from './reviewPresentation'

export function ReviewCardOverview({ detail, loading, error, notice, deleting, onStart, onStartEarly, onReload, onBack, onDelete }: {
  detail: ReviewCardDetail | null
  loading: boolean
  error: string | null
  notice: PracticeNotice | null
  deleting: boolean
  onStart: () => void
  onStartEarly: () => void
  onReload: () => void
  onBack: () => void
  onDelete: () => void
}) {
  const { text } = useLanguage()
  return <section className="page-content target-page review-page review-subview-page" aria-label={text('复习卡片查看', 'Review card details')}>
    <PageHeader eyebrow={text('复习卡片', 'Review cards')} title={text('复习卡片详情', 'Review card details')} actions={<><button type="button" disabled={deleting} onClick={onBack}>{text('返回列表', 'Back to list')}</button><button type="button" disabled={loading || deleting} onClick={onReload}>{text('重新加载', 'Reload')}</button><button type="button" className="danger-button" disabled={!detail || deleting} onClick={onDelete}>{deleting ? text('删除中', 'Deleting') : text('删除卡片', 'Delete card')}</button></>} />
    <section className="surface review-surface review-detail-surface">
      {notice ? <StatusNotice notice={notice} className="review-notice" /> : null}
      {loading && !detail ? <p className="loading-text" role="status" aria-live="polite">{text('正在加载卡片详情...', 'Loading card details...')}</p> : null}
      {error ? <StatusNotice notice={{ kind: 'error', title: text('卡片加载失败', 'Could not load card'), message: error }} className="review-notice" actionLabel={text('重新加载', 'Reload')} onAction={onReload} /> : null}
      {detail ? <>
        {detail.progress ? <ReviewCycleSummary detail={detail} progress={detail.progress} /> : null}
        <ReviewCardHeading detail={detail} showDescription action={<ReviewOverviewAction detail={detail} onStart={onStart} onStartEarly={onStartEarly} />} />
        <ReviewAttemptHistoryList attempts={detail.reviewAttempts} />
      </> : null}
    </section>
  </section>
}

export function ReviewDetailView({ detail, loading, error, answerText, submitting, derivedGenerating, earlyReview, notice, onAnswerChange, onSubmit, onGenerate, onReload, onBack }: {
  detail: ReviewCardDetail | null
  loading: boolean
  error: string | null
  answerText: string
  submitting: boolean
  derivedGenerating: boolean
  earlyReview: boolean
  notice: PracticeNotice | null
  onAnswerChange: (value: string) => void
  onSubmit: () => void
  onGenerate: () => void
  onReload: () => void
  onBack: () => void
}) {
  const { text, learningMode } = useLanguage()
  const speech = useSpeechInput({
    contextKey: `${learningMode}:${detail?.id}:${detail?.currentQuestion?.cycleQuestionId}`,
    enabled: detail?.reviewState === 'READY' && !!detail.currentQuestion && !loading && !submitting && !derivedGenerating,
    value: answerText,
    maxLength: 2000,
    onChange: onAnswerChange,
  })
  return <section className="page-content target-page review-page review-subview-page" aria-label={text('复习答题', 'Review answer')}>
    <PageHeader eyebrow={text('复习卡片', 'Review cards')} title={earlyReview ? text('提前复习', 'Early review') : text('复习答题', 'Review answer')} actions={<><button type="button" disabled={submitting} onClick={onBack}>{text('返回列表', 'Back to list')}</button><button type="button" disabled={loading || submitting || derivedGenerating} onClick={onReload}>{text('重新加载', 'Reload')}</button></>} />
    <section className="surface review-surface review-detail-surface">
      {loading && !detail ? <p className="loading-text" role="status" aria-live="polite">{text('正在加载卡片详情...', 'Loading card details...')}</p> : null}
      {error ? <StatusNotice notice={{ kind: 'error', title: text('卡片加载失败', 'Could not load card'), message: error }} className="review-notice" actionLabel={text('重新加载', 'Reload')} onAction={onReload} /> : null}
      {detail ? <>
        {detail.progress ? <ReviewCycleSummary detail={detail} progress={detail.progress} /> : null}
        {earlyReview ? <div className="notice review-early-notice"><strong>{text('提前复习', 'Early review')}</strong><p>{text('本次作答会正式更新周期进度，下次复习时间从今天开始计算。', 'This attempt updates the cycle and recalculates the next review from today.')}</p></div> : null}
        {notice ? <StatusNotice notice={notice} className="review-notice" /> : null}
        {detail.reviewState === 'READY' && detail.currentQuestion ? <div className="review-attempt-grid">
          <section className="review-question-block"><div className="section-title"><span className="label">{detail.currentQuestion.questionRole === 'DERIVED' ? text('衍生题', 'Derived question') : text('原题', 'Original question')}</span><strong>{text('请翻译为日语', 'Translate into Japanese')}</strong></div><p className="review-question-source">{detail.currentQuestion.sourceText}</p>{detail.currentQuestion.contextText ? <p className="review-question-context"><strong>{text('语境：', 'Context: ')}</strong>{detail.currentQuestion.contextText}</p> : null}<QuestionMetadata detail={detail} /></section>
          <section className="review-answer-block"><div className="section-title"><span className="label">{text('作答', 'Answer')}</span><strong>{text('输入日语答案', 'Enter your Japanese answer')}</strong></div><textarea lang="ja" aria-label={text('复习日语答案', 'Review answer in Japanese')} value={answerText} maxLength={2000} disabled={submitting || speech.busy} placeholder={text('请输入日语答案', 'Enter your Japanese answer')} onChange={(event) => onAnswerChange(event.target.value)} /><SpeechInput speech={speech}><div className="review-answer-footer"><div className="action-row"><button type="button" disabled={submitting || speech.busy || answerText.length === 0} onClick={() => onAnswerChange('')}>{text('清空', 'Clear')}</button><button type="button" className="primary-button" disabled={submitting || speech.busy || !answerText.trim()} onClick={onSubmit}>{submitting ? text('评分中', 'Scoring') : earlyReview ? text('提交提前复习', 'Submit early review') : text('提交答案', 'Submit answer')}</button></div></div></SpeechInput></section>
        </div> : null}
        {detail.reviewState === 'READY' && detail.currentQuestion ? <p className="review-answer-helper">{text('提交后将显示评分、标准答案和下一步复习安排。', 'After submitting, you will see the score, standard answers, and next review steps.')}</p> : null}
        {detail.reviewState === 'WAITING' ? <StateMessage title={text('等待下次复习', 'Waiting for next review')} message={text(`下次到期时间：${formatDateTime(detail.dueAt)}。到期前不能提交答案。`, `Next due: ${formatDateTime(detail.dueAt)}. Answers cannot be submitted before then.`)} /> : null}
        {detail.reviewState === 'DERIVED_GENERATION_REQUIRED' ? <StateMessage title={text('需要生成衍生题', 'Generate a derived question')} message={detail.progress
          ? text(`本周期原题已通过，当前净成功 ${detail.progress.netSuccessCount} 次，尚未达到目标 ${detail.progress.targetSuccessCount} 次。生成一道衍生题继续积累净成功。`, `The original question passed. Current net successes: ${detail.progress.netSuccessCount}; target: ${detail.progress.targetSuccessCount}. Generate a derived question to continue.`)
          : text('本周期原题已通过，生成一道衍生题继续积累净成功。', 'The original question passed. Generate a derived question to continue.')} actionLabel={derivedGenerating ? text('生成中', 'Generating') : text('生成衍生题', 'Generate question')} actionDisabled={derivedGenerating || loading} onAction={onGenerate} /> : null}
        {detail.reviewState === 'MASTERED' ? <StateMessage title={text('本周期已掌握', 'Cycle mastered')} message={text(`完成时间：${formatDateTime(detail.masteredAt)}。再次在普通练习中记录同一复习重点时，会开启下一周期。`, `Completed: ${formatDateTime(detail.masteredAt)}. Saving the same focus from regular practice starts a new cycle.`)} /> : null}
      </> : null}
    </section>
  </section>
}

function ReviewCardHeading({ detail, showDescription, action }: { detail: ReviewCardDetail; showDescription: boolean; action?: ReactNode }) {
  const { text } = useLanguage()
  const expression = detail.focusType === 'EXPRESSION'
  const originalExpression = expression ? detail.originalExpression : null
  return <div className="review-card-heading"><div><span className="label">{expression ? text('表达', 'Expression') : `${detail.errorTypeName} · ${detail.errorTypeCode}`}</span><h2>{detail.userErrorTypeName}</h2>{showDescription ? <>
    {originalExpression ? <p>{text('原来的说法：', 'Original phrasing: ')}<span lang="ja">{originalExpression}</span></p> : null}
    {detail.userErrorTypeDescription || !originalExpression ? <p>{detail.userErrorTypeDescription || text('暂无说明', 'No description')}</p> : null}
  </> : null}</div>{action}</div>
}

function ReviewOverviewAction({ detail, onStart, onStartEarly }: { detail: ReviewCardDetail; onStart: () => void; onStartEarly: () => void }) {
  const { text } = useLanguage()
  if (detail.reviewState === 'READY') return <div className="review-overview-action"><span>{text('当前卡片已到期', 'This card is due')}</span><button type="button" className="primary-button" onClick={onStart}>{text('开始复习', 'Start review')}</button></div>
  if (detail.reviewState === 'WAITING') return <div className="review-overview-action"><span>{text(`下次到期：${formatDateTime(detail.dueAt)}`, `Next due: ${formatDateTime(detail.dueAt)}`)}</span><button type="button" className="primary-button" onClick={onStartEarly}>{text('提前复习', 'Review early')}</button></div>
  if (detail.reviewState === 'DERIVED_GENERATION_REQUIRED') return <div className="review-overview-action"><span>{text('需要继续本周期', 'Continue this cycle')}</span><button type="button" className="primary-button" onClick={onStart}>{text('继续复习', 'Continue review')}</button></div>
  return <div className="review-overview-action"><span>{text('当前卡片已掌握', 'This card is mastered')}</span></div>
}

function ReviewCycleSummary({ detail, progress, dueAt, derivedStatus }: { detail: ReviewCardDetail | null; progress: ReviewCycleProgress; dueAt?: string | null; derivedStatus?: DerivedGenerationStatus }) {
  const { text } = useLanguage()
  const [scheduleOpen, setScheduleOpen] = useState(false)
  const fsrs = detail?.schedulingAlgorithm === 'FSRS6'
  const baseTarget = progress.baseTargetSuccessCount ?? progress.targetSuccessCount
  const extraTarget = progress.extraTargetSuccessCount ?? 0
  const hasScheduleDetails = Boolean(detail || progress.baseTargetSuccessCount !== undefined)
  const resolvedDueAt = dueAt === undefined ? detail?.dueAt : dueAt

  return <section className={`review-cycle-summary${fsrs ? ' has-fsrs' : ''}`} aria-label={text('复习周期摘要', 'Review cycle summary')}>
    <div className="review-cycle-ribbon">
      <div className="review-cycle-metrics">
        <div><span>{text('当前周期', 'Cycle')}</span><strong>{text(`第 ${progress.cycleNo} 轮`, `Cycle ${progress.cycleNo}`)}</strong></div>
        <div className="review-cycle-progress"><span>{text('净成功', 'Net success')}</span><ProgressBar progress={progress} compact /></div>
        <div><span>{text('原题通过', 'Originals')}</span><strong>{progress.originalPassedCount} / {progress.originalQuestionCount}</strong></div>
        <div><span>{text('待处理', 'Pending')}</span><strong>{progress.retryQuestionCount + progress.pendingQuestionCount}</strong></div>
        {resolvedDueAt ? <div><span>{text('下次到期', 'Next due')}</span><strong>{formatDateTime(resolvedDueAt)}</strong></div> : null}
      </div>
      {derivedStatus === 'PENDING' || derivedStatus === 'SUCCEEDED' ? <span className={`review-derived-ready${derivedStatus === 'PENDING' ? ' is-pending' : ''}`} role="status">
        {derivedStatus === 'PENDING' ? text('衍生题生成中', 'Generating derived question') : text('衍生题已生成', 'Derived question ready')}
      </span> : null}
      {hasScheduleDetails ? (
        <button
          type="button"
          className="review-fsrs-toggle"
          aria-expanded={scheduleOpen}
          onClick={() => setScheduleOpen((open) => !open)}
        >
          <span>{fsrs ? text('FSRS 详情', 'FSRS details') : text('周期详情', 'Schedule details')}</span>
          <span className={scheduleOpen ? 'review-fsrs-caret is-open' : 'review-fsrs-caret'} aria-hidden="true">▾</span>
        </button>
      ) : null}
    </div>
    {hasScheduleDetails && scheduleOpen ? (
      <dl className="review-cycle-schedule review-cycle-schedule-drawer">
        {progress.baseTargetSuccessCount !== undefined ? <div className="review-cycle-target"><dt>{text(`目标 ${progress.targetSuccessCount} 次`, `Target ${progress.targetSuccessCount}`)}</dt><dd>{text(`基础 ${baseTarget} + 追加 ${extraTarget}（本周期未通过 ${progress.failedReviewCount} 次）`, `base ${baseTarget} + extra ${extraTarget} (${progress.failedReviewCount} failures this cycle)`)}</dd></div> : null}
        {detail ? <>
          {fsrs ? <><div><dt>FSRS</dt><dd>{text(`目标记忆率 ${Math.round((detail.desiredRetention ?? 0.95) * 100)}%`, `Desired retention ${Math.round((detail.desiredRetention ?? 0.95) * 100)}%`)}</dd></div><div><dt>{text('难度', 'Difficulty')}</dt><dd>{detail.fsrsDifficulty?.toFixed(2) ?? '—'}</dd></div><div><dt>{text('稳定性', 'Stability')}</dt><dd>{detail.fsrsStability == null ? '—' : text(`${detail.fsrsStability.toFixed(2)} 天`, `${detail.fsrsStability.toFixed(2)} days`)}</dd></div></> : <div><dt>{text('难度', 'Ease')}</dt><dd>{detail.easeFactor.toFixed(4)}</dd></div>}
          <div><dt>{text('连续通过', 'Pass streak')}</dt><dd>{detail.repetitionCount}</dd></div>
          <div><dt>{text('间隔', 'Interval')}</dt><dd>{text(`${detail.intervalDays} 天`, `${detail.intervalDays} days`)}</dd></div>
          <div><dt>{text('累计未通过', 'Total failures')}</dt><dd>{detail.lapseCount}</dd></div>
          <div><dt>{text('下次到期', 'Next due')}</dt><dd>{formatDateTime(resolvedDueAt)}</dd></div>
        </> : null}
      </dl>
    ) : null}
  </section>
}

function ReviewAttemptHistoryList({ attempts }: { attempts: ReviewAttemptHistory[] }) {
  const { text } = useLanguage()
  return <section className="review-attempt-history" aria-label={text('复习记录', 'Review history')}>
    <div className="review-history-heading"><div className="section-title"><span className="label">{text('历史', 'History')}</span><strong>{text('复习记录', 'Review history')}</strong></div><span>{text(`共 ${attempts.length} 次`, `${attempts.length} attempts`)}</span></div>
    {attempts.length === 0 ? <div className="empty-state"><Illustration name="empty-reviews" />{text('还没有复习记录，完成第一次复习后会显示在这里。', 'No reviews yet. Your first attempt will appear here.')}</div> : <ol className="review-attempt-history-list">
      {attempts.map((attempt, index) => <li key={attempt.id}>
        <div className="review-attempt-history-header">
          <div className="review-attempt-history-meta"><span className="review-attempt-index" aria-hidden="true">{String(index + 1).padStart(2, '0')}</span><time dateTime={attempt.createdAt}>{formatDateTime(attempt.createdAt)}</time><span>{text(`第 ${attempt.cycleNo} 周期`, `Cycle ${attempt.cycleNo}`)}</span><span aria-hidden="true">·</span><span>{attempt.questionRole === 'DERIVED' ? text('衍生题', 'Derived') : text('原题', 'Original')}</span></div>
          <div className="review-attempt-history-summary"><span className={`review-attempt-result ${attempt.result === 'PASS' ? 'is-pass' : 'is-fail'}`}>{attempt.result === 'PASS' ? text('通过', 'Passed') : text('失败', 'Failed')}</span><strong className={scoreToneClassName(attempt.totalScore)}>{text(`总分 ${formatReviewAttemptScore(attempt.totalScore)}`, `Score ${formatReviewAttemptScore(attempt.totalScore)}`)}</strong><span>{text('质量', 'Quality')} {attempt.quality} / 5</span></div>
        </div>
        <div className="review-attempt-history-content"><div className="review-attempt-question"><span>{text('题目', 'Question')}</span><p>{attempt.sourceText}</p></div><div className="review-attempt-reference"><span>{text('参考答案', 'Reference answer')}</span><p lang={attempt.referenceAnswer ? 'ja' : undefined}>{attempt.referenceAnswer || text('暂无参考答案。', 'No reference answer.')}</p></div><div className="review-attempt-answer"><span>{text('你的答案', 'Your answer')}</span><p lang="ja">{attempt.answerText}</p></div></div>
      </li>)}
    </ol>}
  </section>
}

export function ReviewResultView({ card, result, submittedQuestionSource, submittedAnswer, candidates, savedExpressions, notice, derivedGenerating, nextCardLoading, onGenerate, onOpenErrorConfirmation, onExpressionSaved, onContinueEarly, onNext, onBack, children }: {
  card: ReviewCardDetail | null
  result: ReviewAttemptResult
  submittedQuestionSource: string
  submittedAnswer: string
  candidates: ErrorCandidateState[]
  savedExpressions: SavedExpressions
  notice: PracticeNotice | null
  derivedGenerating: boolean
  nextCardLoading: boolean
  onGenerate: () => void
  onOpenErrorConfirmation: () => void
  onExpressionSaved: (cardKey: keyof SavedExpressions, expression: string) => void
  onContinueEarly: () => void
  onNext: () => void
  onBack: () => void
  children: ReactNode
}) {
  const { text } = useLanguage()
  const passed = result.result === 'PASS'
  const savedCount = candidates.filter((candidate) => candidate.saved).length
  return <section className="page-content target-page review-page review-subview-page" aria-label={text('复习结果', 'Review result')}>
    <PageHeader
      eyebrow={text('复习卡片', 'Review cards')}
      title={text('复习评分', 'Review score')}
      description={card ? `${card.userErrorTypeName} · ${text(`第 ${result.progress.cycleNo} 周期`, `Cycle ${result.progress.cycleNo}`)}` : undefined}
      actions={<><button type="button" disabled={nextCardLoading} onClick={onBack}>{text('返回列表', 'Back to list')}</button>{result.cardStatus === 'ACTIVE' ? <button type="button" disabled={nextCardLoading || derivedGenerating} onClick={onContinueEarly}>{text('继续提前复习', 'Review early again')}</button> : null}<button type="button" className="primary-button" disabled={nextCardLoading} onClick={onNext}>{nextCardLoading ? text('加载中', 'Loading') : text('复习下一张', 'Review next card')}</button></>}
    />
    <section className="surface review-surface review-result-surface">
      <ReviewCycleSummary detail={card} progress={result.progress} dueAt={result.nextDueAt} derivedStatus={result.derivedGenerationStatus} />
      {notice ? <StatusNotice notice={notice} className="review-notice" /> : null}
      {result.derivedGenerationStatus === 'FAILED' ? <div className="review-generation-row"><div><strong>{text('衍生题生成失败', 'Derived question generation failed')}</strong><p>{text('本次评分和复习进度已经保存，可单独重试生成。', 'The score and progress were saved. You can retry generation separately.')}</p></div><button type="button" className="primary-button" disabled={derivedGenerating} onClick={onGenerate}>{derivedGenerating ? text('生成中', 'Generating') : text('重试生成', 'Retry generation')}</button></div> : null}

      <div className="review-result-grid">
        <section className="surface review-result-comparison-card" data-review-passed={passed} aria-label={text('原题与对照', 'Prompt and comparison')}>
          <div className="section-title review-result-card-header">
            <div>
              <span className="label">{text('原题对照', 'Comparison')}</span>
              <strong>{text('原题与对照', 'Prompt & comparison')}</strong>
            </div>
            <span className={`review-focus-pill ${result.targetErrorResolved ? 'is-mastered' : 'is-needs-practice'}`}>
              {result.targetErrorResolved ? text('目标重点已掌握', 'Focus mastered') : text('目标重点待加强', 'Needs practice')}
            </span>
          </div>
          <div className="review-answer-comparison">
            <div className="review-result-row review-result-question"><span>{text('原题', 'Original question')}</span><p>{submittedQuestionSource}</p></div>
            <div className="review-result-row review-result-user-answer"><span>{text('你的作答', 'Your answer')}</span><p lang="ja">{submittedAnswer}</p></div>
            {result.standardAnswers.length > 0 ? [...result.standardAnswers].sort((left, right) => left.sortOrder - right.sortOrder).map((answer) => <div className="review-result-row review-result-standard-answer" key={answer.id}><span>{answer.primaryAnswer ? text('标准参考答案', 'Standard answer') : text('参考答案', 'Reference answer')}</span><p lang="ja">{answer.answerText}</p></div>) : <div className="review-result-row review-result-standard-answer"><span>{text('标准参考答案', 'Standard answer')}</span><p>{text('暂无标准答案。', 'No standard answers.')}</p></div>}
          </div>
        </section>

        <section className="surface review-result-score-card" aria-label={text('本次评分结果', 'Score result')}>
          <div className="section-title">
            <span className="label">{passed ? text('回答通过', 'Passed') : text('需要重试', 'Retry needed')}</span>
            <strong>{text('本次评分结果', 'Score result')}</strong>
          </div>
          <div className="graded-answer">
            <ScoreSummary
              label={passed ? text('本次评分 · 通过', 'Score · Passed') : text('本次评分 · 需重试', 'Score · Retry needed')}
              score={result.totalScore}
              badge={<span className="score-quality-pill">{text(`复习质量 ${result.quality} / 5`, `Review quality ${result.quality} / 5`)}</span>}
            />
            <GradedScores
              scores={result.scores}
              labels={{
                grammarVocabularyScore: text('语法词汇', 'Grammar'),
                naturalFluencyScore: text('自然流畅', 'Fluency'),
                scenarioAdaptationScore: text('场景适配', 'Context'),
                informationCompletenessScore: text('信息完整', 'Complete'),
              }}
            />
          </div>
          {result.feedback ? <p className="review-result-feedback">{result.feedback}</p> : null}
          <p className="review-focus-explanation">
            {result.targetErrorResolved
              ? text('本次回答已经体现当前复习重点。', 'This answer demonstrates the current review focus.')
              : text('下一次仍会优先重试这道题。', 'This question will remain a priority for the next attempt.')}
          </p>

          {result.expressionVariants ? <ExpressionVariantsPanel
            key={result.userAnswerId}
            variants={result.expressionVariants}
            sourceText={submittedQuestionSource}
            userAnswerId={result.userAnswerId}
            answerText={submittedAnswer}
            saved={savedExpressions}
            onSaved={onExpressionSaved}
          /> : null}

          <section className="review-error-candidates">
            <ReviewList title={text('候选新错误', 'Candidate errors')} emptyText={text('本次未发现需要确认的新错误。', 'No new errors require confirmation.')} items={result.errorAnalysis}>
              {(item) => <div><span>{item.errorTypeName} / {item.severity}</span><strong lang="ja">{item.original}</strong><p>{item.issue}</p><p>{item.suggestion}</p></div>}
            </ReviewList>
            <div className="error-record-action">
              <span>{result.errorAnalysis.length > 0 ? text(`${savedCount} / ${result.errorAnalysis.length} 项已加入复习卡片`, `${savedCount} / ${result.errorAnalysis.length} added to review cards`) : text('可手动记录希望继续练习的表达', 'You can manually save an expression for further practice')}</span>
              <button type="button" onClick={onOpenErrorConfirmation}>{text('添加复习卡片', 'Add review card')}</button>
            </div>
          </section>
        </section>
      </div>
      {children}
    </section>
  </section>
}

function QuestionMetadata({ detail }: { detail: ReviewCardDetail }) {
  const { english, text } = useLanguage()
  const question = detail.currentQuestion
  if (!question) return null
  const flags = [question.spoken ? text('口语', 'Spoken') : null, question.business ? text('商务', 'Business') : null, question.exam ? text('考试', 'Exam') : null].filter(Boolean)
  return <div className="review-question-meta"><span>{question.level}</span><span>{text('难度', 'Difficulty')} {question.difficulty}</span>{flags.map((flag) => <span key={flag}>{flag}</span>)}{question.tags.map((tag) => <span key={tag.id}>{getTagDisplayName(tag, english)}</span>)}<span>{text(`已作答 ${question.attemptCount} 次`, `${question.attemptCount} attempts`)}</span></div>
}

const MAX_PEBBLE_DOTS = 7

export function ProgressBar({ progress, compact = false }: { progress: ReviewCycleProgress; compact?: boolean }) {
  const { text } = useLanguage()
  const target = Math.max(0, progress.targetSuccessCount)
  const completed = Math.max(0, Math.min(target, progress.netSuccessCount))
  const percentage = target === 0 ? 0 : Math.max(0, Math.min(100, Math.round((completed / target) * 100)))
  const showPebbles = target > 0 && target <= MAX_PEBBLE_DOTS

  return (
    <div
      className={`review-progress${showPebbles ? ' is-pebbles' : ' is-hairline'}${compact ? ' is-compact' : ''}`}
      aria-label={text(`周期进度 ${completed} / ${target}`, `Cycle progress ${completed} / ${target}`)}
    >
      {showPebbles ? (
        <span className="review-pebble-row" aria-hidden="true">
          {Array.from({ length: target }, (_, index) => (
            <i key={index} className={index < completed ? 'is-filled' : undefined} />
          ))}
        </span>
      ) : (
        <div className="review-progress-track" aria-hidden="true">
          <span style={{ width: `${percentage}%` }} />
        </div>
      )}
      <small>{compact ? `${completed} / ${target}` : text(`周期进度 ${completed} / ${target}`, `Progress ${completed} / ${target}`)}</small>
    </div>
  )
}

function StateMessage({ title, message, actionLabel, actionDisabled = false, onAction }: { title: string; message: string; actionLabel?: string; actionDisabled?: boolean; onAction?: () => void }) {
  return <div className="review-state-message"><strong>{title}</strong><p>{message}</p>{actionLabel && onAction ? <button type="button" className="primary-button" disabled={actionDisabled} onClick={onAction}>{actionLabel}</button> : null}</div>
}

function formatReviewAttemptScore(value: number | null) {
  return value === null ? '-' : `${value.toFixed(2)} / 100`
}
