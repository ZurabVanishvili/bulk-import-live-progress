import { api, TERMINAL_STATUSES, type ImportJob, type ProgressMessage } from '../api'
import { formatDuration, formatNumber, formatTime } from '../format'
import { ProgressBar } from './ProgressBar'
import { StatusBadge } from './StatusBadge'

interface Props {
  jobs: ImportJob[]
  live: Map<string, ProgressMessage>
  showOwner: boolean
  onCancel: (id: string) => void
  onResume: (id: string) => void
}

/** Live value from STOMP while running; for finished jobs the average over the job's run time. */
function rowsPerSecond(job: ImportJob, progress: ProgressMessage | undefined): string {
  if (progress && progress.rowsPerSec > 0) return formatNumber(progress.rowsPerSec)
  if (job.startedAt && job.finishedAt) {
    const seconds = (Date.parse(job.finishedAt) - Date.parse(job.startedAt)) / 1000
    if (seconds > 0) return formatNumber(Math.round(job.processedRows / seconds))
  }
  return '—'
}

export function JobsTable({ jobs, live, showOwner, onCancel, onResume }: Props) {
  if (jobs.length === 0) {
    return <p className="muted empty">No imports yet. Upload a CSV file to start.</p>
  }
  return (
    <table className="jobs">
      <thead>
        <tr>
          <th>File</th>
          {showOwner && <th>Owner</th>}
          <th>Status</th>
          <th className="col-progress">Progress</th>
          <th className="num">Failed</th>
          <th className="num">Rows/s</th>
          <th>Started</th>
          <th>Duration</th>
          <th />
        </tr>
      </thead>
      <tbody>
        {jobs.map((job) => {
          const progress = live.get(job.id)
          const status = progress?.status ?? job.status
          const processed = progress?.processed ?? job.processedRows
          const total = progress?.total ?? job.totalRows
          const failed = progress?.failed ?? job.failedRows
          const terminal = TERMINAL_STATUSES.has(status)
          return (
            <tr key={job.id} data-testid={`job-${job.id}`} data-status={status}>
              <td className="file" title={job.errorMessage ?? job.fileName}>
                {job.fileName}
                {status === 'FAILED' && job.errorMessage && <div className="error small">{job.errorMessage}</div>}
              </td>
              {showOwner && <td>{job.owner}</td>}
              <td><StatusBadge status={status} cancelRequested={job.cancelRequested} /></td>
              <td><ProgressBar processed={processed} total={total} active={status === 'RUNNING'} /></td>
              <td className="num" data-testid="failed-count">{failed > 0 ? <span className="failed">{formatNumber(failed)}</span> : '0'}</td>
              <td className="num" data-testid="rows-per-sec">{rowsPerSecond(job, progress)}</td>
              <td>{formatTime(job.startedAt)}</td>
              <td>{formatDuration(job.startedAt, job.finishedAt)}</td>
              <td>
                <div className="actions">
                {(status === 'RUNNING' || status === 'QUEUED' || status === 'INTERRUPTED') && !job.cancelRequested && (
                  <button className="button-secondary" onClick={() => onCancel(job.id)}>Cancel</button>
                )}
                {status === 'INTERRUPTED' && (
                  <button className="button-secondary" onClick={() => onResume(job.id)}>Resume</button>
                )}
                {terminal && failed > 0 && (
                  <a className="button-link" href={api.errorReportUrl(job.id)} download data-testid="download-errors">
                    Error CSV
                  </a>
                )}
                </div>
              </td>
            </tr>
          )
        })}
      </tbody>
    </table>
  )
}
