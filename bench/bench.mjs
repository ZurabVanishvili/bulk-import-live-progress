#!/usr/bin/env node
// Import benchmark against the running docker compose stack.
//
//   docker compose up -d --build
//   node bench/bench.mjs              # 1 warm-up + 5 measured runs, writes bench/results.md
//
// Options: --base http://localhost:8082  --runs 5  --warmup 1  --file data/customers-200k.csv  --out bench/results.md
// Password of alice: env DEMO_USER_PASSWORD (default demo-user-pass).
//
// Before each run the customer and import_error tables are truncated so every run starts from the
// same database size. The script refuses to run if the demo throttle is enabled on the backend.

import { execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { existsSync, openAsBlob, readFileSync, writeFileSync } from 'node:fs'
import os from 'node:os'
import { basename } from 'node:path'
import { generate } from '../scripts/generate-customers.mjs'

const args = Object.fromEntries(
  process.argv.slice(2).reduce((pairs, value, i, all) => (i % 2 === 0 ? [...pairs, [value.replace(/^--/, ''), all[i + 1]]] : pairs), []),
)
const BASE = args.base ?? 'http://localhost:8082'
const RUNS = Number(args.runs ?? 5)
const WARMUP = Number(args.warmup ?? 1)
const FILE = args.file ?? 'data/customers-200k.csv'
const OUT = args.out ?? 'bench/results.md'
const PASSWORD = process.env.DEMO_USER_PASSWORD ?? 'demo-user-pass'
const BACKEND = 'bulk-import-backend-1'
const POSTGRES = 'bulk-import-postgres-1'

const docker = (...a) => execFileSync('docker', a, { encoding: 'utf8' }).trim()

function backendEnv() {
  const lines = docker('inspect', BACKEND, '--format', '{{range .Config.Env}}{{println .}}{{end}}').split('\n')
  return Object.fromEntries(lines.filter(Boolean).map((l) => [l.slice(0, l.indexOf('=')), l.slice(l.indexOf('=') + 1)]))
}

class Session {
  cookies = new Map()

  absorb(response) {
    for (const cookie of response.headers.getSetCookie()) {
      const [pair, ...attributes] = cookie.split(';')
      const [name, value] = [pair.slice(0, pair.indexOf('=')), pair.slice(pair.indexOf('=') + 1)]
      const expired = attributes.some((a) => a.trim().toLowerCase() === 'max-age=0')
      if (expired || value === '') this.cookies.delete(name)
      else this.cookies.set(name, value)
    }
  }

  async fetch(path, init = {}) {
    const headers = new Headers(init.headers)
    headers.set('Cookie', [...this.cookies].map(([k, v]) => `${k}=${v}`).join('; '))
    if (this.cookies.has('XSRF-TOKEN')) headers.set('X-XSRF-TOKEN', this.cookies.get('XSRF-TOKEN'))
    const response = await fetch(BASE + path, { ...init, headers })
    this.absorb(response)
    return response
  }

  static async login(username, password) {
    const session = new Session()
    await session.fetch('/api/auth/csrf')
    const response = await session.fetch('/api/auth/login', { method: 'POST', body: new URLSearchParams({ username, password }) })
    if (!response.ok) throw new Error(`login failed: ${response.status}`)
    return session
  }
}

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

async function runOnce(session) {
  docker('exec', POSTGRES, 'psql', '-U', 'bulkimport', '-d', 'bulkimport', '-q', '-c', 'TRUNCATE customer, import_error')
  const form = new FormData()
  form.append('file', await openAsBlob(FILE, { type: 'text/csv' }), basename(FILE))
  const t0 = performance.now()
  const created = await session.fetch('/api/imports', { method: 'POST', body: form })
  if (created.status !== 202) throw new Error(`upload failed: ${created.status} ${await created.text()}`)
  const { jobId } = await created.json()
  const uploadSeconds = (performance.now() - t0) / 1000
  let job
  do {
    await sleep(100)
    job = await (await session.fetch(`/api/imports/${jobId}`)).json()
  } while (!['COMPLETED', 'FAILED', 'CANCELLED'].includes(job.status))
  const endToEndSeconds = (performance.now() - t0) / 1000
  if (job.status !== 'COMPLETED') throw new Error(`job ${jobId} ended ${job.status}: ${job.errorMessage}`)
  const processingSeconds = (Date.parse(job.finishedAt) - Date.parse(job.startedAt)) / 1000
  return {
    jobId,
    rows: job.processedRows,
    failed: job.failedRows,
    uploadSeconds,
    processingSeconds,
    endToEndSeconds,
    rowsPerSec: job.processedRows / processingSeconds,
  }
}

function machine() {
  const cpus = os.cpus()
  let physicalCores = 'n/a'
  if (process.platform === 'win32') {
    try {
      physicalCores = execFileSync('powershell', ['-NoProfile', '-Command', '(Get-CimInstance Win32_Processor | Measure-Object -Property NumberOfCores -Sum).Sum'], { encoding: 'utf8' }).trim()
    } catch { /* optional */ }
  }
  const [dockerMem, dockerCpus, dockerVersion] = docker('info', '--format', '{{.MemTotal}}|{{.NCPU}}|{{.ServerVersion}}').split('|')
  const limit = (name) => (Number(docker('inspect', name, '--format', '{{.HostConfig.Memory}}')) / 2 ** 20).toFixed(0) + ' MiB'
  return {
    cpu: cpus[0].model.trim(),
    cores: `${physicalCores} physical / ${cpus.length} logical`,
    ram: `${(os.totalmem() / 2 ** 30).toFixed(1)} GiB`,
    os: `${os.version()} (${os.release()})`,
    docker: `Docker ${dockerVersion}, VM memory ${(Number(dockerMem) / 2 ** 30).toFixed(1)} GiB, ${dockerCpus} CPUs`,
    limits: `backend container ${limit(BACKEND)}, postgres container ${limit(POSTGRES)}`,
    node: process.version,
  }
}

const fmt = (n, digits = 2) => n.toFixed(digits)
const int = (n) => Math.round(n).toLocaleString('en-US')

async function main() {
  const env = backendEnv()
  const throttle = env.IMPORT_DEMO_THROTTLE_PER_CHUNK ?? '0ms'
  if (!/^0+(ms|s)?$/.test(throttle)) throw new Error(`Demo throttle is enabled (${throttle}); restart the stack without it.`)
  if (!existsSync(FILE)) console.log('generated', await generate({ rows: 200_000, invalidRate: 0.02, seed: 20240601, out: FILE }))
  const sha256 = createHash('sha256').update(readFileSync(FILE)).digest('hex')

  const session = await Session.login('alice', PASSWORD)
  for (let i = 0; i < WARMUP; i++) console.log('warm-up', await runOnce(session))
  const runs = []
  for (let i = 0; i < RUNS; i++) {
    const result = await runOnce(session)
    console.log(`run ${i + 1}`, result)
    runs.push(result)
  }

  const sorted = [...runs].sort((a, b) => a.processingSeconds - b.processingSeconds)
  const median = sorted[Math.floor(sorted.length / 2)]
  const m = machine()
  const date = new Date().toISOString().slice(0, 16).replace('T', ' ') + ' UTC'
  const markdown = `# Benchmark results

Generated by \`node bench/bench.mjs\` on ${date}. Do not edit by hand; re-run the script instead.

## What is measured

- Input: \`${FILE}\` from \`scripts/generate-customers.mjs\` (200,000 data rows, fixed seed 20240601,
  ${int(median.failed)} invalid rows ≈ ${fmt((median.failed / median.rows) * 100, 2)}%, file SHA-256 \`${sha256}\`).
- Stack: \`docker compose up\` (backend + PostgreSQL 16 in containers), chunk size ${env.IMPORT_CHUNK_SIZE},
  JDBC batch size ${env.IMPORT_JDBC_BATCH_SIZE}, demo throttle \`${throttle}\` (off).
- **Processing time** = \`finishedAt - startedAt\` of the job (server side: parse, validate, insert, checkpoint).
  **Rows/s** = processed rows / processing time. **End-to-end** = client wall clock from the start of the
  upload until the client observed COMPLETED (includes the upload and up to 100 ms polling delay).
- ${WARMUP} warm-up run (not reported), then ${RUNS} measured runs. \`customer\` and \`import_error\` are truncated before every run.

## Result (median of ${RUNS} runs, with min / max)

| Metric | Median run | Min | Max |
|---|---:|---:|---:|
| Processing time (s) | ${fmt(median.processingSeconds)} | ${fmt(sorted[0].processingSeconds)} | ${fmt(sorted.at(-1).processingSeconds)} |
| Rows/s (processing) | ${int(median.rowsPerSec)} | ${int(Math.min(...runs.map((r) => r.rowsPerSec)))} | ${int(Math.max(...runs.map((r) => r.rowsPerSec)))} |
| End-to-end time (s) | ${fmt(median.endToEndSeconds)} | ${fmt(Math.min(...runs.map((r) => r.endToEndSeconds)))} | ${fmt(Math.max(...runs.map((r) => r.endToEndSeconds)))} |
| Upload request (s) | ${fmt(median.uploadSeconds)} | ${fmt(Math.min(...runs.map((r) => r.uploadSeconds)))} | ${fmt(Math.max(...runs.map((r) => r.uploadSeconds)))} |

The median run is the run with the median processing time; min/max are taken per metric.

## All runs

| Run | Rows | Failed rows | Processing (s) | Rows/s | End-to-end (s) |
|---:|---:|---:|---:|---:|---:|
${runs.map((r, i) => `| ${i + 1} | ${int(r.rows)} | ${int(r.failed)} | ${fmt(r.processingSeconds)} | ${int(r.rowsPerSec)} | ${fmt(r.endToEndSeconds)} |`).join('\n')}

## Machine

| | |
|---|---|
| CPU | ${m.cpu} |
| Cores | ${m.cores} |
| RAM | ${m.ram} |
| OS | ${m.os} |
| Docker | ${m.docker} |
| Container limits | ${m.limits} |
| Bench client | Node.js ${m.node} on the host |

Measured on a developer workstation, not a dedicated benchmark machine. Other workloads (including other
Docker containers) may have been running at the same time, so treat the numbers as indicative.
`
  writeFileSync(OUT, markdown)
  console.log(`wrote ${OUT}`)
}

await main()
