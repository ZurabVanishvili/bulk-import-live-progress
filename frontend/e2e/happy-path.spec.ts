import { expect, test } from '@playwright/test'
import { readFileSync } from 'node:fs'
import { generateCustomers } from './generate'

const PASSWORD = process.env.DEMO_USER_PASSWORD ?? 'demo-user-pass'

test('user signs in, uploads a CSV, sees live progress and downloads the error report', async ({ page }) => {
  const file = generateCustomers('e2e-customers.csv', 60_000, 7)

  await page.goto('/')
  await page.getByLabel('Username').fill('alice')
  await page.getByLabel('Password').fill(PASSWORD)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.getByText('My imports')).toBeVisible()
  await expect(page.getByTestId('socket-state')).toHaveText('Live')

  await page.getByTestId('file-input').setInputFiles(file.out)
  await expect(page.getByRole('status')).toContainText('60,000 rows queued')

  // Newest first: the first matching row is the job just created.
  const row = page.locator('tbody tr', { hasText: 'e2e-customers.csv' }).first()
  await expect(row).toHaveAttribute('data-status', 'COMPLETED', { timeout: 90_000 })
  await expect(row.getByRole('progressbar')).toHaveAttribute('aria-valuenow', '100')
  await expect(row.getByTestId('failed-count')).toHaveText(file.invalid.toLocaleString('en-US'))
  // The page does not poll: status changes after the upload reach it only through STOMP messages.
  await expect(row.getByTestId('rows-per-sec')).toHaveText(/^[\d,]+$/)

  const downloadPromise = page.waitForEvent('download')
  await row.getByTestId('download-errors').click()
  const download = await downloadPromise
  const lines = readFileSync(await download.path(), 'utf8').trim().split('\n')
  expect(lines[0]).toBe('row,field,reason')
  // The generator introduces exactly one error per invalid row.
  expect(lines).toHaveLength(file.invalid + 1)
})

test('wrong password shows an error', async ({ page }) => {
  await page.goto('/')
  await page.getByLabel('Username').fill('alice')
  await page.getByLabel('Password').fill('not-the-password')
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.getByRole('alert')).toHaveText('Invalid username or password')
})
