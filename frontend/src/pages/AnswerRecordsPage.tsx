import { useEffect, useState } from 'react'
import Illustration from '../components/Illustration'
import type { ReactNode } from 'react'
import { getErrorMessage } from '../api/client'
import { fetchUserAnswerDetail, fetchUserAnswers } from '../api/userAnswerApi'
import KeywordFilter from '../components/KeywordFilter'
import PageHeader from '../components/PageHeader'
import type { AnswerStatus, UserAnswerDetail, UserAnswerFilterState, UserAnswerRecord } from '../types/userAnswer'
import { useLanguage } from '../i18n/LanguageContext'
import { getScoreTone, SCORE_SEAL_BY_TONE, scoreToneClassName } from '../utils/score'
import { getTagDisplayName } from '../utils/tag'


type AnswerRecordViewMode = 'list' | 'detail'

type AnswerRecordsPageProps = {
  onOpenQuestion: (questionId: number) => void
}

const INITIAL_FILTERS: UserAnswerFilterState = {
  answerStatus: '',
  questionType: '',
  questionId: '',
  keyword: '',
  level: '',
  minTotalScore: '',
  maxTotalScore: '',
  page: 1,
  size: 20,
}

const STATUS_LABELS: Record<Exclude<AnswerStatus, ''>, string> = {
  SUBMITTED: '已提交',
  REVIEWED: '已评测',
  FAILED: '评测失败',
}

