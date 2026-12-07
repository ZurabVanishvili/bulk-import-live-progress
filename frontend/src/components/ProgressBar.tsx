import { formatNumber } from '../format'

export function ProgressBar({ processed, total, active }: { processed: number; total: number; active: boolean }) {
  const percent = total > 0 ? Math.min(100, (processed / total) * 100) : 0
  return (
    <div className="progress" role="progressbar" aria-valuenow={Math.round(percent)} aria-valuemin={0} aria-valuemax={100}>
      <div className="progress-track">
        <div className={`progress-fill${active ? ' progress-fill-active' : ''}`} style={{ width: `${percent}%` }} />
      </div>
      <div className="progress-label">
        <span>{formatNumber(processed)} / {formatNumber(total)}</span>
        <span>{percent.toFixed(0)}%</span>
      </div>
    </div>
  )
}
