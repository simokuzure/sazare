import type { PracticeNotice } from '../types/api'
import Illustration from './Illustration'

type StatusNoticeProps = {
  notice: PracticeNotice
  className?: string
  actionLabel?: string
  onAction?: () => void
}

export default function StatusNotice({ notice, className, actionLabel, onAction }: StatusNoticeProps) {
  const classes = ['notice', notice.kind === 'error' ? 'is-error' : null, className].filter(Boolean).join(' ')
  return (
    <div className={classes} role={notice.kind === 'error' ? 'alert' : 'status'}>
      {notice.illustration ? <Illustration name={notice.illustration} className="notice-illustration" /> : null}
      <strong>{notice.title}</strong>
      <p>{notice.message}</p>
      {actionLabel && onAction ? <button type="button" onClick={onAction}>{actionLabel}</button> : null}
    </div>
  )
}
