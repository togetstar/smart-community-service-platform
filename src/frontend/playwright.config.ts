import { defineConfig } from '@playwright/test'

const maven = process.env.FORUM_TEST_MAVEN || (process.platform === 'win32' ? 'mvnw.cmd' : 'bash ./mvnw')

export default defineConfig({
  testDir: './tests/e2e',
  fullyParallel: false,
  workers: 1,
  reporter: [['list'], ['junit', { outputFile: 'test-results/junit.xml' }]],
  use: {
    baseURL: 'http://127.0.0.1:5173',
    trace: 'retain-on-failure',
    launchOptions: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE
      ? { executablePath: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE }
      : {},
  },
  webServer: [
    {
      command: maven + ' -q test-compile spring-boot:test-run -Dspring-boot.run.main-class=testsupport.ForumBrowserFixture',
      cwd: '../backend',
      url: 'http://127.0.0.1:8081/api/boards',
      timeout: 120000,
      reuseExistingServer: false,
      stdout: 'pipe',
      stderr: 'pipe',
    },
    {
      command: 'npm run build && npm exec vite preview -- --host 127.0.0.1 --port 5173 --strictPort',
      url: 'http://127.0.0.1:5173',
      env: { FORUM_API_PROXY: 'http://127.0.0.1:8081' },
      timeout: 120000,
      reuseExistingServer: false,
      stdout: 'pipe',
      stderr: 'pipe',
    },
  ],
})
