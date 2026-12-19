import { defineConfig } from '@playwright/test'
import { execFileSync } from 'node:child_process'

const project = process.env.KANBAN_TEST_PROJECT ?? ''
if (!/^kanban_test_[a-z0-9]+$/.test(project)) {
  throw new Error('Browser tests require a named disposable KANBAN_TEST_PROJECT')
}
const owner = execFileSync('docker', ['volume', 'inspect', `${project}_mysql_data`,
  '--format', '{{index .Labels "com.docker.compose.project"}}'], { encoding: 'utf8' }).trim()
if (owner !== project) throw new Error('Browser test volume does not belong to the test project')

export default defineConfig({
  testDir: '.',
  testMatch: 'e2e.spec.ts',
  workers: 1,
  retries: 0,
  use: { baseURL: 'http://127.0.0.1:3000', browserName: 'chromium',
    channel: process.env.KANBAN_PLAYWRIGHT_CHANNEL === 'chrome' ? 'chrome' : undefined, headless: true },
  reporter: 'list',
})
