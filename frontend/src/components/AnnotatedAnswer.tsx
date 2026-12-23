import type { AnswerErrorAnalysis } from '../types/review'

type Segment = { text: string; note?: string }

// 只标记能在答案里逐字找到的片段；AI 改写过的 original 定位不到，直接跳过
function buildSegments(answer: string, errors: AnswerErrorAnalysis[]): Segment[] {
  const matches = errors
    .map((error) => ({ needle: error.original.trim(), note: `${error.issue} ${error.suggestion}`.trim() }))
    .filter(({ needle }) => needle && answer.includes(needle))
    .map(({ needle, note }) => ({ start: answer.indexOf(needle), end: answer.indexOf(needle) + needle.length, note }))
    .sort((a, b) => a.start - b.start || b.end - a.end)

  const segments: Segment[] = []
  let cursor = 0
  for (const { start, end, note } of matches) {
    if (start < cursor) continue
    if (start > cursor) segments.push({ text: answer.slice(cursor, start) })
    segments.push({ text: answer.slice(start, end), note })
    cursor = end
  }
  if (cursor < answer.length) segments.push({ text: answer.slice(cursor) })
  return segments
}

export default function AnnotatedAnswer({ answer, errors }: { answer: string; errors: AnswerErrorAnalysis[] }) {
  return (
    <p lang="ja">
      {buildSegments(answer, errors).map((segment, index) => segment.note
        ? <mark key={index} title={segment.note}>{segment.text}</mark>
        : segment.text)}
    </p>
  )
}
