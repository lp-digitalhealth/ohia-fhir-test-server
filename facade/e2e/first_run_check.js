// First-run check of the page from an EMPTY server (Playwright, Chromium): one click loads this server's UC07 sample onto
// the receiving side, then the practice record, radiographs, the plan's record, the plan's notices and the developer's
// receipt are checked. Needs the facade running with an empty data folder and able to reach the data repository (or a
// local copy of it). Env: FACADE (default http://localhost:8091), API_TOKEN. Argument: a folder for the screenshot.
const { chromium } = require('playwright');
const FACADE = process.env.FACADE || 'http://localhost:8091';
const TOKEN = process.env.API_TOKEN;
if (!TOKEN) { console.error('API_TOKEN is required'); process.exit(2); }
(async () => {
  const out = process.argv[2] || '.'; const res = [];
  const ok = (n, c, d) => { res.push(c); console.log((c ? 'PASS ' : 'FAIL ') + n + (d ? ' | ' + d : '')); };
  const b = await chromium.launch();
  const p = await (await b.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 2 })).newPage();
  const errs = []; p.on('pageerror', e => errs.push(String(e)));
  await p.goto(FACADE + '/viewer/');
  await p.fill('#token', TOKEN); await p.click('#load'); await p.waitForTimeout(800);
  await p.click('#role-practice'); await p.waitForFunction(() => document.querySelector('#inbox').textContent.includes('No referrals'));
  ok('an empty server shows no referrals', true);
  await p.click('#sample-uc07');
  await p.waitForFunction(() => document.querySelectorAll('#chart .patient-name').length === 1, null, { timeout: 60000 });
  ok('one click loads the UC07 sample and opens Joe Castle', (await p.locator('#chart .patient-name').innerText()) === 'Joe Castle' && (await p.locator('#inbox button.work-row').count()) === 1);
  await p.click('#rec-tab-images'); await p.waitForFunction(() => { const i = [...document.querySelectorAll('#chart img')]; return i.length === 2 && i.every(x => x.complete && x.naturalWidth > 0); });
  ok('both radiographs are shown', true);
  await p.click('#rec-tab-plan'); await p.waitForSelector('#plan-record-load, #rec-panel-plan .call-list li');
  if (await p.locator('#plan-record-load').count()) await p.click('#plan-record-load');
  await p.waitForFunction(() => document.querySelector('#rec-panel-plan').textContent.includes('Claims history at the plan'), null, { timeout: 30000 });
  const plan = await p.locator('#rec-panel-plan').evaluate(n => n.textContent);
  ok('the plan answers for the loaded referral and names the attributed dentist', plan.includes('Maximilian Garcia') && plan.includes('D0274'));
  await p.screenshot({ path: out + '/fresh-plan-record.png', fullPage: true });
  await p.click('#role-payer'); await p.waitForSelector('#payer-feed tr td');
  ok('the plan sees the referral notice', (await p.locator('#payer-feed').innerText()).includes('Joe Castle'));
  await p.click('#role-developer'); await p.click('#tab-received'); await p.waitForSelector('#list tr td');
  await p.locator('#list tr').nth(1).getByRole('button', { name: 'Open' }).click();
  await p.waitForFunction(() => document.querySelectorAll('#detail-checks li .badge').length >= 8);
  const checks = await p.locator('#detail-checks li').allInnerTexts();
  const detail = await p.locator('#detail').innerText();
  ok('the developer view says it is a local sample and does not claim a callback', detail.includes('SAMPLE_LOADED_LOCALLY') && checks.some(c => c.startsWith('not checked') && c.includes('no sender was called')), checks.find(c => c.includes('sender')));
  ok('no script error', errs.length === 0, errs.join(' | '));
  await b.close(); console.log(res.filter(x => !x).length + ' failed of ' + res.length); process.exit(res.every(Boolean) ? 0 : 1);
})().catch(e => { console.error(String(e).slice(0, 400)); process.exit(1); });
