import {defineConfig} from '@playwright/test';
import base from './playwright.admin.config';

// Do not reuse a developer's Vite instance: its API target may be another database.
const port=Number(process.env.FEEDBACK_WEB_PORT??'5178');
if(!Number.isInteger(port)||port<1024||port>65535)throw new Error('Invalid FEEDBACK_WEB_PORT');
const url=`http://127.0.0.1:${port}`;
export default defineConfig(base,{
 testMatch:'feedback-live.spec.ts',
 outputDir:'../output/web-e2e/feedback-live',
 use:{baseURL:url},
 webServer:{command:`node node_modules/vite/bin/vite.js --host 127.0.0.1 --port ${port} --strictPort`,url,reuseExistingServer:false},
});
