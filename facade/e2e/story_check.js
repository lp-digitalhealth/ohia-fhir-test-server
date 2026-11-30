// Browser check of the Story workspace (Playwright, Chromium): UC07 in six steps, each with a "without the exchange"
// and a "with the exchange" column and buttons that open the workspace that shows the step.
// Env: FACADE (default http://localhost:8091), API_TOKEN. Argument: a folder for the screenshot.
const { chromium } = require('playwright');
const FACADE = process.env.FACADE || 'http://localhost:8091';
const TOKEN = process.env.API_TOKEN;
if (!TOKEN) { console.error('API_TOKEN is required'); process.exit(2); }
(async () => {
  const out = process.argv[2] || '.'; const res = [];
  const ok = (n, c, d) => { res.push(c); console.log((c ? 'PASS ' : 'FAIL ') + n + (d ? ' | ' + d : '')); };
  const b = await chromium.launch();
  const p = await (await b.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 2 })).newPage();
  const errs = []; p.on('pageerror', e => errs.push(String(e))); p.on('console', m => { if (m.type() === 'error') errs.push(m.text()); });
  await p.goto(FACADE + '/viewer/');
  await p.click('#role-story');
  ok('the story shows without a token: it is fixed text, no data', (await p.locator('#story7 section.story7-row').count()) === 6);
  const text = await p.locator('#story7').innerText();
  ok('each step has both columns', (await p.locator('#story7 .story7-before').count()) === 6 && (await p.locator('#story7 .story7-after').count()) === 6
    && text.includes('Linda says yes') && text.includes('three business days later'));
  ok('the left column is labelled as a general description, not a measurement', text.includes('not a measurement'));
  await p.screenshot({ path: out + '/story.png', fullPage: true });
  await p.fill('#token', TOKEN); await p.click('#load'); await p.waitForTimeout(500);
  await p.locator('#story7 section.story7-row').nth(3).getByRole('button', { name: 'See it: Referring practice' }).click();
  await p.waitForFunction(() => !document.querySelector('#role-view-referring').hidden && document.querySelectorAll('#outbox .work-row').length >= 2);
  ok('"See it" opens the workspace that shows the step', (await p.locator('#role-referring').getAttribute('aria-pressed')) === 'true');
  await p.setViewportSize({ width: 420, height: 800 }); await p.click('#role-story');
  ok('on a narrow screen the columns stack', (await p.locator('#story7 .story7-cols').isHidden()));
  ok('no script errors', errs.length === 0, errs.join(' ; '));
  await b.close();
  console.log(res.filter(Boolean).length + ' of ' + res.length + ' checks passed');
  process.exit(res.every(Boolean) ? 0 : 1);
})().catch(e => { console.error(e); process.exit(1); });
