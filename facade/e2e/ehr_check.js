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
  await p.waitForSelector('#ehr-list .work-row', { timeout: 90000 });     // the server fetches the records from GitHub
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
  ok('the bridge\'s notes have a heading, and its address stands in the technical details only', (await p.locator('#ehr-messages .ehr-notes li').count()) >= 1
    && /notes from the bridge/i.test(sent) && !/https?:/.test(sent) && (await p.locator('#ehr-messages .ehr-tech').first().textContent()).includes('Message number '), sent);
  await p.locator('#ehr-list .work-row').first().focus();
  await p.keyboard.press('Shift+Tab'); await p.keyboard.press('Tab');
  ok('the keyboard frame stands inside the row, where the list does not cut it off', await p.evaluate(() => {
    const s = getComputedStyle(document.activeElement);
    return document.activeElement.matches('#ehr-list .work-row') && parseFloat(s.outlineWidth) > 0 && parseFloat(s.outlineOffset) + parseFloat(s.outlineWidth) <= 0;
  }));
  ok('no line of the worklist runs out of its pane', await p.evaluate(() => {
    const pane = document.querySelector('#ehr-list').closest('.worklist').getBoundingClientRect();
    document.querySelector('#ehr-list .work-from').textContent = 'To Dr. A Very Long Name, DDS, Pediatric Dentistry at a Practice with a Very Long Name';
    return [...document.querySelectorAll('#ehr-list .work-row span')].every(e => e.getBoundingClientRect().right <= pane.right);
  }));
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

  // A bridge that stores on a FHIR server names a Task, and no file.
  await p.route('**/messages', async r => { const got = await r.fetch(); const all = await got.json(); all.forEach(m => { delete m.answer.file; m.answer.task_id = 'Task/77'; }); r.fulfill({ response: got, json: all }); });
  await p.click('#ehr-list .work-row');
  await p.waitForFunction(() => /stored the referral on its FHIR server: Task\/77/.test(document.querySelector('#ehr-messages')?.textContent));
  ok('a bridge with a FHIR server: the page names the Task', true);
  await p.unroute('**/messages');
  await p.click('#ehr-list .work-row');
  await p.waitForFunction(() => /REF-2027-008\.json/.test(document.querySelector('#ehr-messages')?.textContent));

  // The bridge has the order, and its answer does not arrive: the page asks before the next push.
  const noErrors = errs.length;
  await p.click('#ehr-push');
  await p.waitForSelector('#ehr-push-again');
  await p.route('**/messages', async r => { const got = await r.fetch(); const all = await got.json(); r.fulfill({ response: got, json: all.slice(0, 1) }); });
  await p.route('**/push', async r => { await r.fetch(); r.fulfill({ status: 504, body: '' }); });
  const again = p.waitForResponse(r => r.url().endsWith('/messages'));
  await p.click('#ehr-push-again');
  await p.waitForSelector('#ehr-result .message.error');
  await (await again).finished();
  await p.click('#ehr-push');
  await p.waitForSelector('#ehr-again');
  ok('a push whose answer was lost asks as well', true);
  await p.unroute('**/push'); await p.unroute('**/messages');
  for (const [status, asks] of [[504, true], [422, false]]) {
    await p.route('**/messages', async r => { const got = await r.fetch(); const one = (await got.json())[0]; r.fulfill({ response: got, json: [{ ...one, outcome: 'rejected-by-target', http_status: status }] }); });
    await p.route('**/push', r => r.fulfill({ status: 422, contentType: 'application/json', body: '{}' }));
    const loaded = p.waitForResponse(r => r.url().endsWith('/messages'));
    await p.click('#ehr-list .work-row');
    await (await loaded).finished();
    await p.waitForSelector('#ehr-messages .out-status[data-outcome="rejected-by-target"]');
    await p.click('#ehr-push');
    await p.waitForSelector(asks ? '#ehr-again' : '#ehr-result .message.error');
    ok(asks ? 'an answer of 504 may come after the bridge has the order: the page asks' : 'an order that the bridge refused is pushed without a question', (await p.locator('#ehr-again').count()) === (asks ? 1 : 0));
    await p.unroute('**/push'); await p.unroute('**/messages');
  }
  errs.splice(noErrors, errs.length, ...errs.slice(noErrors).filter(e => !/50\d|422/.test(e)));   // the browser logs the answers made here
  await p.click('#ehr-list .work-row');

  await p.setViewportSize({ width: 390, height: 800 });
  ok('it fits a phone', await p.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1));
  await p.click('#forget');
  ok('"Forget token" empties the workspace', (await p.locator('#ehr-list').innerText()).trim() === '' && !(await p.locator('#ehr-card').isVisible()) && !(await p.locator('body').innerText()).includes('Brooks'));
  ok('no script errors', errs.length === 0, errs.join(' ; '));
  await b.close();
  console.log(res.filter(Boolean).length + ' of ' + res.length + ' checks passed');
  process.exit(res.every(Boolean) ? 0 : 1);
})().catch(e => { console.error(e); process.exit(1); });
