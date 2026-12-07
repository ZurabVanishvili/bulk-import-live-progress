import type { ImportStatus } from '../api'

export function StatusBadge({ status, cancelRequested }: { status: ImportStatus; cancelRequested?: boolean }) {
  const label = status === 'RUNNING' && cancelRequested ? 'CANCELLING' : status
  return <span className={`badge badge-${status.toLowerCase()}`}>{label}</span>
}
