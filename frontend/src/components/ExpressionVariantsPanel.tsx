import { useState } from 'react'
import { getErrorMessage } from '../api/client'
import { createReviewCard } from '../api/userErrorApi'
import { useLanguage } from '../i18n/LanguageContext'
import type { PracticeNotice } from '../types/api'
import type { Question } from '../types/question'
import type { ExpressionVariants, Politeness } from '../types/review'
import type { ReviewCardCreatePayload } from '../types/userError'
import StatusNotice from './StatusNotice'

const OPEN_STORAGE_KEY = 'sazare.expressionVariantsOpen'
const CARD_NAME_MAX_LENGTH = 128
const NON_WORD_PATTERN = /[\p{P}\p{S}\s]/gu

type Tab = 'ALTERNATIVES' | 'POLITENESS'

/** 同一礼貌程度的说法共用一张卡片，因此按礼貌程度记录已加入的说法；CURRENT 表示本题所在档。 */
export type SavedExpressions = Partial<Record<Politeness | 'CURRENT', string>>

type VariantRow = {
  cardKey: Politeness | 'CURRENT'
  expression: string
  description: string | null
  politeness?: Politeness
  audience: string | null
  contextText: string | null
}

function isSameExpression(left: string, right: string) {
  return left.replace(NON_WORD_PATTERN, '') === right.replace(NON_WORD_PATTERN, '')
}

export default function ExpressionVariantsPanel({ variants, question, userAnswerId, answerText, saved, onSaved }: {
  variants: ExpressionVariants
  question: Question
  userAnswerId: number
  answerText: string
  saved: SavedExpressions
  onSaved: (cardKey: Politeness | 'CURRENT', expression: string) => void
}) {
  const { text } = useLanguage()
  const [open, setOpen] = useState(() => window.localStorage.getItem(OPEN_STORAGE_KEY) !== 'false')
  const [tab, setTab] = useState<Tab>(variants.alternatives.length > 0 ? 'ALTERNATIVES' : 'POLITENESS')
  const [saving, setSaving] = useState(false)
  const [notice, setNotice] = useState<PracticeNotice | null>(null)
  const politenessLabels: Record<Politeness, string> = {
    CASUAL: text('随意', 'Casual'),
    POLITE: text('礼貌', 'Polite'),
    FORMAL: text('郑重', 'Formal'),
  }
  const current = variants.politenessLevels.find((item) => item.current)
  // 比本题更客气但同样自然的说法不提示，避免与“已经很自然”矛盾。
  const mismatchedPoliteness = current && !variants.answerNatural && variants.answerPoliteness && variants.answerPoliteness !== current.politeness
    ? variants.answerPoliteness
    : null
  const rows: VariantRow[] = tab === 'ALTERNATIVES'
    ? variants.alternatives.map((item) => ({
        cardKey: 'CURRENT', expression: item.expression, description: item.note,
        audience: current?.audience ?? null, contextText: null,
      }))
    : variants.politenessLevels.map((item) => ({
        cardKey: item.current ? 'CURRENT' : item.politeness, expression: item.expression, description: item.audience,
        politeness: item.politeness, audience: item.audience, contextText: item.contextText,
      }))

  function handleToggle(nextOpen: boolean) {
    setOpen(nextOpen)
    window.localStorage.setItem(OPEN_STORAGE_KEY, String(nextOpen))
  }

  function buildPayload(row: VariantRow): ReviewCardCreatePayload {
    const suffix = row.audience ? text(`（对${row.audience}）`, ` (to: ${row.audience})`) : ''
    return {
      name: question.sourceText.slice(0, Math.max(0, CARD_NAME_MAX_LENGTH - suffix.length)) + suffix.slice(0, CARD_NAME_MAX_LENGTH),
      targetExpression: row.expression,
      originalExpression: answerText,
      ...(row.contextText ? { contextText: row.contextText } : {}),
      ...(row.cardKey === 'CURRENT'
        ? { alternativeExpressions: variants.alternatives.map((item) => item.expression).filter((item) => item !== row.expression) }
        : {}),
    }
  }

  async function handleAdd(row: VariantRow) {
    setSaving(true)
    setNotice(null)
    try {
      await createReviewCard(userAnswerId, buildPayload(row))
      onSaved(row.cardKey, row.expression)
    } catch (error: unknown) {
      setNotice({ kind: 'error', title: text('添加失败', 'Add failed'), message: getErrorMessage(error) })
    } finally {
      setSaving(false)
    }
  }

  function renderAction(row: VariantRow) {
    const savedExpression = saved[row.cardKey]
    if (savedExpression) {
      return <span className="expression-variant-state">{savedExpression === row.expression ? text('已添加', 'Added') : text('同卡参考', 'Same card')}</span>
    }
    if (isSameExpression(row.expression, answerText)) {
      return <span className="expression-variant-state">{text('你的说法', 'Yours')}</span>
    }
    const label = text(`把「${row.expression}」加入复习卡片`, `Add "${row.expression}" to review cards`)
    return <button type="button" className="expression-variant-add" aria-label={label} title={text('加入复习卡片', 'Add to review cards')} disabled={saving} onClick={() => void handleAdd(row)}>＋</button>
  }

  return (
    <details className="review-detail expression-variants" open={open} onToggle={(event) => handleToggle(event.currentTarget.open)}>
      <summary>{text('换个说法', 'Other ways to say it')}</summary>
      <div className="expression-variants-body">
        {variants.answerNatural ? <p className="expression-variants-hint">{text('你的说法已经很自然，也可以这样说：', 'Your answer already sounds natural. You could also say:')}</p> : null}
        {variants.alternatives.length > 0 && variants.politenessLevels.length > 0 ? (
          <div className="segmented-control expression-variants-tabs" role="group" aria-label={text('换个说法', 'Other ways to say it')}>
            <button type="button" className={tab === 'ALTERNATIVES' ? 'is-selected' : ''} aria-pressed={tab === 'ALTERNATIVES'} onClick={() => setTab('ALTERNATIVES')}>{text('其他说法', 'Alternatives')}</button>
            <button type="button" className={tab === 'POLITENESS' ? 'is-selected' : ''} aria-pressed={tab === 'POLITENESS'} onClick={() => setTab('POLITENESS')}>{text('礼貌程度', 'Politeness')}</button>
          </div>
        ) : null}
        {tab === 'POLITENESS' && current && mismatchedPoliteness ? <p className="expression-variants-hint is-mismatch">{text(`你用了${politenessLabels[mismatchedPoliteness]}，本题适合${politenessLabels[current.politeness]}。`, `You used ${politenessLabels[mismatchedPoliteness].toLowerCase()} speech; ${politenessLabels[current.politeness].toLowerCase()} speech fits this question.`)}</p> : null}
        {notice ? <StatusNotice notice={notice} /> : null}
        <ul className="expression-variant-list">
          {rows.map((row) => (
            <li key={`${tab}-${row.politeness ?? row.expression}`}>
              <div className="expression-variant-copy">
                <strong lang="ja">{row.expression}</strong>
                <p>
                  {row.politeness ? <span className="expression-variant-level">{politenessLabels[row.politeness]}{row.cardKey === 'CURRENT' ? text(' · 本题', ' · This question') : ''}</span> : null}
                  {row.description}
                </p>
              </div>
              {renderAction(row)}
            </li>
          ))}
        </ul>
      </div>
    </details>
  )
}
