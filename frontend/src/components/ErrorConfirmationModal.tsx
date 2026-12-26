import { useEffect, useRef, useState } from 'react'
import { createReviewCard } from '../api/userErrorApi'
import { getErrorMessage } from '../api/client'
import type { PracticeNotice } from '../types/api'
import type { AnswerErrorAnalysis } from '../types/review'
import type { ReviewCardCreated, UserErrorType } from '../types/userError'
import type { ErrorCandidateState } from './errorConfirmation'
import { useLanguage } from '../i18n/LanguageContext'

export type ReviewCardSource =
  | { kind: 'FIXED', sourceText: string, contextText: string, originalExpression: string }
  | { kind: 'ARTICLE', contextText: string, segments: Array<{ index: number, text: string, referenceText: string, answerExcerpt: string | null }> }
  | { kind: 'CORRECTION' }

export default function ErrorConfirmationModal({ analyses, candidates, userErrorTypes, userErrorTypesLoading, notice, confirming, selectedCount, userAnswerId, reviewCardSource, recommendedExpressions, onUpdate, onConfirm, onCustomSaved, onClose }: {
  analyses: AnswerErrorAnalysis[]
  candidates: ErrorCandidateState[]
  userErrorTypes: UserErrorType[]
  userErrorTypesLoading: boolean
  notice: PracticeNotice | null
  confirming: boolean
  selectedCount: number
  userAnswerId: number
  reviewCardSource: ReviewCardSource
  recommendedExpressions: string[]
  onUpdate: (index: number, patch: Partial<ErrorCandidateState>) => void
  onConfirm: () => Promise<boolean>
  onCustomSaved?: (card: ReviewCardCreated) => void
  onClose: () => void
}) {
  const { text } = useLanguage()
  const dialogRef = useRef<HTMLElement>(null)
  const [customEditing, setCustomEditing] = useState(analyses.length === 0)
  const [customSaving, setCustomSaving] = useState(false)
  const [savingAll, setSavingAll] = useState(false)
  const [customName, setCustomName] = useState('')
  const severityOptions = <><option value="LOW">{text('低', 'Low')}</option><option value="MEDIUM">{text('中', 'Medium')}</option><option value="HIGH">{text('高', 'High')}</option></>
  const [targetExpression, setTargetExpression] = useState('')
  const initialOriginalExpression = reviewCardSource.kind === 'FIXED' ? reviewCardSource.originalExpression : ''
  const initialContextText = reviewCardSource.kind === 'CORRECTION' ? '' : reviewCardSource.contextText
  const [originalExpression, setOriginalExpression] = useState(initialOriginalExpression)
  const [contextText, setContextText] = useState(initialContextText)
  const [sourceSegmentIndex, setSourceSegmentIndex] = useState('')
  const initialSourceText = reviewCardSource.kind === 'FIXED' ? reviewCardSource.sourceText : ''
  const [reviewSourceText, setReviewSourceText] = useState(initialSourceText)
  const [customNotice, setCustomNotice] = useState<PracticeNotice | null>(null)
  const selectedSegment = reviewCardSource.kind === 'ARTICLE' && sourceSegmentIndex
    ? reviewCardSource.segments.find((item) => item.index === Number(sourceSegmentIndex))
    : undefined
  const articleReferenceText = selectedSegment?.referenceText
  const defaultSourceText = selectedSegment?.text ?? initialSourceText
  const sourceTextChanged = reviewSourceText.trim() !== defaultSourceText.trim()
  const visibleRecommendedExpressions = [...new Set(
    (reviewCardSource.kind === 'ARTICLE' ? [articleReferenceText ?? ''] : recommendedExpressions)
      .map((item) => item.trim())
      .filter(Boolean),
  )]
  const busy = confirming || customSaving || savingAll
  const pendingCount = selectedCount + (customEditing ? 1 : 0)
  const busyRef = useRef(busy)
  const onCloseRef = useRef(onClose)
  busyRef.current = busy
  onCloseRef.current = onClose

  useEffect(() => {
    const previousActiveElement = document.activeElement instanceof HTMLElement ? document.activeElement : null
    const dialog = dialogRef.current
    const focusableSelector = 'button:not(:disabled), input:not(:disabled), select:not(:disabled), textarea:not(:disabled), [href], [tabindex]:not([tabindex="-1"])'

    dialog?.querySelector<HTMLElement>(focusableSelector)?.focus()

    function handleKeyDown(event: KeyboardEvent) {
      if (!dialog) return
      if (event.key === 'Escape' && !busyRef.current) {
        event.preventDefault()
        onCloseRef.current()
        return
      }
      if (event.key !== 'Tab') return

      const focusableElements = Array.from(dialog.querySelectorAll<HTMLElement>(focusableSelector))
      if (focusableElements.length === 0) return
      const firstElement = focusableElements[0]
      const lastElement = focusableElements[focusableElements.length - 1]

      if (event.shiftKey && document.activeElement === firstElement) {
        event.preventDefault()
        lastElement.focus()
      } else if (!event.shiftKey && document.activeElement === lastElement) {
        event.preventDefault()
        firstElement.focus()
      }
    }

    document.addEventListener('keydown', handleKeyDown)
    return () => {
      document.removeEventListener('keydown', handleKeyDown)
      previousActiveElement?.focus()
    }
  }, [])

  function resetCustomForm() {
    setCustomName('')
    setTargetExpression('')
    setOriginalExpression(initialOriginalExpression)
    setContextText(initialContextText)
    setSourceSegmentIndex('')
    setReviewSourceText(initialSourceText)
  }

  function selectSourceSegment(value: string) {
    setSourceSegmentIndex(value)
    if (reviewCardSource.kind !== 'ARTICLE') return
    const segment = reviewCardSource.segments.find((item) => String(item.index) === value)
    setOriginalExpression(segment?.answerExcerpt ?? '')
    setReviewSourceText(segment?.text ?? '')
  }

  function cancelCustomEditing() {
    if (customSaving || savingAll) return
    resetCustomForm()
    setCustomEditing(false)
    setCustomNotice(null)
  }

  function validateCustomCard() {
    const name = customName.trim()
    const expression = targetExpression.trim()
    if (!name || !expression) {
      setCustomNotice({ kind: 'error', title: text('请补充卡片内容', 'Complete the card'), message: text('复习重点和目标日语表达均不能为空。', 'The learning focus and target Japanese expression are required.') })
      return false
    }
    if (reviewCardSource.kind === 'ARTICLE' && !sourceSegmentIndex) {
      setCustomNotice({ kind: 'error', title: text('请选择中文原句', 'Select a source sentence'), message: text('文章复习卡片必须绑定一条中文原句。', 'An article review card must be linked to one English source sentence.') })
      return false
    }
    if (!reviewSourceText.trim()) {
      setCustomNotice({ kind: 'error', title: text('请填写复习题中文', 'Enter the review prompt'), message: text('复习时会根据这段中文写出日语。', 'You will translate this English prompt into Japanese during review.') })
      return false
    }
    return true
  }

  async function saveCustomCard() {
    setCustomSaving(true)
    setCustomNotice(null)
    try {
      const card = await createReviewCard(userAnswerId, {
        name: customName.trim(),
        targetExpression: targetExpression.trim(),
        originalExpression: originalExpression.trim(),
        contextText: contextText.trim(),
        ...(reviewCardSource.kind === 'ARTICLE' ? { sourceSegmentIndex: Number(sourceSegmentIndex) } : {}),
        ...(sourceTextChanged ? { reviewSourceText: reviewSourceText.trim() } : {}),
      })
      onCustomSaved?.(card)
      return true
    } catch (error: unknown) {
      setCustomNotice({ kind: 'error', title: text('添加失败', 'Add failed'), message: getErrorMessage(error) })
      return false
    } finally {
      setCustomSaving(false)
    }
  }

  async function handleSaveAll() {
    if (savingAll || confirming || customSaving) return
    if (customEditing && !validateCustomCard()) return

    setSavingAll(true)
    try {
      if (selectedCount > 0 && !await onConfirm()) return
      if (customEditing && !await saveCustomCard()) return
      onClose()
    } finally {
      setSavingAll(false)
    }
  }

  return <div className="modal-backdrop" role="presentation">
    <section ref={dialogRef} className="error-confirmation error-confirmation-modal" role="dialog" aria-modal="true" aria-labelledby="review-card-dialog-title">
      <header className="modal-header">
        <div className="section-title"><span className="label">{text('复习卡片', 'Review cards')}</span><strong id="review-card-dialog-title">{analyses.length === 0 ? text('添加复习卡片', 'Add a review card') : text('选择或添加复习内容', 'Select or add review items')}</strong></div>
        <button type="button" className="modal-close" aria-label={text('关闭', 'Close')} disabled={busy} onClick={onClose}>×</button>
      </header>
      <div className="error-confirmation-body">
        {analyses.length > 0 ? <>
          <div className="error-confirmation-intro"><span className="candidate-count">{text(`已选 ${selectedCount} 项`, `${selectedCount} selected`)}</span><p className="error-confirmation-hint">{text('AI 分析仅作候选；确认后才会加入复习卡片。', 'AI suggestions are not saved until you confirm them.')}</p></div>
          {notice ? <div className={notice.kind === 'error' ? 'notice is-error' : 'notice'} role={notice.kind === 'error' ? 'alert' : 'status'}><strong>{notice.title}</strong><p>{notice.message}</p></div> : null}
          {analyses.map((analysis, index) => {
            const candidate = candidates[index]
            if (!candidate) return null
            return <article key={`${analysis.errorTypeCode}-${index}`} className={candidate.selected ? 'candidate-error-item is-selected' : 'candidate-error-item'}>
              <div className="candidate-error-header"><label className="candidate-select"><input type="checkbox" checked={candidate.selected || candidate.saved} disabled={candidate.saved || busy} onChange={(event) => onUpdate(index, { selected: event.target.checked })} /><span>{candidate.saved ? text('已添加', 'Added') : text('添加此项', 'Add item')}</span></label><div className="candidate-severity"><span>{analysis.errorTypeName}</span><label><span className="sr-only">{text('错误级别', 'Error severity')}</span><select className="review-severity-select" value={candidate.severity} disabled={candidate.saved || busy} onChange={(event) => onUpdate(index, { severity: event.target.value as AnswerErrorAnalysis['severity'] })}>{severityOptions}</select></label></div></div>
              <div className="candidate-error-content"><strong lang="ja">{analysis.original}</strong><p>{analysis.issue}</p><p lang={reviewCardSource.kind === 'FIXED' ? undefined : 'ja'}>{analysis.suggestion}</p></div>
              {candidate.selected && !candidate.saved ? <div className="candidate-error-controls">
                <div className="choice-grid" role="radiogroup" aria-label={text('添加方式', 'Add method')}><label><input type="radio" name={`mode-${index}`} checked={candidate.mode === 'NEW_USER_ERROR_TYPE'} onChange={() => onUpdate(index, { mode: 'NEW_USER_ERROR_TYPE' })} />{text('新建复习卡片', 'Create review card')}</label><label><input type="radio" name={`mode-${index}`} disabled={userErrorTypes.length === 0 || userErrorTypesLoading} checked={candidate.mode === 'EXISTING_USER_ERROR_TYPE'} onChange={() => onUpdate(index, { mode: 'EXISTING_USER_ERROR_TYPE', userErrorTypeId: '' })} />{text('加入已有复习卡片', 'Add to existing card')}</label></div>
                {candidate.mode === 'NEW_USER_ERROR_TYPE' ? <div className="error-confirmation-fields"><label><span>{text('卡片名称', 'Card name')}</span><input value={candidate.userErrorTypeName} maxLength={128} onChange={(event) => onUpdate(index, { userErrorTypeName: event.target.value })} /></label><label><span>{text('卡片说明', 'Card description')}</span><textarea value={candidate.userErrorTypeDescription} maxLength={255} onChange={(event) => onUpdate(index, { userErrorTypeDescription: event.target.value })} /></label></div> : <label className="existing-error-type-select"><span>{text('复习卡片列表', 'Review cards')}</span><select value={candidate.userErrorTypeId} onChange={(event) => onUpdate(index, { userErrorTypeId: event.target.value })}><option value="">{text('请选择要加入的复习卡片', 'Select a review card')}</option>{userErrorTypes.map((item) => <option key={item.id} value={item.id}>{item.name} ({item.errorTypeName})</option>)}</select></label>}
              </div> : null}
            </article>
          })}
        </> : null}

        <section className="custom-review-card-section">
          {customNotice ? <div className={customNotice.kind === 'error' ? 'notice is-error' : 'notice'} role={customNotice.kind === 'error' ? 'alert' : 'status'}><strong>{customNotice.title}</strong><p>{customNotice.message}</p></div> : null}
          {!customEditing ? <button type="button" className="primary-button" disabled={busy} onClick={() => { setCustomEditing(true); setCustomNotice(null) }}>{text('添加表达卡片', 'Add expression card')}</button> : <div className="custom-review-card-form">
            <div className="custom-review-card-header">
              <div className="section-title"><span className="label">{text('自定义', 'Custom')}</span><strong>{text('添加表达卡片', 'Add expression card')}</strong></div>
            </div>
            <p className="error-confirmation-hint">{text('记录想掌握的说法，复习时练习主动用出来；写回原来的说法不算通过。', 'Save a phrasing you want to master. Repeating your original phrasing will not count as a pass.')}</p>
            <label><span>{text('复习重点', 'Review focus')}</span><input value={customName} maxLength={128} disabled={busy} onChange={(event) => setCustomName(event.target.value)} /></label>
            {reviewCardSource.kind === 'ARTICLE' ? <label><span>{text('选择中文原句', 'Select an English source sentence')}</span><select value={sourceSegmentIndex} disabled={busy} onChange={(event) => selectSourceSegment(event.target.value)}><option value="">{text('请选择', 'Select')}</option>{reviewCardSource.segments.map((segment) => <option key={segment.index} value={segment.index}>{text(`第 ${segment.index + 1} 句：`, `Sentence ${segment.index + 1}: `)}{segment.text}</option>)}</select></label> : null}
            {reviewCardSource.kind !== 'ARTICLE' || sourceSegmentIndex ? <label><span>{text('复习题中文', 'Review source')}</span><textarea value={reviewSourceText} maxLength={1000} disabled={busy} placeholder={text('输入用于中译日复习的中文题面', 'Enter an English prompt for English-to-Japanese review')} onChange={(event) => setReviewSourceText(event.target.value)} /></label> : null}
            {reviewCardSource.kind !== 'CORRECTION' && sourceTextChanged && originalExpression.trim() ? <p className="error-confirmation-hint">{text('题面已修改，请让下面“原来的说法”也只保留对应的部分。', 'The review source has changed. Trim the original phrasing below to match it.')}</p> : null}
            {visibleRecommendedExpressions.length > 0 ? <div className="custom-review-recommendations"><span>{reviewCardSource.kind === 'ARTICLE' ? text('所选原句的日语翻译答案', 'Japanese answer for the selected source sentence') : text('推荐日语表达', 'Recommended Japanese expressions')}</span><ul>{visibleRecommendedExpressions.map((expression) => <li key={expression} lang="ja">{expression}</li>)}</ul></div> : null}
            <label><span>{text('目标日语表达', 'Target Japanese expression')}</span><textarea lang="ja" value={targetExpression} maxLength={2000} disabled={busy} placeholder={text('输入与复习题中文对应的日语表达', 'Enter the Japanese expression that matches the review source')} onChange={(event) => setTargetExpression(event.target.value)} /></label>
            <label><span>{text('原来的说法（选填）', 'Original phrasing (optional)')}</span><textarea lang="ja" value={originalExpression} maxLength={5000} disabled={busy} onChange={(event) => setOriginalExpression(event.target.value)} /></label>
            <label><span>{text('使用语境（选填）', 'Context (optional)')}</span><textarea value={contextText} maxLength={1000} disabled={busy} placeholder={text('说明说话对象和场合；不填时只判断是否自然', 'Describe the listener and situation. If blank, only naturalness is judged.')} onChange={(event) => setContextText(event.target.value)} /></label>
            <div className="custom-review-card-actions"><button type="button" disabled={busy} onClick={cancelCustomEditing}>{text('取消添加表达卡片', 'Cancel')}</button></div>
          </div>}
        </section>
      </div>
      <footer className="error-confirmation-footer"><button type="button" className="primary-button" disabled={pendingCount === 0 || busy} onClick={() => void handleSaveAll()}>{busy ? text('添加中', 'Saving') : text(`确认添加 ${pendingCount} 项`, `Save ${pendingCount} item(s)`)}</button></footer>
    </section>
  </div>
}
