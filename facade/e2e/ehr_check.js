// Browser check of the medical practice's workspace (Playwright, Chromium). Started by ehr_e2e.sh, which sets up an empty
// database, the facade and the real bridge. Env: FACADE, API_TOKEN. Argument: a folder for screenshots.
const { chromium } = require('playwright');
const { FACADE, API_TOKEN } = process.env;
(async () => {
  const out = process.argv[2] || '.'; const res = [];
  const ok = (n, c, d) => { res.push(c); console.log((c ? 'PASS ' : 'FAIL ') + n + (d && !c ? ' | ' + d : '')); };
  const b = await chromium.launch();
  const p = await (await b.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 2 })).newPage();
  p.setDefaultTimeout(15000);
  const errs = []; p.on('pageerror', e => errs.push(String(e))); p.on('console', m => { if (m.type() === 'error') errs.push(m.text()); });
  await p.goto(FACADE + '/viewer/');
  await p.fill('#token', API_TOKEN); await p.click('#load');
  await p.click('#role-ehr');
  await p.click('#ehr-load');
  await p.waitForSelector('#ehr-list .work-row');
  ok('the records load from the page, and the worklist shows the order as not pushed', (await p.locator('#ehr-list').innerText()).includes('Angela Brooks') && (await p.locator('#ehr-list').innerText()).toLowerCase().includes('not pushed yet'));
  await p.click('#ehr-list .work-row');
  await p.waitForSelector('#ehr-push');
  const record = await p.locator('#ehr-card').innerText();
  ok('the record shows what the message is built from', ['Brooks, Angela', 'KHC-0061142', 'REF-2027-008', 'Helen Voss', 'Samuel Okafor', 'No known drug allergies'].every(w => record.includes(w)), record.slice(0, 600));
  ok('the order states a date, and no priority', record.toLowerCase().includes('to be seen by') && record.includes('2027') && !/priority|urgent/i.test(record), record.slice(0, 600));
  ok('the page says that the push is not 360X', record.includes('this push step is not 360X'));

  await p.click('#ehr-preview');
  await p.waitForSelector('#ehr-result pre.raw');
  ok('the preview shows the order and the document', (await p.locator('#ehr-result pre.raw').first().textContent()).startsWith('MSH|') && (await p.locator('#ehr-result pre.raw').nth(1).textContent()).includes('<ClinicalDocument'));
  ok('and nothing was sent', (await p.locator('#ehr-messages').innerText()).includes('Nothing was sent'));
  await p.screenshot({ path: out + '/ehr-preview.png', fullPage: true });

  await p.click('#ehr-push');
  await p.waitForSelector('#ehr-messages .out-status');
  const sent = await p.locator('#ehr-messages').innerText();
  ok('the push is received, and the bridge names its FHIR file', (await p.locator('#ehr-messages .out-status').getAttribute('data-outcome')) === 'delivered' && sent.includes('REF-2027-008.json'), sent);
  await p.waitForFunction(() => document.querySelector('#ehr-list').textContent.includes('Received by the bridge'));
  ok('the worklist shows it', true);
  await p.screenshot({ path: out + '/ehr-pushed.png', fullPage: true });
  // The same order a second time: the page asks first.
  await p.click('#ehr-push');
  await p.waitForSelector('#ehr-again');
  await p.locator('#ehr-again').screenshot({ path: out + '/ehr-again.png' });
  ok('a second push asks first, and says when the bridge received it', /already received this order/.test(await p.locator('#ehr-again').innerText()));
  await p.click('#ehr-push-not');
  ok('"Do not push" sends nothing', !(await p.locator('#ehr-again').count()) && (await p.locator('#ehr-messages .out-status').count()) === 1);
  await p.click('#ehr-push');
  await p.click('#ehr-push-again');
  await p.waitForFunction(() => document.querySelectorAll('#ehr-messages .out-status').length === 2);
  ok('"Push again" pushes it once more', (await p.locator('#ehr-messages .out-status').first().getAttribute('data-outcome')) === 'delivered', await p.locator('#ehr-messages').innerText());

  await p.setViewportSize({ width: 390, height: 800 });
  ok('it fits a phone', await p.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1));
  await p.click('#forget');
  ok('"Forget token" empties the workspace', (await p.locator('#ehr-list').innerText()).trim() === '' && !(await p.locator('#ehr-card').isVisible()) && !(await p.locator('body').innerText()).includes('Brooks'));
  ok('no script errors', errs.length === 0, errs.join(' ; '));
  await b.close();
  console.log(res.filter(Boolean).length + ' of ' + res.length + ' checks passed');
  process.exit(res.every(Boolean) ? 0 : 1);
})().catch(e => { console.error(e); process.exit(1); });
