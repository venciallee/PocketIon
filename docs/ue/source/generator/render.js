// usage: node render.js <srcDir> <outDir> <scale> file1.dc.html ...
const { chromium } = require('playwright');
const fs = require('fs'); const path = require('path');
(async () => {
  const [src, out, scale, ...files] = process.argv.slice(2);
  fs.mkdirSync(out, { recursive: true });
  const browser = await chromium.launch();
  for (const f of files) {
    const html = fs.readFileSync(path.join(src, f), 'utf8');
    const m = html.match(/"\$preview":\{"width":(\d+),"height":(\d+)\}/);
    const w = +m[1], h = +m[2];
    const page = await browser.newPage({ viewport: { width: w, height: h }, deviceScaleFactor: +scale });
    await page.goto('file://' + path.join(src, f), { waitUntil: 'load' });
    await page.evaluate(() => document.fonts && document.fonts.ready);
    await page.waitForTimeout(250);
    const el = await page.$('x-dc > div');
    await el.screenshot({ path: path.join(out, f.replace('.dc.html', '.png')), animations: 'disabled' });
    await page.close();
  }
  await browser.close();
  console.log('rendered', files.length);
})();
