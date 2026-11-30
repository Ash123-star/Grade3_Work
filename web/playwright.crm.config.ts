import { defineConfig } from '@playwright/test';
import { chromeLaunchOptions } from './playwright.shared';

export default defineConfig({
  testDir: './tests/crm',
  outputDir: '../output/web-e2e/crm',
  timeout: 30000,
  use: {
    baseURL: 'http://127.0.0.1:5181',
    launchOptions: chromeLaunchOptions,
  },
  webServer: {
    command: 'npm run dev -- --port 5181 --strictPort',
    url: 'http://127.0.0.1:5181/crm',
    env: { VITE_CRM_ENABLED: 'true' },
    reuseExistingServer: false,
  },
  reporter: 'list',
});
