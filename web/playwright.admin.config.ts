import { defineConfig } from '@playwright/test';
import { chromeLaunchOptions } from './playwright.shared';

const port=Number(process.env.ADMIN_WEB_PORT??'5177');
if(!Number.isInteger(port)||port<1024||port>65535)throw new Error('Invalid ADMIN_WEB_PORT');
const url=`http://127.0.0.1:${port}`;

export default defineConfig({
  testDir: './tests/admin',
  outputDir: '../output/web-e2e/admin',
  timeout: 30000,
  use: {
    baseURL: url,
    launchOptions: chromeLaunchOptions,
  },
  webServer: {
    command: `npm run dev -- --port ${port} --strictPort`,
    url,
    reuseExistingServer: !process.env.CI && !process.env.ADMIN_WEB_PORT,
  },
  projects: [
    { name: 'desktop', use: { viewport: { width: 1440, height: 1000 } } },
    { name: 'mobile', use: { viewport: { width: 390, height: 844 } } },
  ],
  reporter: 'list',
});
