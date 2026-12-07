import { defineConfig } from '@playwright/test'

/**
 * Captures the README / portfolio media (docs/cover.png, docs/screenshot-*.png, docs/demo.mp4).
 * Run against a stack started with a demo throttle so progress is visible, see README "Media".
 */
export default defineConfig({
  testDir: './e2e/media',
  timeout: 300_000,
  workers: 1,
  reporter: 'list',
  outputDir: 'e2e/.media-tmp/results',
  use: {
    baseURL: process.env.E2E_BASE_URL ?? 'http://localhost:8083',
    browserName: 'chromium',
    viewport: { width: 1600, height: 1200 },
    deviceScaleFactor: 1,
  },
})
