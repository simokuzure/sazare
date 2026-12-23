type ReviewStateGroup = { name: string; value: number; color: string }

export default function ReviewStateBar({ groups }: { groups: ReviewStateGroup[] }) {
  return (
    <div className="review-state-bar">
      <dl>
        {groups.map((group) => (
          <div key={group.name}>
            <dt><i aria-hidden="true" style={{ backgroundColor: group.color }} />{group.name}</dt>
            <dd>{group.value}</dd>
          </div>
        ))}
      </dl>
      <div className="review-state-track" aria-hidden="true">
        {groups.map((group) => <span key={group.name} style={{ flexGrow: group.value, backgroundColor: group.color }} />)}
      </div>
    </div>
  )
}
