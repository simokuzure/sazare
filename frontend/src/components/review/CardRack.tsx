import { useEffect, useRef, useState, type ReactNode } from 'react'
import { useLanguage } from '../../i18n/LanguageContext'

const SCROLL_PAGE_RATIO = 0.8

// 横向卡片架：滚轮、两侧按钮、触控滑动和方向键都能翻
export default function CardRack({ children }: { children: ReactNode }) {
  const { text } = useLanguage()
  const rackRef = useRef<HTMLDivElement>(null)
  const [edges, setEdges] = useState({ start: true, end: true })

  useEffect(() => {
    const rack = rackRef.current
    if (!rack) return
    const updateEdges = () => setEdges({
      start: rack.scrollLeft <= 1,
      end: rack.scrollLeft + rack.clientWidth >= rack.scrollWidth - 1,
    })
    const handleWheel = (event: WheelEvent) => {
      const scrollable = rack.scrollWidth > rack.clientWidth
      if (!scrollable || Math.abs(event.deltaX) >= Math.abs(event.deltaY)) return
      event.preventDefault()
      rack.scrollBy({ left: event.deltaY })
    }
    const observer = new ResizeObserver(updateEdges)
    observer.observe(rack)
    rack.addEventListener('scroll', updateEdges, { passive: true })
    // React 的 onWheel 是 passive 监听，无法阻止页面跟着滚动
    rack.addEventListener('wheel', handleWheel, { passive: false })
    return () => {
      observer.disconnect()
      rack.removeEventListener('scroll', updateEdges)
      rack.removeEventListener('wheel', handleWheel)
    }
  }, [])

  function turn(direction: 1 | -1) {
    const rack = rackRef.current
    rack?.scrollBy({ left: direction * rack.clientWidth * SCROLL_PAGE_RATIO, behavior: 'smooth' })
  }

  return (
    <div className={`card-rack${edges.start ? ' at-start' : ''}${edges.end ? ' at-end' : ''}`}>
      <button type="button" className="card-rack-turn is-previous" hidden={edges.start} aria-label={text('向左翻看卡片', 'Scroll cards left')} onClick={() => turn(-1)}>‹</button>
      <div ref={rackRef} className="table-scroll" tabIndex={0} role="group" aria-label={text('复习卡片，可左右滚动', 'Review cards, scroll sideways')}>{children}</div>
      <button type="button" className="card-rack-turn is-next" hidden={edges.end} aria-label={text('向右翻看卡片', 'Scroll cards right')} onClick={() => turn(1)}>›</button>
    </div>
  )
}
