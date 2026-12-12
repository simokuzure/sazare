export type IllustrationName =
  | 'empty-practice-sentence'
  | 'empty-practice-article'
  | 'empty-reviews'
  | 'reviews-complete'
  | 'empty-answer-records'
  | 'empty-questions'
  | 'empty-tags'
  | 'load-error'

type IllustrationProps = {
  name: IllustrationName
  className?: string
}

// Purely decorative watercolor art, so it is hidden from assistive technology.
export default function Illustration({ name, className }: IllustrationProps) {
  return (
    <img
      className={['illustration', className].filter(Boolean).join(' ')}
      src={`/illustrations/${name}.webp`}
      alt=""
      aria-hidden="true"
      loading="lazy"
      decoding="async"
    />
  )
}
