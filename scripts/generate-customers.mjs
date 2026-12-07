#!/usr/bin/env node
// Deterministic generator of synthetic customer CSV files.
//
//   node scripts/generate-customers.mjs --rows 200000 --out data/customers-200k.csv
//
// Options: --rows (default 200000), --invalid-rate (default 0.02), --seed (default 20240601), --out.
// The same options always produce a byte-identical file; the SHA-256 is printed so runs can be compared.
// All data is synthetic: names are combined from short generic lists and emails use the reserved
// example.test domain.

import { createHash } from 'node:crypto'
import { createWriteStream, mkdirSync } from 'node:fs'
import { dirname } from 'node:path'
import { once } from 'node:events'

const HEADER = 'external_id,email,full_name,country_code,signup_date,credit_limit'
const FIRST = ['Ada', 'Ben', 'Cleo', 'Dan', 'Eva', 'Finn', 'Gia', 'Hugo', 'Ivy', 'Jon', 'Kai', 'Lena', 'Milo',
  'Nora', 'Owen', 'Pia', 'Quinn', 'Rosa', 'Sam', 'Tara', 'Uma', 'Vito', 'Wren', 'Xena', 'Yuri', 'Zoe']
const LAST = ['Archer', 'Brook', 'Carter', 'Dale', 'Ellis', 'Frost', 'Grove', 'Hale', 'Irwin', 'Jett', 'Knox',
  'Lane', 'Moss', 'North', 'Oakes', 'Pike', 'Reed', 'Stone', 'Tate', 'Vale', 'West', 'Young']
const COUNTRIES = ['DE', 'FR', 'NL', 'ES', 'IT', 'PL', 'SE', 'GE', 'US', 'GB', 'CA', 'JP']
const DAY_MS = 86_400_000
const FIRST_DAY = Date.UTC(2015, 0, 1)
const DAYS = 3652 // 2015-01-01 .. 2024-12-31

/** mulberry32: tiny, fast, seedable PRNG with a fixed sequence for a given seed. */
function mulberry32(seed) {
  let a = seed >>> 0
  return () => {
    a = (a + 0x6d2b79f5) >>> 0
    let t = a
    t = Math.imul(t ^ (t >>> 15), t | 1)
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61)
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

const pick = (random, list) => list[Math.floor(random() * list.length)]

function validRow(random, row) {
  const first = pick(random, FIRST)
  const last = pick(random, LAST)
  const id = `CUST-${String(row).padStart(7, '0')}`
  const email = `${first}.${last}.${row}@example.test`.toLowerCase()
  const country = pick(random, COUNTRIES)
  const date = new Date(FIRST_DAY + Math.floor(random() * DAYS) * DAY_MS).toISOString().slice(0, 10)
  const credit = (Math.floor(random() * 5_000_000) / 100).toFixed(2)
  return [id, email, `${first} ${last}`, country, date, credit]
}

// Each corruption produces exactly one validation error.
const CORRUPTIONS = [
  (f) => { f[1] = f[1].replace('@', ' at ') },  // invalid email
  (f) => { f[3] = f[3].toLowerCase() },         // invalid country code
  (f) => { f[4] = f[4].slice(0, 5) + '13-01' }, // invalid month
  (f) => { f[5] = '-' + f[5] },                 // negative credit limit
  (f) => { f[2] = '' },                         // missing full name
  (f) => f.splice(3),                           // wrong column count
]

export async function generate({ rows, invalidRate, seed, out }) {
  mkdirSync(dirname(out), { recursive: true })
  const random = mulberry32(seed)
  const hash = createHash('sha256')
  const stream = createWriteStream(out)
  let invalid = 0
  let buffer = HEADER + '\n'
  for (let row = 1; row <= rows; row++) {
    const fields = validRow(random, row)
    if (random() < invalidRate) {
      pick(random, CORRUPTIONS)(fields)
      invalid++
    }
    buffer += fields.join(',') + '\n'
    if (buffer.length > 1 << 16 || row === rows) {
      hash.update(buffer)
      if (!stream.write(buffer)) await once(stream, 'drain')
      buffer = ''
    }
  }
  stream.end()
  await once(stream, 'finish')
  return { rows, invalid, sha256: hash.digest('hex'), out }
}

function parseArgs(argv) {
  const options = { rows: 200_000, invalidRate: 0.02, seed: 20240601, out: 'data/customers-200k.csv' }
  for (let i = 0; i < argv.length; i += 2) {
    const [key, value] = [argv[i], argv[i + 1]]
    if (key === '--rows') options.rows = Number(value)
    else if (key === '--invalid-rate') options.invalidRate = Number(value)
    else if (key === '--seed') options.seed = Number(value)
    else if (key === '--out') options.out = value
    else throw new Error(`Unknown option ${key}`)
  }
  return options
}

if (import.meta.url === `file://${process.argv[1]}` || process.argv[1]?.endsWith('generate-customers.mjs')) {
  const result = await generate(parseArgs(process.argv.slice(2)))
  console.log(JSON.stringify(result))
}
