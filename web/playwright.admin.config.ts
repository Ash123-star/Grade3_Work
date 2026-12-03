import { defineConfig } from '@playwright/test';
import { chromeLaunchOptions } from './playwright.shared';

export default defineConfig({
  testDir: './tests/admin',
  outputDir: '../output/web-e2e/admin',
  timeout: 30000,
  use: {
    baseURL: 'http://127.0.0.1:5177',
    launchOptions: chromeLaunchOptions,
  },
  webServer: {
    command: 'npm run dev -- --port 5177 --strictPort',
    url: 'http://127.0.0.1:5177',
    reuseExistingServer: !process.env.CI,
  },
  projects: [
    { name: 'desktop', use: { viewport: { width: 1440, height: 1000 } } },
    { name: 'mobile', use: { viewport: { width: 390, height: 844 } } },
  ],
  reporter: 'list',
});
