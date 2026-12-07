import { execFileSync } from 'node:child_process'
import { mkdtempSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'

export interface GeneratedFile {
  rows: number
  invalid: number
  sha256: string
  out: string
}

/** Runs the repository's deterministic generator (scripts/generate-customers.mjs) into a temp directory. */
export function generateCustomers(fileName: string, rows: number, seed: number): GeneratedFile {
  const out = join(mkdtempSync(join(tmpdir(), 'bulk-import-e2e-')), fileName)
  const script = fileURLToPath(new URL('../../scripts/generate-customers.mjs', import.meta.url))
  const stdout = execFileSync(process.execPath, [script, '--rows', String(rows), '--seed', String(seed), '--out', out], {
    encoding: 'utf8',
  })
  return JSON.parse(stdout) as GeneratedFile
}
