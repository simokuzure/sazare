import type { LearningMode } from '../i18n/translationDirections'
import type { ReviewFocusType } from './review'
import type { ErrorConfirmationMode } from './userError'

export type LeaveGuard = () => boolean
export type LeaveGuardListener = (guard: LeaveGuard | null) => void
export type ImportSeverity = 'LOW' | 'MEDIUM' | 'HIGH'

export type ChatImportMode = ErrorConfirmationMode | 'NEW_EXPRESSION'

export type ChatImportCandidate = {
  focusType: ReviewFocusType
  errorTypeId: number
  name: string
  description: string
  severity: ImportSeverity
  evidence: Array<{ messageId: number; originalText: string }>
  correctedExpression: string
  reviewSourceText: string
  referenceAnswer: string
}

export type ChatImportAnalysis = {
  checkedUserMessageIds: number[]
  candidates: ChatImportCandidate[]
}

export type ChatImportDraft = ChatImportCandidate & {
  key: number
  selected: boolean
  saved: boolean
  mode: ChatImportMode
  userErrorTypeId: string
  originalExpression: string
}

export type ChatImportItem = {
  mode: ChatImportMode
  errorTypeId?: number
  userErrorTypeId?: number
  name?: string
  description?: string
  originalExpression?: string
  severity: ImportSeverity
  reviewSourceText: string
  referenceAnswer: string
}

export type ChatImportPayload = { learningMode: LearningMode; items: ChatImportItem[] }
export type ChatImportCardResult = {
  cardId: number
  userErrorTypeId: number
  questionIds: number[]
  action: 'CREATED' | 'UPDATED' | 'REACTIVATED'
}
export type ChatImportConfirmation = { cards: ChatImportCardResult[] }
