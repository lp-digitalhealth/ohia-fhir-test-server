// Browser check of the developer's Tests screen (Playwright, Chromium): both suites, the rail of groups, the report and
// the CSV export. Start from an EMPTY data folder, with a registry that lists a tester `tester-ui` allowed to be sent to
// http://127.0.0.1:9300/fhir, and something on that port that answers a POST with 200 (see README).
// Env: FACADE (default http://localhost:8091), API_TOKEN. Argument: a folder for screenshots and the downloaded CSV.
const { chromium } = require('playwright');
const fs = require('fs');
const FACADE = process.env.FACADE || 'http://localhost:8091';
const TOKEN = process.env.API_TOKEN;
if (!TOKEN) { console.error('API_TOKEN is required'); process.exit(2); }
(async () => {
  const out = process.argv[2] || '.'; const res = [];
  const ok = (n, c, d) => { res.push(c); console.log((c ? 'PASS ' : 'FAIL ') + n + (d ? ' | ' + d : '')); };
  const b = await chromium.launch();
  const p = await (await b.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 2, acceptDownloads: true })).newPage();
  const errs = []; p.on('pageerror', e => errs.push(String(e))); p.on('console', m => { if (m.type() === 'error') errs.push(m.text()); });
  p.on('dialog', d => d.accept());
  await p.goto(FACADE + '/viewer/');
  await p.fill('#token', TOKEN); await p.click('#load');
  await p.waitForFunction(() => document.querySelectorAll('#suite-main details.test').length >= 14);
  ok('an empty server lists the receiving tests as not run and says how to start',
    (await p.locator('#suite-main .result-none').count()) >= 14 && (await p.locator('#suite-main .suite-empty').innerText()).includes('/ode/receive/uc07')
    && await p.locator('#suite-csv').isDisabled());

  await p.click('#role-practice'); await p.click('#sample-uc07');
  await p.waitForFunction(() => document.querySelectorAll('#chart .patient-name').length === 1, null, { timeout: 60000 });
  await p.click('#role-developer');
  await p.waitForFunction(() => document.querySelectorAll('#suite-main .result-pass').length >= 8);
  await p.click('#suite-run-all');
  await p.waitForFunction(() => document.querySelector('#suite-status').textContent.startsWith('Ran at'));
  ok('a received referral is a test session and its tests have results', (await p.locator('#suite-run option').count()) === 1
    && (await p.locator('#suite-main .result-fail').count()) === 0 && (await p.locator('#suite-status').textContent()).includes('pass'));
  ok('the rail shows each group with its count', (await p.locator('#suite-rail .rail-item').count()) === 6
    && (await p.locator('#suite-rail .rail-item').nth(1).textContent()).includes('5/5'));
  await p.locator('#suite-main details.test').first().locator('summary').click();
  ok('opening a test shows what it checked', (await p.locator('#suite-main details.test').first().locator('.test-body').innerText()).includes('41 entries stored'));
  await p.screenshot({ path: out + '/suite-receiving.png', fullPage: true });
  await p.locator('#suite-rail .rail-item').nth(4).click();
  ok('choosing a group shows only that group', (await p.locator('#suite-main .tgroup').count()) === 1 && (await p.locator('#suite-main').innerText()).includes('RCV-4.1'));
  await p.locator('#suite-rail .rail-item').last().click();
  const report = await p.locator('#suite-main').innerText();
  ok('the report lists every test and what else was recorded', (await p.locator('#suite-main table.report tr').count()) === 16 && report.includes('SAMPLE_LOADED_LOCALLY') && report.includes('REF-2026-UC07-001'));
  await p.screenshot({ path: out + '/suite-report.png', fullPage: true });
  const [one] = await Promise.all([p.waitForEvent('download'), p.click('#suite-csv')]);
  await one.saveAs(out + '/suite-one.csv');
  const csv = fs.readFileSync(out + '/suite-one.csv', 'utf8').split('\r\n').filter(Boolean);
  ok('the session exports as CSV with one row per test', one.suggestedFilename().endsWith('.csv') && csv.length === 16 && csv[0].includes('"Test id"') && csv[1].includes('"RCV-1.1"') && csv[1].includes('"Pass"'));
  await p.click('#suite-open'); await p.waitForSelector('#detail-card:not([hidden])');
  ok('"Open the exchange" goes to the receipt', !(await p.locator('#view-received').isHidden()));

  await p.click('#tab-tests'); await p.click('#suite-sending');
  await p.waitForFunction(() => document.querySelectorAll('#suite-main details.test').length === 6);
  ok('the sending suite lists its tests and offers a new send', (await p.locator('#suite-main .suite-empty').innerText()).includes('New send') && await p.locator('#suite-new').isVisible());
  await p.click('#suite-new'); await p.waitForFunction(() => document.querySelectorAll('#send-client option').length > 0);
  await p.selectOption('#send-usecase', 'uc07');
  await p.waitForFunction(() => document.querySelector('#seed-status').textContent.trim() !== '');
  if (!(await p.locator('#seed-status').textContent()).includes('loaded') || (await p.locator('#seed-status').textContent()).includes('not')) {
    await p.click('#seed-button'); await p.waitForTimeout(5000);
  }
  await p.click('#send-button'); await p.waitForSelector('#send-result button', { timeout: 30000 });
  await p.click('#send-result button');
  await p.waitForFunction(() => document.querySelectorAll('#suite-main .result-pass').length === 3);
  ok('a send becomes a session: delivery passes and the image pull is waiting',
    (await p.locator('#suite-main .result-wait').count()) === 2 && (await p.locator('#suite-main .result-fail').count()) === 0
    && (await p.locator('#suite-run option').first().textContent()).includes('tester-ui'));
  await p.screenshot({ path: out + '/suite-sending.png', fullPage: true });
  const [all] = await Promise.all([p.waitForEvent('download'), p.click('#suite-csv-all')]);
  await all.saveAs(out + '/suite-all.csv');
  ok('every session of the suite exports as one CSV', fs.readFileSync(out + '/suite-all.csv', 'utf8').includes('"SND-2.3"'));
  await p.click('#forget');
  ok('"Forget token" empties the test screen', (await p.locator('#suite-main').innerText()).trim() === '' && (await p.locator('#suite-run option').count()) === 0);
  ok('no script errors', errs.length === 0, errs.join(' ; '));
  await b.close();
  console.log(res.filter(Boolean).length + ' of ' + res.length + ' checks passed');
  process.exit(res.every(Boolean) ? 0 : 1);
})().catch(e => { console.error(e); process.exit(1); });
