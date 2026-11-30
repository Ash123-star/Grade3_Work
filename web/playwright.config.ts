import { defineConfig } from '@playwright/test';
import { chromeLaunchOptions } from './playwright.shared';

export default defineConfig({
  testDir: './tests/legacy',
  outputDir: '../output/web-e2e/legacy',
  timeout: 30000,
  use: {
    baseURL: 'http://127.0.0.1:5178',
    launchOptions: chromeLaunchOptions,
  },
  webServer: {
    command: 'npm run dev -- --port 5178 --strictPort',
    url: 'http://127.0.0.1:5178',
    reuseExistingServer: !process.env.CI,
  },
  projects: [
    { name: 'desktop', use: { viewport: { width: 1280, height: 900 } } },
    { name: 'mobile', use: { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true } },
  ],
  reporter: 'list',
});
