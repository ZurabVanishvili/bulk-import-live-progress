import { defineConfig, devices } from '@playwright/test'

/**
 * End-to-end tests run against the docker compose stack (nginx on :8083) by default.
 * Set E2E_BASE_URL=http://localhost:5173 to run against the Vite dev server instead.
 */
export default defineConfig({
  testDir: './e2e',
  testIgnore: '**/media/**',
  timeout: 120_000,
  retries: process.env.CI ? 1 : 0,
  reporter: process.env.CI ? [['list'], ['html', { open: 'never' }]] : 'list',
  use: {
    baseURL: process.env.E2E_BASE_URL ?? 'http://localhost:8083',
    trace: 'retain-on-failure',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
})
