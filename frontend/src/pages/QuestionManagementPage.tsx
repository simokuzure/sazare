import { useCallback, useEffect, useState } from 'react'
import Illustration from '../components/Illustration'
import { getErrorMessage } from '../api/client'
import { fetchAllTags } from '../api/tagApi'
import { deleteQuestion, fetchQuestion, fetchQuestions as queryQuestions, parseCodeList, saveQuestion, toggleQuestionEnabled } from '../api/questionApi'
import KeywordFilter from '../components/KeywordFilter'
import PageHeader from '../components/PageHeader'
import TagCascadeSelect from '../components/TagCascadeSelect'
import {
  ArticleQuestionDetail,
  ShortQuestionDetail,
} from '../components/question/QuestionDetails'
import { formatQuestionSourceType, formatQuestionType, toQuestionForm } from '../components/question/questionPresentation'
import type { PracticeNotice } from '../types/api'
import type { Tag } from '../types/tag'
import type { Question, QuestionFilterState, QuestionFormState, QuestionPayload } from '../types/question'
import { useLanguage } from '../i18n/LanguageContext'
import { splitArticleParagraphs } from '../utils/article'
import { getTagDisplayName } from '../utils/tag'

type QuestionViewMode = 'list' | 'detail' | 'create' | 'edit'

type QuestionManagementPageProps = {
  initialQuestionId?: number | null
  onPracticeQuestion: (question: Question) => void
}

const EMPTY_QUESTION_FORM: QuestionFormState = {
  sourceText: '',
  contextText: '',
  level: 'N4',
  difficulty: '3',
  grammarPoint: '',
  spoken: true,
  business: false,
  exam: false,
  tagCodes: '',
  standardAnswer: '',
  referenceAnswers: '',
}

const INITIAL_QUESTION_FILTERS: QuestionFilterState = {
  learningMode: 'ZH_TO_JA',
  questionType: '',
  level: '',
  difficulty: '',
  tagCodes: '',
  sourceType: '',
  id: '',
  keyword: '',
  page: 1,
  size: 20,
}

