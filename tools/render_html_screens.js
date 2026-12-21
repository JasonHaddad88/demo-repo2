// Renders the plugin pages written by ScreenshotTest.pluginPages (app/build/screenshots/*.html)
// to PNGs in a real browser, at phone size. Requires Playwright with Chromium:
//   node tools/render_html_screens.js app/build/screenshots
const path = require('path');
const { chromium } = require('playwright');

(async () => {
  const dir = path.resolve(process.argv[2] || 'app/build/screenshots');
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 400, height: 760 }, deviceScaleFactor: 3 });
  for (const name of ['compare', 'csv_table', 'export']) {
    await page.goto('file://' + path.join(dir, name + '.html'));
    await page.screenshot({ path: path.join(dir, name + '.png') });
  }
  await browser.close();
})();