export default function AnswerRecordsPage({ onOpenQuestion }: AnswerRecordsPageProps) {
  const { english, learningMode, shortQuestionType, articleQuestionType, text } = useLanguage()
  const [records, setRecords] = useState<UserAnswerRecord[]>([])
  const [total, setTotal] = useState(0)
  const [filters, setFilters] = useState<UserAnswerFilterState>({ ...INITIAL_FILTERS, learningMode })
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [viewMode, setViewMode] = useState<AnswerRecordViewMode>('list')
  const [selectedRecordId, setSelectedRecordId] = useState<number | null>(null)
  const [detail, setDetail] = useState<UserAnswerDetail | null>(null)
  const [detailLoading, setDetailLoading] = useState(false)
  const [detailError, setDetailError] = useState<string | null>(null)

  useEffect(() => {
    const controller = new AbortController()

    async function loadRecords() {
      setLoading(true)
      setError(null)

      try {
        const result = await fetchUserAnswers(filters, controller.signal)
        setRecords(result.items)
        setTotal(result.total)
      } catch (fetchError: unknown) {
        if (fetchError instanceof DOMException && fetchError.name === 'AbortError') {
          return
        }
        setRecords([])
        setTotal(0)
        setError(getErrorMessage(fetchError))
      } finally {
        setLoading(false)
      }
    }

    loadRecords()

    return () => {
      controller.abort()
    }
  }, [filters])

  useEffect(() => {
    if (viewMode !== 'detail' || selectedRecordId === null) {
      return
    }
    const controller = new AbortController()
    setDetail(null)
    setDetailLoading(true)
    setDetailError(null)
    fetchUserAnswerDetail(selectedRecordId, controller.signal)
      .then((result) => {
        if (!controller.signal.aborted) setDetail(result)
      })
      .catch((fetchError: unknown) => {
        if (fetchError instanceof DOMException && fetchError.name === 'AbortError') return
        setDetail(null)
        setDetailError(getErrorMessage(fetchError))
      })
      .finally(() => {
        if (!controller.signal.aborted) setDetailLoading(false)
      })
    return () => controller.abort()
  }, [selectedRecordId, viewMode])

  const totalPages = Math.max(Math.ceil(total / filters.size), 1)
  const firstItemNo = total === 0 ? 0 : (filters.page - 1) * filters.size + 1
  const lastItemNo = Math.min(filters.page * filters.size, total)
  const currentRecordIndex = selectedRecordId === null ? -1 : records.findIndex((item) => item.id === selectedRecordId)
  const prevRecordId = currentRecordIndex > 0 ? records[currentRecordIndex - 1].id : null
  const nextRecordId = currentRecordIndex >= 0 && currentRecordIndex < records.length - 1 ? records[currentRecordIndex + 1].id : null

  function updateFilters(patch: Partial<UserAnswerFilterState>) {
    setFilters((current) => ({
      ...current,
      ...patch,
      page: patch.page ?? 1,
    }))
  }

  function refreshRecords() {
    setFilters((current) => ({ ...current }))
  }

  function handleSelectRecord(recordId: number) {
    setSelectedRecordId(recordId)
    setViewMode('detail')
  }

  function handleBackToList() {
    setViewMode('list')
    setDetailError(null)
  }

  return (
    <section className="page-content target-page answer-records-page" aria-label="answer records page">
      {viewMode === 'list' ? (
      <>
      <PageHeader
        title={text('答题记录', 'Answer history')}
        description={text('查看历次作答的评分结果，可按题型、状态、分数与等级筛选。', 'Review previous scores and filter by question type, status, score, or level.')}
      />
      <section className="dossier-shell answer-records-panel target-list-panel" aria-label="answer records query" aria-busy={loading}>
        <form className="surface dossier-filter-bar answer-record-filter-bar" onSubmit={(event) => event.preventDefault()}>
          <KeywordFilter
            value={filters.keyword}
            placeholder={text('搜索原文或作答', 'Search source or answer')}
            onChange={(keyword) => updateFilters({ keyword })}
          />
          <label>
            <span>{text('题型', 'Type')}</span>
            <select
              value={filters.questionType}
              onChange={(event) => updateFilters({ questionType: event.target.value as UserAnswerFilterState['questionType'] })}
            >
              <option value="">{text('全部', 'All')}</option>
              <option value={shortQuestionType}>{text('短句翻译', 'Sentence')}</option>
              <option value={articleQuestionType}>{text('文章翻译', 'Article')}</option>
              <option value="JAPANESE_CORRECTION">{text('日语纠错', 'Proofreading')}</option>
            </select>
          </label>
          <label>
            <span>{text('状态', 'Status')}</span>
            <select
              value={filters.answerStatus}
              onChange={(event) => updateFilters({ answerStatus: event.target.value as AnswerStatus })}
            >
              <option value="">{text('全部', 'All')}</option>
              <option value="SUBMITTED">{text('已提交', 'Submitted')}</option>
              <option value="REVIEWED">{text('已评测', 'Scored')}</option>
              <option value="FAILED">{text('评测失败', 'Failed')}</option>
            </select>
          </label>

          <label>
            <span>{text('等级', 'JLPT')}</span>
            <select value={filters.level} onChange={(event) => updateFilters({ level: event.target.value })}>
              <option value="">{text('全部', 'All')}</option>
              <option value="N5">N5</option>
              <option value="N4">N4</option>
              <option value="N3">N3</option>
              <option value="N2">N2</option>
              <option value="N1">N1</option>
            </select>
          </label>

          <label>
            <span>{text('最低分', 'Min')}</span>
            <input
              inputMode="decimal"
              placeholder="0"
              value={filters.minTotalScore}
              onChange={(event) => updateFilters({ minTotalScore: event.target.value })}
            />
          </label>

          <label>
            <span>{text('最高分', 'Max')}</span>
            <input
              inputMode="decimal"
              placeholder="100"
              value={filters.maxTotalScore}
              onChange={(event) => updateFilters({ maxTotalScore: event.target.value })}
            />
          </label>

          <label>
            <span>{text('题目 ID', 'Question ID')}</span>
            <input
              inputMode="numeric"
              pattern="[0-9]*"
              placeholder={text('不限制', 'Any')}
              value={filters.questionId}
              onChange={(event) => updateFilters({ questionId: event.target.value.replace(/\D/g, '') })}
            />
          </label>
        </form>

        {error ? (
          <div className="notice is-error" role="alert">
            <strong>{text('答题记录加载失败', 'Could not load answer history')}</strong>
            <p>{error}</p>
            <button type="button" onClick={refreshRecords}>{text('重试', 'Retry')}</button>
          </div>
        ) : null}

        {!loading && records.length === 0 ? (
          <section className="surface dossier-empty-card">
            <div className="empty-state" role="status">
              <Illustration name="empty-answer-records" />
              {text('暂无符合当前条件的答题记录，请调整筛选条件后重试。', 'No answer history matches the current filters. Adjust the filters and try again.')}
            </div>
            <div className="pagination-bar">
              <div className="pagination-summary">
                <span>{text(`第 ${filters.page} / ${totalPages} 页 · 0 / 0`, `Page ${filters.page} / ${totalPages} · 0 / 0`)}</span>
              </div>
              <div className="pagination-actions">
                <button type="button" disabled={loading} onClick={refreshRecords}>{text('刷新', 'Refresh')}</button>
              </div>
            </div>
          </section>
        ) : (
          <section className="surface dossier-list-pane" aria-label={text('答题记录列表', 'Answer history list')}>
            <header className="dossier-pane-header">
              <strong>{text('作答清单', 'Answer log')}</strong>
              <span>{loading ? text('加载中…', 'Loading…') : text(`共 ${total} 条 · 点击条目查看完整评分对照`, `${total} records · Click an item to view full details`)}</span>
            </header>
            <ul className="dossier-list">
              {records.map((record) => {
                const isCorrection = record.questionId == null
                const isArticle = isArticleQuestion(record.questionType)
                const reviewedScore = record.answerStatus === 'REVIEWED' ? record.totalScore : null
                const tone = getScoreTone(reviewedScore)
                const seal = SCORE_SEAL_BY_TONE[tone]
                const primaryText = isCorrection
                  ? record.answerText
                  : (record.sourceText ?? '-')
                return (
                  <li key={record.id} className="dossier-item">
                    <button
                      type="button"
                      className="dossier-item-button"
                      onClick={() => handleSelectRecord(record.id)}
                    >
                      <div className="dossier-item-main">
                        <div className="dossier-item-meta">
                          <span>#{record.id}</span>
                          <span className={`dossier-type-pill${isArticle ? ' is-article' : isCorrection ? ' is-correction' : ''}`}>
                            {text(formatQuestionType(record.questionType), isCorrection ? 'Proofreading' : isArticle ? 'Article' : 'Sentence')}
                          </span>
                          {!isCorrection ? <span>{formatLevelDifficulty(record)}</span> : null}
                          <time dateTime={record.createdAt}>{formatCompactDateTime(record.createdAt)}</time>
                        </div>
                        <p className="dossier-item-primary" lang={isCorrection ? 'ja' : undefined}>{primaryText}</p>
                        {!isCorrection ? <p className="dossier-item-secondary" lang="ja">{record.answerText}</p> : null}
                      </div>
                      <div className="dossier-item-aside">
                        {record.answerStatus === 'REVIEWED' ? (
                          <div className="dossier-score-readout">
                            <strong className={scoreToneClassName(reviewedScore)}>{formatScore(reviewedScore)}</strong>
                            {seal ? <span className={`dossier-mini-seal is-${tone}`} aria-hidden="true">{seal}</span> : null}
                          </div>
                        ) : (
                          <span className={record.answerStatus === 'FAILED' ? 'data-badge is-danger' : 'data-badge'}>
                            {text(STATUS_LABELS[record.answerStatus], record.answerStatus === 'FAILED' ? 'Failed' : 'Submitted')}
                          </span>
                        )}
                        <span className="dossier-row-chevron" aria-hidden="true">›</span>
                      </div>
                    </button>
                  </li>
                )
              })}
            </ul>
            <div className="pagination-bar">
              <div className="pagination-summary">
                <span>
                  {loading ? text('加载中', 'Loading') : text(`第 ${filters.page} / ${totalPages} 页 · ${firstItemNo}-${lastItemNo} / ${total}`, `Page ${filters.page} / ${totalPages} · ${firstItemNo}-${lastItemNo} / ${total}`)}
                </span>
                <label className="page-size-field">
                  <span>{text('每页', 'Size')}</span>
                  <select value={filters.size} onChange={(event) => updateFilters({ size: Number(event.target.value) })}>
                    <option value={10}>10</option>
                    <option value={20}>20</option>
                    <option value={50}>50</option>
                    <option value={100}>100</option>
                  </select>
                </label>
              </div>
              <div className="pagination-actions">
                <button type="button" disabled={filters.page <= 1 || loading} onClick={() => updateFilters({ page: filters.page - 1 })}>{text('上一页', 'Prev')}</button>
                <button type="button" disabled={filters.page >= totalPages || loading} onClick={() => updateFilters({ page: filters.page + 1 })}>{text('下一页', 'Next')}</button>
                <button type="button" disabled={loading} onClick={refreshRecords}>{text('刷新', 'Refresh')}</button>
              </div>
            </div>
          </section>
        )}
      </section>
      </>
      ) : null}

      {viewMode === 'detail' ? (
        <section className="answer-records-panel target-detail-panel full-detail-page" aria-label="answer record detail">
          <PageHeader
            eyebrow={text('答题记录', 'Answer history')}
            title={detail ? text(`答题记录 #${detail.id}`, `Answer #${detail.id}`) : text('答题记录详情', 'Answer details')}
            description={text('查看本次作答、参考答案与评分反馈。', 'Review this answer, model answers, and scoring feedback.')}
            actions={<>
              {records.length > 1 ? (
                <div className="detail-pager-group">
                  <button type="button" disabled={prevRecordId === null || detailLoading} onClick={() => prevRecordId !== null && setSelectedRecordId(prevRecordId)}>{text('上一条', 'Previous')}</button>
                  <button type="button" disabled={nextRecordId === null || detailLoading} onClick={() => nextRecordId !== null && setSelectedRecordId(nextRecordId)}>{text('下一条', 'Next')}</button>
                </div>
              ) : null}
              <button type="button" onClick={handleBackToList}>{text('返回列表', 'Back to history')}</button>
            </>}
          />

          {detailLoading ? (
            <div className="notice" role="status" aria-live="polite">
              <strong>{text('加载中', 'Loading')}</strong>
              <p>{text('正在加载答题记录详情。', 'Loading answer details.')}</p>
            </div>
          ) : null}

          {detailError ? (
            <div className="notice is-error" role="alert">
              <strong>{text('答题记录详情加载失败', 'Could not load answer details')}</strong>
              <p>{detailError}</p>
            </div>
          ) : null}

          {detail ? (
            <section className="answer-record-detail-workspace">
              <dl className="answer-record-meta-strip" aria-label={text('答题记录摘要', 'Answer summary')}>
                <div><dt>{text('题型', 'Type')}</dt><dd>{detail.questionId == null ? text('日语纠错', 'Proofreading') : text(formatQuestionType(detail.questionType), isArticleQuestion(detail.questionType) ? 'Article' : 'Sentence')}</dd></div>
                {detail.questionId == null ? null : <div><dt>{text('题目', 'Question')}</dt><dd><button type="button" className="answer-record-question-link" aria-label={text(`查看题目 #${detail.questionId} 详情`, `View question #${detail.questionId}`)} onClick={() => onOpenQuestion(detail.questionId!)}>#{detail.questionId}</button></dd></div>}
                {detail.questionId == null ? null : <div><dt>{text('等级/难度', 'Level / difficulty')}</dt><dd>{formatLevelDifficulty(detail)}</dd></div>}
                {detail.tags.length > 0 ? <div className="answer-record-meta-tags"><dt>{text('标签', 'Tags')}</dt><dd><span className="tag-chip-row">{detail.tags.map((tag) => <span key={tag.id}>{getTagDisplayName(tag, english)}</span>)}</span></dd></div> : null}
                <div><dt>{text('提交时间', 'Submitted')}</dt><dd>{formatDateTime(detail.createdAt)}</dd></div>
                <div className="answer-record-meta-status"><dt className="sr-only">{text('状态', 'Status')}</dt><dd><span className={detail.answerStatus === 'REVIEWED' ? 'data-badge is-success' : detail.answerStatus === 'FAILED' ? 'data-badge is-danger' : 'data-badge'}>{text(STATUS_LABELS[detail.answerStatus], detail.answerStatus === 'REVIEWED' ? 'Scored' : detail.answerStatus === 'FAILED' ? 'Failed' : 'Submitted')}</span></dd></div>
              </dl>

              <section className="answer-record-comparison" aria-label={text('作答内容对照', 'Answer comparison')}>
                <AnswerRecordComparison detail={detail} text={text} />
              </section>

              <section className={`answer-record-score-band${detail.answerStatus === 'REVIEWED' ? '' : ' is-unscored'}`} aria-label={text('评分结果', 'Score result')}>
                {(() => {
                  const reviewedScore = detail.answerStatus === 'REVIEWED' ? detail.totalScore : null
                  const tone = getScoreTone(reviewedScore)
                  const seal = SCORE_SEAL_BY_TONE[tone]
                  return (
                    <div className="answer-record-score-compact">
                      <span className="answer-record-score-label">{text('总分', 'Score')}</span>
                      <strong className={scoreToneClassName(reviewedScore)}>
                        {formatReviewedScore(detail.answerStatus, detail.totalScore)}
                        <small>/ 100</small>
                      </strong>
                      {seal ? <span className={`answer-record-score-seal is-${tone}`} aria-hidden="true">{seal}</span> : null}
                    </div>
                  )
                })()}
                <AnswerDimensionScores detail={detail} text={text} />
              </section>

              <section className="answer-record-overall-feedback"><strong>{text('总体评价', 'Overall feedback')}</strong><p>{detail.answerStatus === 'REVIEWED' ? detail.overallComment || '-' : '-'}</p></section>
            </section>
          ) : null}
        </section>
      ) : null}
    </section>
  )
}

function AnswerDimensionScores({ detail, text }: { detail: UserAnswerDetail; text: LocalizedText }) {
  return (
    <dl className="answer-record-dimension-scores">
      <div><dt>{detail.questionId == null ? text('语法与词汇准确性', 'Grammar & vocabulary') : isArticleQuestion(detail.questionType) ? text('语法与用词', 'Grammar & word choice') : text('语法与词汇', 'Grammar & vocabulary')}</dt><dd className={scoreToneClassName(detail.answerStatus === 'REVIEWED' ? detail.scores.grammarVocabularyScore : null)}>{formatReviewedScore(detail.answerStatus, detail.scores.grammarVocabularyScore)}</dd></div>
      <div><dt>{detail.questionId == null ? text('自然度与篇章连贯', 'Coherence') : isArticleQuestion(detail.questionType) ? text('自然度与篇章连贯', 'Coherence') : text('自然度与流畅度', 'Fluency')}</dt><dd className={scoreToneClassName(detail.answerStatus === 'REVIEWED' ? detail.scores.naturalFluencyScore : null)}>{formatReviewedScore(detail.answerStatus, detail.scores.naturalFluencyScore)}</dd></div>
      <div><dt>{detail.questionId == null ? text('语体与风格一致性', 'Register & style') : isArticleQuestion(detail.questionType) ? text('体裁与语域', 'Genre & register') : text('敬语与场景', 'Context fit')}</dt><dd className={scoreToneClassName(detail.answerStatus === 'REVIEWED' ? detail.scores.scenarioAdaptationScore : null)}>{formatReviewedScore(detail.answerStatus, detail.scores.scenarioAdaptationScore)}</dd></div>
      <div><dt>{detail.questionId == null ? text('表记与输入完整性', 'Writing completeness') : isArticleQuestion(detail.questionType) ? text('忠实度与完整性', 'Accuracy & completeness') : text('表达完整性', 'Completeness')}</dt><dd className={scoreToneClassName(detail.answerStatus === 'REVIEWED' ? detail.scores.informationCompletenessScore : null)}>{formatReviewedScore(detail.answerStatus, detail.scores.informationCompletenessScore)}</dd></div>
    </dl>
  )
}

function AnswerRecordContentRow({ label, className, children }: { label: string; className: string; children: ReactNode }) {
  return <section className={`answer-record-content-row ${className}`}><strong>{label}</strong><div>{children}</div></section>
}

type LocalizedText = (chinese: string, english: string) => string

function AnswerRecordComparison({ detail, text }: { detail: UserAnswerDetail; text: LocalizedText }) {
  if (detail.questionId == null) {
    const alignedSentences = getAlignedCorrectionSentences(detail.answerText, detail.revisedText)

    if (alignedSentences) {
      return <CorrectionArticleComparison sentences={alignedSentences} text={text} />
    }

    return (
      <>
        <AnswerRecordContentRow label={text('日语原文', 'Your Japanese text')} className="is-source"><p className="pre-wrap-text" lang="ja">{detail.answerText}</p></AnswerRecordContentRow>
        <AnswerRecordContentRow label={text('完整纠正文稿', 'Revised text')} className="is-standard"><p className="pre-wrap-text" lang="ja">{detail.revisedText ?? '-'}</p></AnswerRecordContentRow>
      </>
    )
  }

  if (isArticleQuestion(detail.questionType)) {
    return <ArticleTranslationComparison detail={detail} text={text} />
  }

  return <DefaultQuestionComparison detail={detail} text={text} />
}

function DefaultQuestionComparison({ detail, text }: { detail: UserAnswerDetail; text: LocalizedText }) {
  return (
    <>
      <AnswerRecordContentRow label={text('原题', 'Source')} className="is-source">
        <div className="answer-record-content-main"><p>{detail.sourceText ?? '-'}</p></div>
        <SourceNotes detail={detail} text={text} />
      </AnswerRecordContentRow>
      <AnswerRecordContentRow label={text('你的答案', 'Your answer')} className="is-user"><p className="pre-wrap-text" lang="ja">{detail.answerText}</p></AnswerRecordContentRow>
      {detail.answers.length > 0 ? detail.answers.map((answer) => (
        <AnswerRecordContentRow key={answer.id} label={answer.answerType === 'STANDARD' ? text('标准答案', 'Standard answer') : text('参考答案', 'Reference answer')} className={answer.answerType === 'STANDARD' ? 'is-standard' : 'is-reference'}>
          <div className="answer-record-content-main"><p lang="ja">{answer.answerText}</p></div>
        </AnswerRecordContentRow>
      )) : <AnswerRecordContentRow label={text('标准答案', 'Standard answer')} className="is-standard"><p>-</p></AnswerRecordContentRow>}
    </>
  )
}

function ArticleTranslationComparison({ detail, text }: { detail: UserAnswerDetail; text: LocalizedText }) {
  const sourceSentences = splitArticleSegments(detail.sourceText ?? '')
  const userSentences = getSegmentsForExpectedCount(detail.answerText, sourceSentences.length)
  const orderedAnswers = [...detail.answers].sort((left, right) => {
    if (left.answerType !== right.answerType) return left.answerType === 'STANDARD' ? -1 : 1
    if (left.primaryAnswer !== right.primaryAnswer) return left.primaryAnswer ? -1 : 1
    return left.sortOrder - right.sortOrder
  })
  const primaryAnswer = orderedAnswers[0]
  const standardSentences = primaryAnswer ? getSegmentsForExpectedCount(primaryAnswer.answerText, sourceSentences.length) : null

  if (sourceSentences.length === 0 || !userSentences || !standardSentences) {
    return (
      <>
        <AnswerRecordContentRow label={text('原题', 'Source')} className="is-source">
          <div className="answer-record-content-main"><ArticleSegments text={detail.sourceText ?? ''} /></div>
          <SourceNotes detail={detail} text={text} article />
        </AnswerRecordContentRow>
        <AnswerRecordContentRow label={text('你的完整译文', 'Your translation')} className="is-user"><p className="pre-wrap-text" lang="ja">{detail.answerText}</p></AnswerRecordContentRow>
        {orderedAnswers.length > 0 ? orderedAnswers.map((answer) => (
          <AnswerRecordContentRow key={answer.id} label={answer.answerType === 'STANDARD' ? text('标准答案', 'Standard answer') : text('参考答案', 'Reference answer')} className={answer.answerType === 'STANDARD' ? 'is-standard' : 'is-reference'}>
            <div className="answer-record-content-main"><ArticleSegments text={answer.answerText} lang="ja" /></div>
          </AnswerRecordContentRow>
        )) : <AnswerRecordContentRow label={text('标准答案', 'Standard answer')} className="is-standard"><p>-</p></AnswerRecordContentRow>}
      </>
    )
  }

  const alignedReferences = orderedAnswers.slice(1).flatMap((answer) => {
    const sentences = getSegmentsForExpectedCount(answer.answerText, sourceSentences.length)
    return sentences ? [{ id: answer.id, sentences }] : []
  })

  return (
    <section className="answer-record-aligned-comparison" aria-label={text('文章逐句对照', 'Sentence-by-sentence article comparison')}>
      <SourceNotes detail={detail} text={text} article compact />
      <div className="answer-record-aligned-list">
        {sourceSentences.map((sourceSentence, index) => (
          <article className="answer-record-aligned-row" key={`${index}-${sourceSentence}`}>
            <div className="answer-record-aligned-source">
              <span className="answer-record-row-number" aria-hidden="true">{String(index + 1).padStart(2, '0')}</span>
              <p>{sourceSentence}</p>
            </div>
            <div className="answer-record-aligned-responses">
              <div className="is-user"><strong>{text('用户译文', 'Your translation')}</strong><p lang="ja">{userSentences[index]}</p></div>
              <div className="is-standard"><strong>{text('标准答案', 'Standard answer')}</strong><p lang="ja">{standardSentences[index]}</p></div>
              {alignedReferences.map((reference, referenceIndex) => (
                <div className="is-reference" key={reference.id}><strong>{text(`参考答案 ${referenceIndex + 1}`, `Reference ${referenceIndex + 1}`)}</strong><p lang="ja">{reference.sentences[index]}</p></div>
              ))}
            </div>
          </article>
        ))}
      </div>
    </section>
  )
}

function CorrectionArticleComparison({ sentences, text }: { sentences: Array<{ original: string; revised: string }>; text: LocalizedText }) {
  return (
    <section className="answer-record-aligned-comparison is-correction" aria-label={text('日语文章逐句纠错对照', 'Sentence-by-sentence proofreading comparison')}>
      <header className="answer-record-aligned-header">
        <span>{text('用户日语原文', 'Your Japanese text')}</span>
        <span>{text('对应纠正句', 'Revised sentence')}</span>
      </header>
      <div className="answer-record-aligned-list">
        {sentences.map((sentence, index) => (
          <article className="answer-record-aligned-row" key={`${index}-${sentence.original}`}>
            <div className="answer-record-aligned-source">
              <span className="answer-record-row-number" aria-hidden="true">{String(index + 1).padStart(2, '0')}</span>
              <p lang="ja">{sentence.original}</p>
            </div>
            <div className="answer-record-aligned-responses">
              <div className="is-standard"><strong>{text('纠正', 'Revised')}</strong><p lang="ja">{sentence.revised}</p></div>
            </div>
          </article>
        ))}
      </div>
    </section>
  )
}

function SourceNotes({ detail, text, article = false, compact = false }: { detail: UserAnswerDetail; text: LocalizedText; article?: boolean; compact?: boolean }) {
  return (
    <dl className={`answer-record-source-notes${compact ? ' is-compact' : ''}`}>
      <div><dt>{text('语境', 'Context')}</dt><dd>{detail.contextText ?? '-'}</dd></div>
      <div><dt>{article ? text('生词提示', 'Vocabulary hints') : text('语法点', 'Grammar point')}</dt><dd className={article ? 'pre-wrap-text' : undefined}>{detail.grammarPoint ?? '-'}</dd></div>
    </dl>
  )
}

function formatLevelDifficulty(record: Pick<UserAnswerRecord, 'level' | 'difficulty'>) {
  const level = record.level ?? '-'
  const difficulty = record.difficulty == null ? '-' : record.difficulty
  return `${level} / ${difficulty}`
}

function formatScore(score: number | null | undefined) {
  return score == null ? '-' : score.toFixed(2)
}

function formatReviewedScore(status: Exclude<AnswerStatus, ''>, score: number | null | undefined) {
  return status === 'REVIEWED' ? formatScore(score) : '-'
}

function formatDateTime(value: string) {
  return value ? value.replace('T', ' ').slice(0, 19) : '-'
}

function formatCompactDateTime(value: string) {
  return value ? value.replace('T', ' ').slice(5, 16) : '-'
}

function formatQuestionType(questionType: UserAnswerRecord['questionType']) {
  if (questionType == null) return '日语纠错'
  return isArticleQuestion(questionType) ? '文章' : '短句'
}

function isArticleQuestion(questionType: string | null | undefined) {
  return questionType?.endsWith('_ARTICLE') ?? false
}

function splitArticleSegments(text: string) {
  const normalized = text.replace(/\r\n?/g, '\n').trim()
  if (!normalized) return []
  const paragraphs = normalized.split(/\n\s*\n/).map((segment) => segment.trim()).filter(Boolean)
  if (paragraphs.length > 1) return paragraphs

  const lines = normalized.split(/\n+/).map((segment) => segment.trim()).filter(Boolean)
  return lines.length > 1 ? lines : paragraphs
}

function getSegmentsForExpectedCount(text: string, expectedCount: number) {
  if (expectedCount === 0) return null

  const articleSegments = splitArticleSegments(text)
  if (articleSegments.length === expectedCount) return articleSegments

  const sentenceSegments = splitJapaneseSentences(text)
  return sentenceSegments.length === expectedCount ? sentenceSegments : null
}

function getAlignedCorrectionSentences(originalText: string, revisedText: string | null) {
  if (!revisedText) return null

  const originalSentences = splitJapaneseSentences(originalText)
  const revisedSentences = splitJapaneseSentences(revisedText)
  if (originalSentences.length < 2 || originalSentences.length !== revisedSentences.length) return null

  return originalSentences.map((original, index) => ({ original, revised: revisedSentences[index] }))
}

function splitJapaneseSentences(text: string) {
  const normalized = text.replace(/\r\n?/g, '\n').trim()
  if (!normalized) return []

  const lineSegments = normalized.split(/\n+/).map((segment) => segment.trim()).filter(Boolean)
  if (lineSegments.length > 1) return lineSegments

  const sentences: string[] = []
  let current = ''
  for (const character of normalized) {
    current += character
    if ('。！？!?'.includes(character)) {
      const sentence = current.trim()
      if (sentence) sentences.push(sentence)
      current = ''
    }
  }

  const remainder = current.trim()
  if (remainder) sentences.push(remainder)
  return sentences
}

function ArticleSegments({ text, lang }: { text: string; lang?: 'ja' }) {
  return (
    <ol className="article-segment-list compact" lang={lang}>
      {splitArticleSegments(text).map((segment, index) => <li key={`${index}-${segment}`}>{segment}</li>)}
    </ol>
  )
}
