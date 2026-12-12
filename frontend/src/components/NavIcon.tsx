export type NavIconName = 'practice' | 'reviews' | 'answerRecords' | 'questions' | 'statistics'

const ICON_PATHS: Record<NavIconName, string[]> = {
  practice: ['M4 20h4L18.5 9.5a2.1 2.1 0 0 0-4-4L4 16v4', 'M13.5 6.5l4 4'],
  reviews: ['M5 7h11a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2Z', 'M7 4h12a2 2 0 0 1 2 2v10', 'M7 13.5l2 2 4-4.5'],
  answerRecords: ['M12 8v4l2.5 2.5', 'M3.05 11a9 9 0 1 1 .5 4', 'M3 20v-5h5'],
  questions: ['M5 4h11l3 3v13a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1Z', 'M8 10h8', 'M8 14h8', 'M8 18h5'],
  statistics: ['M4 20h16', 'M7 16v-5', 'M12 16V6', 'M17 16v-8'],
}

export default function NavIcon({ name }: { name: NavIconName }) {
  return (
    <svg className="nav-icon" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
      {ICON_PATHS[name].map((path) => <path key={path} d={path} />)}
    </svg>
  )
}
