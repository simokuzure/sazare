import { useEffect, useEffectEvent, useState } from 'react'
import { useLanguage } from '../i18n/LanguageContext'

const SEARCH_DELAY_MS = 300
const MAX_KEYWORD_LENGTH = 100

type KeywordFilterProps = {
  value: string
  placeholder: string
  onChange: (keyword: string) => void
}

export default function KeywordFilter({ value, placeholder, onChange }: KeywordFilterProps) {
  const { text } = useLanguage()
  const [draft, setDraft] = useState(value)
  const [composing, setComposing] = useState(false)
  const commit = useEffectEvent(onChange)

  useEffect(() => {
    const keyword = draft.trim()
    // 输入法选字期间的拼音或假名不是最终内容，等确认后再查询。
    if (composing || keyword === value) return
    const timer = window.setTimeout(() => commit(keyword), SEARCH_DELAY_MS)
    return () => window.clearTimeout(timer)
  }, [composing, draft, value])

  return (
    <label className="keyword-filter">
      <span>{text('关键词', 'Keyword')}</span>
      <input
        type="search"
        value={draft}
        maxLength={MAX_KEYWORD_LENGTH}
        placeholder={placeholder}
        onChange={(event) => setDraft(event.target.value)}
        onCompositionStart={() => setComposing(true)}
        onCompositionEnd={(event) => {
          setDraft(event.currentTarget.value)
          setComposing(false)
        }}
      />
    </label>
  )
}
