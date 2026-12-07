import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { api, ApiError, type CurrentUser, type ImportJob, type ImportStatus, type ProgressMessage } from './api'
import { JobsTable } from './components/JobsTable'
import { LoginForm } from './components/LoginForm'
import { UploadDropzone } from './components/UploadDropzone'
import { useProgressSocket } from './useProgressSocket'

export function App() {
  const [user, setUser] = useState<CurrentUser | null | undefined>(undefined)

  useEffect(() => {
    api.me().then(setUser).catch(() => setUser(null))
  }, [])

  if (user === undefined) return null
  if (user === null) return <LoginForm onLogin={setUser} />
  return <Dashboard user={user} onLogout={() => setUser(null)} />
}

function Dashboard({ user, onLogout }: { user: CurrentUser; onLogout: () => void }) {
  const [jobs, setJobs] = useState<ImportJob[]>([])
  const [live, setLive] = useState(new Map<string, ProgressMessage>())
  const [uploading, setUploading] = useState(false)
  const [notice, setNotice] = useState<{ kind: 'error' | 'info'; text: string } | null>(null)
  const isAdmin = user.roles.includes('ADMIN')

  const refresh = useCallback(async () => {
    try {
      const page = await api.listImports(0, 20)
      setJobs(page.content)
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) onLogout()
    }
  }, [onLogout])

  useEffect(() => {
    api.listImports(0, 20).then((page) => setJobs(page.content)).catch(() => undefined)
  }, [])

  // Last status seen per job, to re-fetch the list once whenever a job changes state.
  const knownStatus = useRef(new Map<string, ImportStatus>())
  useEffect(() => {
    knownStatus.current = new Map(jobs.map((j) => [j.id, j.status]))
  }, [jobs])

  const onProgress = useCallback(
    (jobId: string, message: ProgressMessage) => {
      setLive((current) => new Map(current).set(jobId, message))
      if (knownStatus.current.get(jobId) !== message.status) {
        knownStatus.current.set(jobId, message.status)
        void refresh()
      }
    },
    [refresh],
  )

  const watched = useMemo(
    () => jobs.filter((j) => j.status === 'QUEUED' || j.status === 'RUNNING').map((j) => j.id),
    [jobs],
  )
  const socket = useProgressSocket(true, watched, onProgress, refresh)

  async function upload(file: File) {
    setUploading(true)
    setNotice(null)
    try {
      const created = await api.upload(file)
      setNotice({ kind: 'info', text: `${file.name}: ${created.totalRows.toLocaleString('en-US')} rows queued` })
      await refresh()
    } catch (e) {
      setNotice({ kind: 'error', text: e instanceof Error ? e.message : String(e) })
    } finally {
      setUploading(false)
    }
  }

  async function act(action: (id: string) => Promise<ImportJob>, id: string) {
    try {
      await action(id)
    } catch (e) {
      setNotice({ kind: 'error', text: e instanceof Error ? e.message : String(e) })
    }
    await refresh()
  }

  async function logout() {
    await api.logout().catch(() => undefined)
    onLogout()
  }

  return (
    <>
      <header className="topbar">
        <div className="brand">
          <img src="/favicon.svg" alt="" width={24} height={24} />
          Bulk Import
        </div>
        <div className="topbar-right">
          <span className={`socket socket-${socket}`} data-testid="socket-state">
            {socket === 'live' ? 'Live' : socket === 'connecting' ? 'Connecting…' : 'Reconnecting…'}
          </span>
          <span className="user">
            {user.username} <span className="muted">({user.roles.join(', ')})</span>
          </span>
          <button className="button-secondary" onClick={logout}>Sign out</button>
        </div>
      </header>
      <main className="content">
        <section className="card">
          <h2>Upload</h2>
          <UploadDropzone onFile={upload} busy={uploading} />
          {notice && <p className={notice.kind === 'error' ? 'error' : 'info'} role="status">{notice.text}</p>}
        </section>
        <section className="card">
          <div className="card-header">
            <h2>{isAdmin ? 'All imports' : 'My imports'}</h2>
            <button className="button-secondary" onClick={() => void refresh()}>Refresh</button>
          </div>
          <JobsTable
            jobs={jobs}
            live={live}
            showOwner={isAdmin}
            onCancel={(id) => void act(api.cancel, id)}
            onResume={(id) => void act(api.resume, id)}
          />
        </section>
      </main>
    </>
  )
}
