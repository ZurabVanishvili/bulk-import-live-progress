import { expect, request as playwrightRequest, test, type APIRequestContext, type Page } from '@playwright/test'
import { copyFileSync, mkdirSync, readFileSync } from 'node:fs'
import { generateCustomers } from '../generate'

const BASE_URL = process.env.E2E_BASE_URL ?? 'http://localhost:8083'
const USER_PASSWORD = process.env.DEMO_USER_PASSWORD ?? 'demo-user-pass'
const ADMIN_PASSWORD = process.env.DEMO_ADMIN_PASSWORD ?? 'demo-admin-pass'
const VIEWPORT = { width: 1600, height: 1200 }
const DOCS = '../docs'
const TMP = 'e2e/.media-tmp'

async function apiSession(username: string, password: string): Promise<APIRequestContext> {
  const api = await playwrightRequest.newContext({ baseURL: BASE_URL })
  await api.get('/api/auth/csrf')
  const response = await api.post('/api/auth/login', { form: { username, password }, headers: await csrf(api) })
  expect(response.status()).toBe(200)
  return api
}

async function csrf(api: APIRequestContext): Promise<Record<string, string>> {
  const token = (await api.storageState()).cookies.find((c) => c.name === 'XSRF-TOKEN')?.value ?? ''
  return { 'X-XSRF-TOKEN': token }
}

async function uploadVia(api: APIRequestContext, name: string, content: Buffer): Promise<string> {
  const response = await api.post('/api/imports', {
    multipart: { file: { name, mimeType: 'text/csv', buffer: content } },
    headers: await csrf(api),
  })
  expect(response.status()).toBe(202)
  return (await response.json()).jobId as string
}

async function awaitStatus(api: APIRequestContext, id: string, status: string) {
  await expect.poll(async () => (await (await api.get(`/api/imports/${id}`)).json()).status, { timeout: 120_000 }).toBe(status)
}

async function login(page: Page, username: string, password: string, delay: number) {
  await page.goto('/')
  await page.getByLabel('Username').pressSequentially(username, { delay })
  await page.getByLabel('Password').pressSequentially(password, { delay: delay / 3 })
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.getByTestId('socket-state')).toHaveText('Live')
}

test('capture cover, screenshots and demo video', async ({ browser }) => {
  mkdirSync(TMP, { recursive: true })

  // 1. Earlier jobs for context in the table (not recorded): completed, failed and cancelled imports.
  const alice = await apiSession('alice', USER_PASSWORD)
  const bob = await apiSession('bob', USER_PASSWORD)
  const bobFile = generateCustomers('newsletter-signups.csv', 8_000, 10)
  await awaitStatus(bob, await uploadVia(bob, 'newsletter-signups.csv', readFileSync(bobFile.out)), 'COMPLETED')
  const small = generateCustomers('customers-march.csv', 5_000, 11)
  await awaitStatus(alice, await uploadVia(alice, 'customers-march.csv', readFileSync(small.out)), 'COMPLETED')
  const lines = readFileSync(generateCustomers('partner-export.csv', 3_000, 12).out, 'utf8').split('\n')
  lines[1500] = 'CUST-0001500,"unterminated@example.test,Broken Row,DE,2020-01-01,1.00'
  await awaitStatus(alice, await uploadVia(alice, 'partner-export.csv', Buffer.from(lines.join('\n'))), 'FAILED')
  const big = generateCustomers('legacy-crm.csv', 50_000, 13)
  const cancelled = await uploadVia(alice, 'legacy-crm.csv', readFileSync(big.out))
  await expect.poll(async () => (await (await alice.get(`/api/imports/${cancelled}`)).json()).processedRows,
    { timeout: 60_000 }).toBeGreaterThan(5_000)
  await alice.post(`/api/imports/${cancelled}/cancel`, { headers: await csrf(alice) })
  await awaitStatus(alice, cancelled, 'CANCELLED')
  const april = generateCustomers('customers-april.csv', 20_000, 14)
  await awaitStatus(alice, await uploadVia(alice, 'customers-april.csv', readFileSync(april.out)), 'COMPLETED')

  // 2. Recorded demo: login -> upload 200k rows -> live progress -> error CSV download.
  const demoFile = generateCustomers('customers-200k.csv', 200_000, 20240601)
  const context = await browser.newContext({ viewport: VIEWPORT, recordVideo: { dir: `${TMP}/video`, size: VIEWPORT } })
  const page = await context.newPage()
  await login(page, 'alice', USER_PASSWORD, 120)
  await page.waitForTimeout(1200)
  await page.getByTestId('dropzone').hover()
  await page.waitForTimeout(800)
  await page.getByTestId('file-input').setInputFiles(demoFile.out)

  const row = page.locator('tbody tr', { hasText: 'customers-200k.csv' }).first()
  await expect(row).toHaveAttribute('data-status', 'RUNNING', { timeout: 30_000 })
  await expect.poll(async () => Number(await row.getByRole('progressbar').getAttribute('aria-valuenow')),
    { timeout: 120_000, intervals: [100] }).toBeGreaterThanOrEqual(45)
  await page.screenshot({ path: `${DOCS}/cover.png` })

  await expect(row).toHaveAttribute('data-status', 'COMPLETED', { timeout: 180_000 })
  await page.waitForTimeout(1500)
  await row.getByTestId('download-errors').hover()
  await page.waitForTimeout(700)
  const downloadPromise = page.waitForEvent('download')
  await row.getByTestId('download-errors').click()
  const download = await downloadPromise
  await download.saveAs(`${TMP}/errors.csv`)
  await page.waitForTimeout(2500)
  await context.close()
  copyFileSync(await page.video()!.path(), `${TMP}/demo.webm`)

  // 3. Admin view of all jobs (not recorded).
  const adminContext = await browser.newContext({ viewport: VIEWPORT })
  const adminPage = await adminContext.newPage()
  await login(adminPage, 'admin', ADMIN_PASSWORD, 0)
  await expect(adminPage.locator('tbody tr').first()).toHaveAttribute('data-status', 'COMPLETED')
  await adminPage.waitForTimeout(500)
  await adminPage.screenshot({ path: `${DOCS}/screenshot-admin-jobs.png` })
  await adminContext.close()

  const errorLines = readFileSync(`${TMP}/errors.csv`, 'utf8').trim().split('\n').length - 1
  expect(errorLines).toBe(demoFile.invalid)
})
