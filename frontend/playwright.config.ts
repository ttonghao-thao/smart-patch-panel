import { defineConfig } from '@playwright/test';

const baseURL = process.env.UI_E2E_URL;
if (process.env.UI_E2E_PRODUCTION === '1' && !baseURL) {
  throw new Error('Set UI_E2E_URL to the deployed application.');
}

export default defineConfig({
  testDir: './e2e',
  testMatch: '**/*.pw.ts',
  outputDir: '../build/ui-tests',
  snapshotPathTemplate: '../build/ui-snapshots/{platform}/{projectName}/{arg}{ext}',
  workers: 2,
  expect: {
    toHaveScreenshot: { animations: 'disabled', caret: 'hide', maxDiffPixelRatio: 0.015 }
  },
  use: {
    baseURL: baseURL || 'http://127.0.0.1:5173',
    channel: process.env.UI_E2E_BROWSER || undefined,
    deviceScaleFactor: 1,
    locale: 'zh-CN',
    timezoneId: 'Asia/Shanghai',
    reducedMotion: 'reduce',
    launchOptions: process.env.UI_E2E_SOFTWARE_WEBGL === '1'
      ? { args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader'] }
      : undefined,
    screenshot: 'only-on-failure'
  },
  projects: [
    { name: '1920x1080', use: { viewport: { width: 1920, height: 1080 } } },
    { name: '1440x900', use: { viewport: { width: 1440, height: 900 } } },
    { name: '1366x768', use: { viewport: { width: 1366, height: 768 } } }
  ]
});