export default function QuestionManagementPage({ initialQuestionId = null, onPracticeQuestion }: QuestionManagementPageProps) {
  const { english, learningMode, shortQuestionType, articleQuestionType, text } = useLanguage()
  const [questions, setQuestions] = useState<Question[]>([])
  const [questionTotal, setQuestionTotal] = useState(0)
  const [questionFilters, setQuestionFilters] = useState<QuestionFilterState>({ ...INITIAL_QUESTION_FILTERS, learningMode })
  const [questionLoading, setQuestionLoading] = useState(false)
  const [questionError, setQuestionError] = useState<string | null>(null)
  const [questionNotice, setQuestionNotice] = useState<PracticeNotice | null>(null)
  const [viewMode, setViewMode] = useState<QuestionViewMode>('list')
  const [detailQuestion, setDetailQuestion] = useState<Question | null>(null)
  const [editingQuestion, setEditingQuestion] = useState<Question | null>(null)
  const [questionForm, setQuestionForm] = useState<QuestionFormState>(EMPTY_QUESTION_FORM)
  const [questionSaving, setQuestionSaving] = useState(false)
  const [questionActionId, setQuestionActionId] = useState<number | null>(null)
  const [tagOptions, setTagOptions] = useState<Tag[]>([])
  const [genreTagOptions, setGenreTagOptions] = useState<Tag[]>([])
  const [tagOptionsLoading, setTagOptionsLoading] = useState(false)
  const [sceneParentId, setSceneParentId] = useState('')
  const [functionParentId, setFunctionParentId] = useState('')
  const [functionTagCode, setFunctionTagCode] = useState('')

  useEffect(() => {
    const controller = new AbortController()

    async function fetchQuestions() {
      setQuestionLoading(true)
      setQuestionError(null)

      try {
        const result = await queryQuestions(questionFilters, controller.signal)

        setQuestions(result.items)
        setQuestionTotal(result.total)
      } catch (fetchError: unknown) {
        if (fetchError instanceof DOMException && fetchError.name === 'AbortError') {
          return
        }
        setQuestions([])
        setQuestionTotal(0)
        setQuestionError(getErrorMessage(fetchError))
      } finally {
        setQuestionLoading(false)
      }
    }

    fetchQuestions()

    return () => {
      controller.abort()
    }
  }, [questionFilters])

  useEffect(() => {
    const controller = new AbortController()

    async function fetchTagOptions() {
      setTagOptionsLoading(true)
      try {
        const [sceneTags, functionTags, genreTags] = await Promise.all([
          fetchAllTags({ tagType: 'SCENE', enabledOnly: true }, controller.signal),
          fetchAllTags({ tagType: 'FUNCTION', enabledOnly: true }, controller.signal),
          fetchAllTags({ tagType: 'GENRE', enabledOnly: true }, controller.signal),
        ])
        setTagOptions([...sceneTags, ...functionTags])
        setGenreTagOptions(genreTags)
      } catch (fetchError: unknown) {
        if (fetchError instanceof DOMException && fetchError.name === 'AbortError') {
          return
        }
        setTagOptions([])
        setGenreTagOptions([])
      } finally {
        setTagOptionsLoading(false)
      }
    }

    fetchTagOptions()

    return () => {
      controller.abort()
    }
  }, [])

  const questionTotalPages = Math.max(Math.ceil(questionTotal / questionFilters.size), 1)
  const questionFirstItemNo = questionTotal === 0 ? 0 : (questionFilters.page - 1) * questionFilters.size + 1
  const questionLastItemNo = Math.min(questionFilters.page * questionFilters.size, questionTotal)
  const editingArticle = viewMode === 'edit' && editingQuestion?.questionType.endsWith('_ARTICLE')
  const selectedTagCodes = parseCodeList(questionForm.tagCodes)
  const selectedSceneTag = tagOptions.find((tag) => tag.tagType === 'SCENE' && selectedTagCodes.includes(tag.code))
  const selectedFunctionTags = tagOptions.filter(
    (tag) => tag.tagType === 'FUNCTION' && selectedTagCodes.includes(tag.code),
  )

  function updateQuestionFilters(patch: Partial<QuestionFilterState>) {
    setQuestionFilters((current) => ({
      ...current,
      ...patch,
      page: patch.page ?? 1,
    }))
  }

  function refreshQuestions() {
    setQuestionFilters((current) => ({ ...current }))
  }

  const handleSelectManagedQuestion = useCallback(async (questionId: number) => {
    setQuestionActionId(questionId)
    setQuestionNotice(null)

    try {
      const question = await fetchQuestion(questionId)
      setDetailQuestion(question)
      setEditingQuestion(null)
      setViewMode('detail')
    } catch (fetchError: unknown) {
      setQuestionNotice({
        kind: 'error',
        title: text('题目详情加载失败', 'Could not load question details'),
        message: getErrorMessage(fetchError),
      })
    } finally {
      setQuestionActionId(null)
    }
  }, [text])

  const currentQuestionIndex = detailQuestion ? questions.findIndex((item) => item.id === detailQuestion.id) : -1
  const prevQuestionId = currentQuestionIndex > 0 ? questions[currentQuestionIndex - 1].id : null
  const nextQuestionId = currentQuestionIndex >= 0 && currentQuestionIndex < questions.length - 1 ? questions[currentQuestionIndex + 1].id : null

  useEffect(() => {
    if (initialQuestionId != null) {
      void handleSelectManagedQuestion(initialQuestionId)
    }
  }, [handleSelectManagedQuestion, initialQuestionId])

  function handleBackToQuestionList() {
    setViewMode('list')
    setQuestionNotice(null)
  }

  function handleStartCreateQuestion() {
    setViewMode('create')
    setQuestionForm(EMPTY_QUESTION_FORM)
    setSceneParentId('')
    setFunctionParentId('')
    setFunctionTagCode('')
    setEditingQuestion(null)
    setQuestionNotice(null)
  }

  function handleStartEditQuestion(question: Question) {
    setViewMode('edit')
    setEditingQuestion(question)
    const form = toQuestionForm(question)
    const secondLevelTags = question.tags.filter((tag) => tag.parentId !== null)
    const sceneTag = secondLevelTags.find((tag) => tag.tagType === 'SCENE')
    setQuestionForm({
      ...form,
      tagCodes: question.questionType.endsWith('_ARTICLE')
        ? form.tagCodes
        : secondLevelTags.map((tag) => tag.code).join(', '),
    })
    setSceneParentId(sceneTag?.parentId ? String(sceneTag.parentId) : '')
    setFunctionParentId('')
    setFunctionTagCode('')
    setQuestionNotice(null)
  }

  function updateQuestionForm(patch: Partial<QuestionFormState>) {
    setQuestionForm((current) => ({ ...current, ...patch }))
  }

  function appendQuestionTagCode(code: string) {
    setQuestionForm((current) => {
      const codes = parseCodeList(current.tagCodes)
      if (!codes.includes(code)) {
        codes.push(code)
      }
      return { ...current, tagCodes: codes.join(', ') }
    })
  }

  function removeQuestionTagCode(code: string) {
    if (functionTagCode === code) {
      setFunctionTagCode('')
    }
    setQuestionForm((current) => ({
      ...current,
      tagCodes: parseCodeList(current.tagCodes).filter((item) => item !== code).join(', '),
    }))
  }

  function replaceSceneTagCode(code: string) {
    setQuestionForm((current) => {
      const codes = parseCodeList(current.tagCodes)
        .filter((item) => tagOptions.find((tag) => tag.code === item)?.tagType !== 'SCENE')
      if (code) codes.unshift(code)
      return { ...current, tagCodes: codes.join(', ') }
    })
  }

  async function handleSaveQuestion() {
    const payload = buildQuestionPayload(questionForm)
    if (!payload) {
      return
    }

    setQuestionSaving(true)
    setQuestionNotice(null)

    try {
      const isEdit = viewMode === 'edit' && editingQuestion !== null
      const savedQuestion = await saveQuestion(payload, isEdit ? editingQuestion.id : undefined)

      setDetailQuestion(savedQuestion)
      setEditingQuestion(null)
      setViewMode('detail')
      if (savedQuestion) {
        setQuestionForm(toQuestionForm(savedQuestion))
      }
      setQuestionNotice({
        kind: 'info',
        title: isEdit ? text('题目已更新', 'Question updated') : text('题目已创建', 'Question created'),
        message: savedQuestion ? text(`题目 #${savedQuestion.id} 已保存。`, `Question #${savedQuestion.id} was saved.`) : text('后端没有返回题目详情。', 'The server did not return question details.'),
      })
      refreshQuestions()
    } catch (fetchError: unknown) {
      setQuestionNotice({
        kind: 'error',
        title: text('题目保存失败', 'Could not save question'),
        message: getErrorMessage(fetchError),
      })
    } finally {
      setQuestionSaving(false)
    }
  }

  function buildQuestionPayload(form: QuestionFormState): QuestionPayload | null {
    const tagCodes = parseCodeList(form.tagCodes)
    const standardAnswer = form.standardAnswer.trim()
    const questionType = editingArticle ? articleQuestionType : shortQuestionType
    const referenceAnswers = form.referenceAnswers
      .split('\n')
      .map((answer) => answer.trim())
      .filter(Boolean)

    if (
      !form.sourceText.trim()
      || !form.contextText.trim()
      || !form.grammarPoint.trim()
      || tagCodes.length === 0
      || !standardAnswer
    ) {
      setQuestionNotice({
        kind: 'error',
        title: text('表单未填写完整', 'Complete all required fields'),
        message: editingArticle
          ? text('中文文章、语境、生词提示、体裁和日文参考稿都必须填写。', 'English article, context, vocabulary hints, genre, and Japanese reference are required.')
          : text('中文原文、语境、语法点、标签 code 和标准答案都必须填写。', 'English source, context, grammar point, tag code, and standard answer are required.'),
      })
      return null
    }

    if (!questionType.endsWith('_ARTICLE') && !tagCodes.some((code) => tagOptions.some(
      (tag) => tag.code === code && tag.tagType === 'SCENE' && tag.parentId !== null,
    ))) {
      setQuestionNotice({
        kind: 'error',
        title: text('请选择场景标签', 'Select a scene tag'),
        message: text('短句题目必须选择一个二级场景标签。', 'A sentence question requires a second-level scene tag.'),
      })
      return null
    }

    if (questionType.endsWith('_ARTICLE')) {
      const sourceSegments = splitArticleParagraphs(form.sourceText)
      const answerSegments = splitArticleParagraphs(standardAnswer)
      const genreCodes = tagCodes.filter((code) => genreTagOptions.some((tag) => tag.code === code))
      const sourceLength = english
        ? form.sourceText.trim().split(/\s+/).filter(Boolean).length
        : sourceSegments.join('').replace(/\s/g, '').length
      if (sourceSegments.length === 0 || sourceSegments.length !== answerSegments.length) {
        setQuestionNotice({
          kind: 'error',
          title: text('文章段落不一致', 'Article segments do not match'),
          message: text('中文原文和日文参考稿必须按一句一段填写，并保持相同段落数和顺序。', 'Enter one English and Japanese sentence per paragraph with the same count and order.'),
        })
        return null
      }
      if (sourceLength < (english ? 120 : 150) || sourceLength > (english ? 220 : 300)) {
        setQuestionNotice({ kind: 'error', title: text('文章长度不合法', 'Invalid article length'), message: text('中文文章长度必须为 150 到 300 个非空白字符。', 'The English article must contain 120 to 220 words.') })
        return null
      }
      if (genreCodes.length !== 1 || tagCodes.length !== 1) {
        setQuestionNotice({ kind: 'error', title: text('请选择体裁', 'Select a genre'), message: text('文章题必须且只能选择 1 个体裁标签。', 'An article question must have exactly one genre tag.') })
        return null
      }
    }

    return {
      questionType,
      sourceText: form.sourceText.trim(),
      contextText: form.contextText.trim(),
      level: form.level,
      difficulty: Number(form.difficulty),
      grammarPoint: form.grammarPoint.trim(),
      spoken: form.spoken,
      business: form.business,
      exam: form.exam,
      tagCodes,
      answers: [
        {
          answerText: standardAnswer,
          answerType: 'STANDARD' as const,
          primaryAnswer: true,
          sortOrder: 0,
        },
        ...(!questionType.endsWith('_ARTICLE') ? referenceAnswers.map((answer, index) => ({
          answerText: answer,
          answerType: 'REFERENCE' as const,
          primaryAnswer: false,
          sortOrder: index + 1,
        })) : []),
      ],
    }
  }

  async function handleToggleQuestionEnabled(question: Question) {
    setQuestionActionId(question.id)
    setQuestionNotice(null)

    try {
      await toggleQuestionEnabled(question)
      setQuestionNotice({
        kind: 'info',
        title: question.enabled ? text('题目已停用', 'Question disabled') : text('题目已启用', 'Question enabled'),
        message: text(`题目 #${question.id} 状态已更新。`, `Question #${question.id} status was updated.`),
      })
      if (detailQuestion?.id === question.id) {
        setDetailQuestion({ ...detailQuestion, enabled: !question.enabled })
      }
      if (editingQuestion?.id === question.id) {
        setEditingQuestion({ ...editingQuestion, enabled: !question.enabled })
      }
      refreshQuestions()
    } catch (fetchError: unknown) {
      setQuestionNotice({
        kind: 'error',
        title: text('状态更新失败', 'Could not update status'),
        message: getErrorMessage(fetchError),
      })
    } finally {
      setQuestionActionId(null)
    }
  }

  async function handleDeleteQuestion(question: Question) {
    const confirmed = window.confirm(text(`确认删除题目 #${question.id}？`, `Delete question #${question.id}?`))
    if (!confirmed) {
      return
    }

    setQuestionActionId(question.id)
    setQuestionNotice(null)

    try {
      await deleteQuestion(question.id)
      setQuestionNotice({
        kind: 'info',
        title: text('题目已删除', 'Question deleted'),
        message: text(`题目 #${question.id} 已逻辑删除。`, `Question #${question.id} was deleted.`),
      })
      if (detailQuestion?.id === question.id) {
        setDetailQuestion(null)
        setEditingQuestion(null)
        setViewMode('list')
      }
      refreshQuestions()
    } catch (fetchError: unknown) {
      setQuestionNotice({
        kind: 'error',
        title: text('题目删除失败', 'Could not delete question'),
        message: getErrorMessage(fetchError),
      })
    } finally {
      setQuestionActionId(null)
    }
  }

  return (
          <section className="page-content target-page question-page" aria-label="question management page">
            {viewMode === 'list' ? (
              <PageHeader
                title={text('题目管理', 'Question management')}
                description={text('管理题库中的短句与文章，可筛选并进行查看、编辑、停用或删除。', 'Create, edit, enable, disable, and delete sentence or article questions.')}
                actions={<button type="button" className="primary-button" onClick={handleStartCreateQuestion}><span className="button-plus" aria-hidden="true">+</span>{text('新建短句', 'New sentence')}</button>}
              />
            ) : null}
            {questionNotice ? (
              <div className={questionNotice.kind === 'error' ? 'notice is-error' : 'notice'} role={questionNotice.kind === 'error' ? 'alert' : 'status'}>
                <strong>{questionNotice.title}</strong>
                <p>{questionNotice.message}</p>
              </div>
            ) : null}

            {viewMode === 'list' ? (
                <section className="dossier-shell question-management-panel target-list-panel" aria-label="question query" aria-busy={questionLoading}>
              <form className="surface anthology-filter-bar question-filter-bar" onSubmit={(event) => event.preventDefault()}>
                <div className="anthology-type-tabs" role="group" aria-label={text('题型', 'Question type')}>
                  {[
                    { value: '' as QuestionFilterState['questionType'], label: text('全部', 'All') },
                    { value: shortQuestionType as QuestionFilterState['questionType'], label: text('短句翻译', 'Sentence') },
                    { value: articleQuestionType as QuestionFilterState['questionType'], label: text('文章翻译', 'Article') },
                  ].map((option) => (
                    <button
                      key={option.value || 'all'}
                      type="button"
                      className={questionFilters.questionType === option.value ? 'is-active' : undefined}
                      aria-pressed={questionFilters.questionType === option.value}
                      onClick={() => updateQuestionFilters({ questionType: option.value })}
                    >
                      {option.label}
                    </button>
                  ))}
                </div>
                <div className="anthology-filter-fields">
                  <KeywordFilter
                    value={questionFilters.keyword}
                    placeholder={text('搜索原文或参考答案', 'Search source or answers')}
                    onChange={(keyword) => updateQuestionFilters({ keyword })}
                  />
                  <label>
                    <span>{text('等级', 'JLPT')}</span>
                    <select value={questionFilters.level} onChange={(event) => updateQuestionFilters({ level: event.target.value })}>
                      <option value="">{text('全部', 'All')}</option>
                      <option value="N5">N5</option>
                      <option value="N4">N4</option>
                      <option value="N3">N3</option>
                      <option value="N2">N2</option>
                      <option value="N1">N1</option>
                    </select>
                  </label>

                  <label>
                    <span>{text('难度', 'Difficulty')}</span>
                    <select value={questionFilters.difficulty} onChange={(event) => updateQuestionFilters({ difficulty: event.target.value })}>
                      <option value="">{text('全部', 'All')}</option>
                      <option value="1">1</option>
                      <option value="2">2</option>
                      <option value="3">3</option>
                      <option value="4">4</option>
                      <option value="5">5</option>
                    </select>
                  </label>

                  <label>
                    <span>{text('来源', 'Source')}</span>
                    <select value={questionFilters.sourceType} onChange={(event) => updateQuestionFilters({ sourceType: event.target.value as QuestionFilterState['sourceType'] })}>
                      <option value="">{text('全部', 'All')}</option>
                      <option value="AI">AI</option>
                      <option value="MANUAL">{text('人工', 'Manual')}</option>
                      <option value="REVIEW_DERIVED">{text('复习衍生', 'Review-derived')}</option>
                    </select>
                  </label>

                  <label>
                    <span>{text('题目 ID', 'ID')}</span>
                    <input
                      type="text"
                      inputMode="numeric"
                      value={questionFilters.id}
                      placeholder={text('题目 ID', 'Question ID')}
                      onChange={(event) => {
                        const id = event.target.value.trim()
                        if (id === '' || (/^[1-9]\d*$/.test(id) && Number.isSafeInteger(Number(id)))) {
                          updateQuestionFilters({ id })
                        }
                      }}
                    />
                  </label>
                </div>
              </form>

              {questionError ? <div className="error-message" role="alert"><strong>{text('题目加载失败', 'Could not load questions')}</strong><span>{questionError}</span><button type="button" onClick={refreshQuestions}>{text('重试', 'Retry')}</button></div> : null}

              {!questionLoading && questions.length === 0 ? (
                <section className="surface dossier-empty-card">
                  <div className="empty-state" role="status">
                    <Illustration name="empty-questions" />
                    {text('暂无符合当前条件的题目，请调整筛选条件后重试。', 'No questions match the current filters. Adjust the filters and try again.')}
                  </div>
                  <div className="pagination-bar">
                    <div className="pagination-summary">
                      <span>{text(`第 ${questionFilters.page} / ${questionTotalPages} 页 · 0 / 0`, `Page ${questionFilters.page} / ${questionTotalPages} · 0 / 0`)}</span>
                    </div>
                    <div className="pagination-actions">
                      <button type="button" disabled={questionLoading} onClick={refreshQuestions}>{text('刷新', 'Refresh')}</button>
                    </div>
                  </div>
                </section>
              ) : (
                <section className="surface dossier-list-pane" aria-label={text('题目列表', 'Question list')}>
                  <header className="dossier-pane-header">
                    <strong>{text('题库文库列表', 'Question anthology')}</strong>
                    <span>{questionLoading ? text('加载中…', 'Loading…') : text(`共 ${questionTotal} 题 · 点击条目查看完整题面与答案`, `${questionTotal} questions · Click an item to view details`)}</span>
                  </header>
                  <ul className="dossier-list">
                    {questions.map((question) => {
                      const isArticle = question.questionType.endsWith('_ARTICLE')
                      const busy = questionActionId === question.id
                      return (
                        <li key={question.id} className="dossier-item" data-question-kind={isArticle ? 'article' : 'short'}>
                          <div className="dossier-item-row">
                            <button
                              type="button"
                              className="dossier-item-button"
                              disabled={busy}
                              onClick={() => void handleSelectManagedQuestion(question.id)}
                            >
                              <div className="dossier-item-main">
                                <p className="dossier-item-primary">{question.sourceText}</p>
                                <div className="dossier-item-meta">
                                  <span>#{question.id}</span>
                                  <span className={`dossier-type-pill${isArticle ? ' is-article' : ''}`}>
                                    {formatQuestionType(question.questionType, english)}
                                  </span>
                                  <span>{question.level} / {question.difficulty}</span>
                                  <span className="dossier-item-tags">
                                    {question.tags.slice(0, 3).map((tag) => (
                                      <span key={tag.id}>{getTagDisplayName(tag, english)}</span>
                                    ))}
                                  </span>
                                  <span>{formatQuestionSourceType(question.sourceType, english)}</span>
                                  <span className={`dossier-status-dot${question.enabled ? ' is-enabled' : ''}`}>
                                    {question.enabled ? text('启用', 'Enabled') : text('停用', 'Disabled')}
                                  </span>
                                </div>
                              </div>
                            </button>
                            <div className="dossier-row-actions">
                              <button
                                type="button"
                                className="compact-button dossier-practice-btn"
                                disabled={!question.enabled || busy}
                                onClick={() => onPracticeQuestion(question)}
                              >
                                {text('答题', 'Practice')}
                              </button>
                              <button
                                type="button"
                                className="review-ghost-action"
                                onClick={() => handleStartEditQuestion(question)}
                              >
                                {text('编辑', 'Edit')}
                              </button>
                              <button
                                type="button"
                                className="review-ghost-action"
                                disabled={busy}
                                onClick={() => handleToggleQuestionEnabled(question)}
                              >
                                {question.enabled ? text('停用', 'Disable') : text('启用', 'Enable')}
                              </button>
                              <button
                                type="button"
                                className="review-ghost-action is-danger"
                                disabled={busy}
                                onClick={() => handleDeleteQuestion(question)}
                              >
                                {text('删除', 'Delete')}
                              </button>
                            </div>
                          </div>
                        </li>
                      )
                    })}
                  </ul>
                  <div className="pagination-bar">
                    <div className="pagination-summary">
                      <span>
                        {questionLoading
                          ? text('加载中', 'Loading')
                          : text(`第 ${questionFilters.page} / ${questionTotalPages} 页 · ${questionFirstItemNo}-${questionLastItemNo} / ${questionTotal}`, `Page ${questionFilters.page} / ${questionTotalPages} · ${questionFirstItemNo}-${questionLastItemNo} / ${questionTotal}`)}
                      </span>
                      <label className="page-size-field">
                        <span>{text('每页', 'Size')}</span>
                        <select value={questionFilters.size} onChange={(event) => updateQuestionFilters({ size: Number(event.target.value) })}>
                          <option value={10}>10</option>
                          <option value={20}>20</option>
                          <option value={50}>50</option>
                          <option value={100}>100</option>
                        </select>
                      </label>
                    </div>
                    <div className="pagination-actions">
                      <button type="button" disabled={questionFilters.page <= 1 || questionLoading} onClick={() => updateQuestionFilters({ page: questionFilters.page - 1 })}>{text('上一页', 'Prev')}</button>
                      <button type="button" disabled={questionFilters.page >= questionTotalPages || questionLoading} onClick={() => updateQuestionFilters({ page: questionFilters.page + 1 })}>{text('下一页', 'Next')}</button>
                      <button type="button" disabled={questionLoading} onClick={refreshQuestions}>{text('刷新', 'Refresh')}</button>
                    </div>
                  </div>
                </section>
              )}
              </section>
            ) : null}

            {viewMode === 'detail' ? (
              <section className="full-detail-page" aria-label="question detail view">
                <PageHeader
                  eyebrow={text('题目管理', 'Question management')}
                  title={detailQuestion ? text(`题目 #${detailQuestion.id}`, `Question #${detailQuestion.id}`) : text('题目详情', 'Question details')}
                  description={text('查看题目内容、学习属性与参考答案。', 'Review the question content, learning attributes, and reference answers.')}
                  actions={<>
                    {questions.length > 1 ? (
                      <div className="detail-pager-group">
                        <button type="button" disabled={prevQuestionId === null || questionActionId !== null} onClick={() => prevQuestionId !== null && void handleSelectManagedQuestion(prevQuestionId)}>{text('上一题', 'Previous')}</button>
                        <button type="button" disabled={nextQuestionId === null || questionActionId !== null} onClick={() => nextQuestionId !== null && void handleSelectManagedQuestion(nextQuestionId)}>{text('下一题', 'Next')}</button>
                      </div>
                    ) : null}
                    <button type="button" onClick={handleBackToQuestionList}>{text('返回列表', 'Back to list')}</button>
                    {detailQuestion ? (
                    <>
                      <button type="button" className="primary-button" disabled={!detailQuestion.enabled || questionActionId === detailQuestion.id} onClick={() => onPracticeQuestion(detailQuestion)}>
                        {text('立即答题', 'Practice')}
                      </button>
                      <button type="button" onClick={() => handleStartEditQuestion(detailQuestion)}>
                        {text('编辑', 'Edit')}
                      </button>
                      <button
                        type="button"
                        disabled={questionActionId === detailQuestion.id}
                        onClick={() => handleToggleQuestionEnabled(detailQuestion)}
                      >
                        {detailQuestion.enabled ? text('停用', 'Disable') : text('启用', 'Enable')}
                      </button>
                      <button
                        type="button"
                        className="danger-button"
                        disabled={questionActionId === detailQuestion.id}
                        onClick={() => handleDeleteQuestion(detailQuestion)}
                      >
                        {text('删除', 'Delete')}
                      </button>
                    </>
                    ) : null}
                  </>}
                />

                <section className="surface question-detail-panel" aria-label="question detail">
                  {detailQuestion ? (
                    detailQuestion.questionType.endsWith('_ARTICLE') ? (
                      <ArticleQuestionDetail question={detailQuestion} english={english} text={text} />
                    ) : (
                      <ShortQuestionDetail question={detailQuestion} english={english} text={text} />
                    )
                  ) : (
                    <p className="empty-state" role="status">{text('从列表中选择题目，即可在此查看完整内容。', 'Select a question from the list to view its full details here.')}</p>
                  )}
                </section>
              </section>
            ) : null}

            {viewMode === 'create' || viewMode === 'edit' ? (
              <PageHeader
                eyebrow={viewMode === 'edit' ? text('整体更新', 'Edit') : text('人工录入', 'Manual entry')}
                title={viewMode === 'edit' && editingQuestion ? text(`编辑${formatQuestionType(editingQuestion.questionType, false)} #${editingQuestion.id}`, `Edit ${formatQuestionType(editingQuestion.questionType, true)} #${editingQuestion.id}`) : text('新建短句', 'New sentence')}
                actions={<>
                  <button type="button" onClick={handleBackToQuestionList}>{text('返回列表', 'Back to list')}</button>
                  {viewMode === 'edit' && editingQuestion ? (
                  <button type="button" onClick={() => handleSelectManagedQuestion(editingQuestion.id)}>
                    {text('查看详情', 'View details')}
                  </button>
                  ) : null}
                </>}
              />
            ) : null}

            {viewMode === 'create' || viewMode === 'edit' ? (
              <section className="surface question-form-panel" aria-label="question form">
                <form className="question-edit-form" onSubmit={(event) => event.preventDefault()}>
                  {viewMode === 'edit' && editingQuestion ? (
                    <label>
                      <span>{text('题型', 'Type')}</span>
                      <input value={formatQuestionType(editingQuestion.questionType, english)} disabled />
                    </label>
                  ) : null}
                  <label className="wide-field">
                    <span>{editingArticle ? text('中文文章', 'English article') : text('中文原文', 'English source')}</span>
                    <textarea
                      value={questionForm.sourceText}
                      placeholder={editingArticle ? text('按一句一段输入中文文章，句间保留一个空行', 'Enter one English sentence per paragraph, separated by a blank line') : text('输入中文句子', 'Enter an English sentence')}
                      onChange={(event) => updateQuestionForm({ sourceText: event.target.value })}
                    />
                  </label>

                  <label className="wide-field">
                    <span>{text('语境说明', 'Context')}</span>
                    <input
                      value={questionForm.contextText}
                      placeholder={text('说明题目使用语境', 'Describe the context')}
                      onChange={(event) => updateQuestionForm({ contextText: event.target.value })}
                    />
                  </label>

                  <label>
                    <span>{text('JLPT 等级', 'JLPT level')}</span>
                    <select value={questionForm.level} onChange={(event) => updateQuestionForm({ level: event.target.value })}>
                      <option value="N5">N5</option>
                      <option value="N4">N4</option>
                      <option value="N3">N3</option>
                      <option value="N2">N2</option>
                      <option value="N1">N1</option>
                    </select>
                  </label>

                  <label>
                    <span>{text('难度', 'Difficulty')}</span>
                    <select value={questionForm.difficulty} onChange={(event) => updateQuestionForm({ difficulty: event.target.value })}>
                      <option value="1">1</option>
                      <option value="2">2</option>
                      <option value="3">3</option>
                      <option value="4">4</option>
                      <option value="5">5</option>
                    </select>
                  </label>

                  <label className="wide-field">
                    <span>{editingArticle ? text('生词提示', 'Vocabulary hints') : text('语法点', 'Grammar point')}</span>
                    {editingArticle ? (
                      <textarea
                        value={questionForm.grammarPoint}
                        maxLength={255}
                        placeholder={text('每行填写“中文词语：日语表达（读音）”', 'One per line: “English term: Japanese expression (reading)”')}
                        onChange={(event) => updateQuestionForm({ grammarPoint: event.target.value })}
                      />
                    ) : (
                      <input
                        value={questionForm.grammarPoint}
                        placeholder={text('例如：予定を表す表現', 'For example: expressions for plans')}
                        onChange={(event) => updateQuestionForm({ grammarPoint: event.target.value })}
                      />
                    )}
                  </label>

                  <div className="checkbox-row wide-field">
                    <label className="checkbox-field">
                      <input
                        type="checkbox"
                        checked={questionForm.spoken}
                        onChange={(event) => updateQuestionForm({ spoken: event.target.checked })}
                      />
                      <span>{text('口语', 'Spoken')}</span>
                    </label>
                    <label className="checkbox-field">
                      <input
                        type="checkbox"
                        checked={questionForm.business}
                        onChange={(event) => updateQuestionForm({ business: event.target.checked })}
                      />
                      <span>{text('商务', 'Business')}</span>
                    </label>
                    <label className="checkbox-field">
                      <input
                        type="checkbox"
                        checked={questionForm.exam}
                        onChange={(event) => updateQuestionForm({ exam: event.target.checked })}
                      />
                      <span>{text('考试', 'Exam')}</span>
                    </label>
                  </div>

                  {editingArticle ? (
                    <label className="wide-field">
                      <span>{text('文章体裁', 'Genre')}</span>
                      <select value={parseCodeList(questionForm.tagCodes)[0] ?? ''} onChange={(event) => updateQuestionForm({ tagCodes: event.target.value })}>
                        <option value="">{text('请选择体裁', 'Select a genre')}</option>
                        {genreTagOptions.map((tag) => <option key={tag.id} value={tag.code}>{getTagDisplayName(tag, english)}</option>)}
                      </select>
                    </label>
                  ) : (
                    <div className="question-tag-editor wide-field">
                      <div className="question-tag-cascade-grid">
                        <TagCascadeSelect
                          tags={tagOptions.filter((tag) => tag.tagType === 'SCENE')}
                          english={english}
                          loading={tagOptionsLoading}
                          parentId={sceneParentId}
                          tagCode={selectedSceneTag?.code ?? ''}
                          parentLabel={text('场景一级', 'Scene')}
                          childLabel={text('场景二级', 'Subscene')}
                          parentPlaceholder={text('请选择一级场景', 'Select a scene')}
                          childPlaceholder={text('请选择二级场景', 'Select a subscene')}
                          selectParentFirstText={text('请先选择一级场景', 'Select a scene first')}
                          onParentChange={setSceneParentId}
                          onTagChange={replaceSceneTagCode}
                        />
                      </div>

                      {selectedSceneTag ? (
                        <div className="selected-tag-group">
                          <span>{text('已选场景标签', 'Selected scene tag')}</span>
                          <div className="selected-tag-row">
                            <button type="button" onClick={() => replaceSceneTagCode('')}>
                              {getTagDisplayName(selectedSceneTag, english)} <span aria-hidden="true">×</span>
                            </button>
                          </div>
                        </div>
                      ) : null}

                      <div className="question-tag-cascade-grid">
                        <TagCascadeSelect
                          tags={tagOptions.filter((tag) => tag.tagType === 'FUNCTION')}
                          english={english}
                          loading={tagOptionsLoading}
                          parentId={functionParentId}
                          tagCode={functionTagCode}
                          parentLabel={text('功能一级', 'Function')}
                          childLabel={text('功能二级', 'Subfunction')}
                          parentPlaceholder={text('请选择一级功能', 'Select a function')}
                          childPlaceholder={text('请选择二级功能', 'Select a subfunction')}
                          selectParentFirstText={text('请先选择一级功能', 'Select a function first')}
                          onParentChange={setFunctionParentId}
                          onTagChange={(code) => {
                            if (code) appendQuestionTagCode(code)
                            setFunctionTagCode('')
                          }}
                        />
                      </div>

                      {selectedFunctionTags.length > 0 ? (
                        <div className="selected-tag-group">
                          <span>{text('已选功能标签', 'Selected function tags')}</span>
                          <div className="selected-tag-row" aria-label={text('已选功能标签', 'Selected function tags')}>
                            {selectedFunctionTags.map((tag) => (
                              <button key={tag.id} type="button" onClick={() => removeQuestionTagCode(tag.code)}>
                                {getTagDisplayName(tag, english)} <span aria-hidden="true">×</span>
                              </button>
                            ))}
                          </div>
                        </div>
                      ) : null}
                    </div>
                  )}

                  <label className="wide-field">
                    <span>{editingArticle ? text('日文参考稿', 'Japanese reference') : text('标准答案', 'Standard answer')}</span>
                    <textarea
                      lang="ja"
                      value={questionForm.standardAnswer}
                      placeholder={editingArticle ? text('按一句一段输入日文参考稿，并与中文段落顺序一致', 'Enter one Japanese sentence per paragraph in the same order as the English article') : text('输入主标准答案', 'Enter the primary standard answer')}
                      onChange={(event) => updateQuestionForm({ standardAnswer: event.target.value })}
                    />
                  </label>

                  {!editingArticle ? <label className="wide-field">
                    <span>{text('参考答案', 'Reference answers')}</span>
                    <textarea
                      lang="ja"
                      value={questionForm.referenceAnswers}
                      placeholder={text('可选，每行一个参考答案', 'Optional; one answer per line')}
                      onChange={(event) => updateQuestionForm({ referenceAnswers: event.target.value })}
                    />
                  </label> : null}

                  <div className="action-row wide-field">
                    <button type="button" className="primary-button" disabled={questionSaving} onClick={handleSaveQuestion}>
                      {questionSaving ? text('保存中', 'Saving') : viewMode === 'edit' ? text('保存修改', 'Save changes') : text('创建短句', 'Create sentence')}
                    </button>
                    <button
                      type="button"
                      onClick={viewMode === 'edit' && editingQuestion ? () => handleSelectManagedQuestion(editingQuestion.id) : handleStartCreateQuestion}
                    >
                      {viewMode === 'edit' ? text('取消编辑', 'Cancel editing') : text('清空表单', 'Clear form')}
                    </button>
                  </div>
                </form>
              </section>
            ) : null}
          </section>
  )
}
