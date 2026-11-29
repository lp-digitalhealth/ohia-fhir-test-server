// Browser check of the role views on /viewer/ (Playwright, Chromium): the receiving practice's referral requests
// and chart, the dental plan's referral notices, and the developer's checks and exchange log.
//
// Needs the facade running with a UC07 receipt and a UC04a receipt in it (run_uc07_receive_e2e.py, then
// run_uc04a_e2e.py), and env vars: FACADE (default http://localhost:8091), API_TOKEN, FACADE_DATA_DIR, SHOTS.
// It also writes a HOSTILE payload beside a receipt and checks that none of it runs in the new views.
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const FACADE = process.env.FACADE || 'http://localhost:8091';
const TOKEN = process.env.API_TOKEN;
const DATA = process.env.FACADE_DATA_DIR;
const SHOTS = process.env.SHOTS || '.';
if (!TOKEN || !DATA) { console.error('API_TOKEN and FACADE_DATA_DIR are required'); process.exit(2); }

const results = [];
function check(name, ok, detail) {
  results.push([name, ok]);
  console.log((ok ? 'PASS ' : 'FAIL ') + name + (detail !== undefined ? ' | ' + detail : ''));
}

const MARKUP = '<img src=x onerror="window.__pwned=1">';
const SCRIPT = '<script>window.__pwned=1</script>';
function writeHostile() {
  const id = crypto.randomUUID();
  const dir = path.join(DATA, 'received', id);
  fs.mkdirSync(dir, { recursive: true });
  const receipt = { id, receivedAt: '2020-01-01T00:00:00Z', referralId: 'HOSTILE-1', manifestId: null, accepted: true, hapiEntries: 5, sender: null,
    tokenEndpoint: null, authorizationDetailsType: null, stoppedBecause: null, steps: [], findings: [], objects: [], useCase: 'uc07', state: 'complete' };
  const ref = (r) => ({ reference: r, display: MARKUP });
  const payload = { resourceType: 'Bundle', type: 'transaction', entry: [
    { resource: { resourceType: 'Patient', id: 'p', name: [{ text: MARKUP }], birthDate: SCRIPT, gender: MARKUP } },
    { resource: { resourceType: 'ServiceRequest', id: 's', priority: MARKUP, code: { text: SCRIPT }, subject: { reference: 'Patient/p' }, requester: ref('Practitioner/x'),
      performer: [ref('javascript:window.__pwned=1')], reasonCode: [{ text: MARKUP }], bodySite: [{ text: SCRIPT }], authoredOn: MARKUP } },
    { resource: { resourceType: 'Condition', id: 'c', code: { text: MARKUP }, bodySite: 'not-an-array', clinicalStatus: 7, note: { text: SCRIPT } } },
    { resource: { resourceType: 'DocumentReference', id: 'd', type: { text: MARKUP }, content: [{ attachment: { contentType: 'text/plain', title: SCRIPT,
      data: Buffer.from(SCRIPT + MARKUP).toString('base64') } }] } },
    { resource: { resourceType: '__proto__', id: 'constructor' } },
    { resource: 'not-an-object' }, null
  ] };
  fs.writeFileSync(path.join(dir, 'receipt.json'), JSON.stringify(receipt));
  fs.writeFileSync(path.join(dir, 'payload.json'), JSON.stringify(payload));
  fs.writeFileSync(path.join(dir, 'notifications.json'), JSON.stringify([{ communicationId: MARKUP, status: SCRIPT, sent: MARKUP, sender: SCRIPT,
    recipient: MARKUP, patient: SCRIPT, text: MARKUP, referral: SCRIPT }]));
  return id;
}

(async () => {
  writeHostile();
  const browser = await chromium.launch();
  const context = await browser.newContext({ viewport: { width: 1100, height: 1000 } });
  const page = await context.newPage();
  const errors = [];
  const foreign = [];
  page.on('pageerror', (e) => errors.push(String(e)));
  page.on('console', (m) => { if (m.type() === 'error') { errors.push(m.text()); } });
  page.on('request', (q) => { if (!q.url().startsWith(FACADE) && !q.url().startsWith('blob:')) { foreign.push(q.url()); } });
  page.on('dialog', async (d) => { await d.dismiss(); });

  await page.goto(FACADE + '/viewer/');
  await page.fill('#token', TOKEN);
  await page.click('#load');
  await page.waitForSelector('#list tr td');
  check('the page opens on the developer view', await page.locator('#role-view-developer').isVisible() && !(await page.locator('#role-view-practice').isVisible()));

  // ---- receiving practice
  await page.click('#role-practice');
  await page.waitForSelector('#inbox button.inbox-item');
  check('the practice view replaces the developer view', await page.locator('#role-view-practice').isVisible() && !(await page.locator('#role-view-developer').isVisible()));
  const inbox = await page.locator('#inbox').innerText();
  check('the referral request names the patient, the service, the tooth and who sent it',
    inbox.includes('Joe Castle') && inbox.includes('Root canal therapy') && /tooth #4/i.test(inbox) && !/tooth #4[^\n]*Tooth #4/.test(inbox) && inbox.includes('Dr. Mary Parker'), inbox.slice(0, 300));
  await page.screenshot({ path: path.join(SHOTS, 'practice-inbox.png'), fullPage: true });

  await page.locator('#inbox button.inbox-item', { hasText: 'Joe Castle' }).first().click();
  await page.waitForFunction(() => { const i = [...document.querySelectorAll('#chart img')]; return i.length === 2 && i.every((x) => x.complete && x.naturalWidth > 0); }, null, { timeout: 20000 });
  const chart = await page.locator('#chart').innerText();
  check('the chart shows the patient, guardian and plan', chart.includes('Joe Castle') && chart.includes('Linda Castle') && chart.includes('DentaQuest') && chart.includes('TX-MCD-0038211'));
  check('the request shows what was asked for, the codes, the tooth, the reason and both dentists',
    chart.includes('D3320') && chart.includes('D2950') && chart.includes('D2740') && chart.includes('Tooth #4') && chart.includes('K02.53') && chart.includes('Dr. Max Garcia'));
  check('the clinical information is separate and says where it came from', chart.includes('Clinical information that came with it') && /Recorded by Pediatric Dental Practice/.test(chart), (chart.match(/Recorded by [^\n]+/) || [''])[0]);
  check('diagnoses, findings, procedures and reports are listed', chart.includes('Diagnoses (2)') && chart.includes('Findings (2)') && chart.includes('Already done at the referring practice (3)') && chart.includes('Imaging reports (2)'));
  check('the inline clinical note is shown as text', chart.includes('Limited oral evaluation (problem focused)'));
  check('missing medications are not presented as "none taken"', chart.includes('Medications (0)') && chart.includes('That is not the same as the patient taking none.'));
  check('both radiographs are decoded by the browser', (await page.locator('#chart img').count()) === 2);
  await page.locator('#chart button.thumb').first().click();
  check('a radiograph opens in the image viewer', await page.locator('#lightbox').isVisible() && /image\/png, \d+ bytes, sha-256 [0-9a-f]{64}/.test(await page.locator('#lightbox-meta').innerText()));
  await page.keyboard.press('ArrowRight');
  check('one key press moves one image (the listeners are attached once)', (await page.locator('#lightbox-count').innerText()) === '2 of 2', await page.locator('#lightbox-count').innerText());
  await page.keyboard.press('Escape');
  await page.screenshot({ path: path.join(SHOTS, 'practice-chart.png'), fullPage: true });

  // ---- across to the exchange and back
  await page.click('#chart-to-exchange');
  await page.waitForSelector('#detail-checks li .badge');
  check('"Show the exchange" opens the same referral in the developer view', await page.locator('#role-view-developer').isVisible() && (await page.locator('#detail').innerText()).includes('REF-2026-UC07-001'));
  await page.waitForFunction(() => document.querySelectorAll('#detail-checks li').length >= 8);
  const checks = await page.locator('#detail-checks li').allInnerTexts();
  check('the UC07 checks all pass, including the notice to the plan', checks.length === 8 && checks.every((c) => c.startsWith('pass')) && checks[7].includes('DentaQuest'), checks.join(' / '));
  await page.screenshot({ path: path.join(SHOTS, 'developer-checks.png'), fullPage: true });

  await page.click('#tab-log');
  await page.waitForSelector('#log-list tr td');
  const log = await page.locator('#log-list').innerText();
  check('the exchange log lists what came in, with a result', log.includes('In') && log.includes('REF-2026-UC07-001') && log.includes('stored'), log.slice(0, 200));
  await page.screenshot({ path: path.join(SHOTS, 'developer-log.png'), fullPage: true });

  // ---- a UC04a receipt has no notice-to-the-plan check
  await page.click('#tab-received');
  await page.selectOption('#filter-usecase', 'uc04a');
  await page.waitForFunction(() => [...document.querySelectorAll('#list tr td:nth-child(2)')].every((c) => c.textContent === 'UC04a') && document.querySelectorAll('#list tr td').length > 0);
  await page.locator('#list tr').nth(1).getByRole('button', { name: 'Open' }).click();
  await page.waitForFunction(() => document.querySelector('#detail').innerText.includes('REF-2026-UC04A-001') && document.querySelectorAll('#detail-checks li .badge').length >= 7);
  const uc04 = await page.locator('#detail-checks li').allInnerTexts();
  check('a UC04a referral is not checked for a notice to the plan', !uc04.some((c) => c.includes('dental plan')), uc04.length);

  // ---- dental plan
  await page.click('#role-payer');
  await page.waitForSelector('#payer-feed tr td');
  const feed = await page.locator('#payer-feed').innerText();
  check('the plan sees the notice: member, sender, plan, text and referral id',
    feed.includes('Joe Castle') && feed.includes('Dr. Mary Parker') && feed.includes('DentaQuest') && feed.includes('tooth #4') && feed.includes('REF-2026-UC07-001'));
  await page.screenshot({ path: path.join(SHOTS, 'payer-feed.png'), fullPage: true });
  await page.fill('#payer-referral', 'REF-2026-UC07-001');
  await page.click('#payer-find');
  await page.waitForFunction(() => { const t = document.querySelector('#payer-feed').innerText; return t.includes('REF-2026-UC07-001') && !t.includes('HOSTILE-1'); });
  check('it is found again by referral id', true);
  await page.fill('#payer-referral', 'REF-NOT-THERE');
  await page.click('#payer-find');
  await page.waitForFunction(() => document.querySelector('#payer-feed').innerText.includes('No notice was received for that referral id.'));
  check('an unknown referral id finds nothing and says so', true);
  await page.click('#payer-all');
  await page.waitForSelector('#payer-feed tr td');

  // ---- hostile content in every new view
  const feedAll = await page.locator('#payer-feed').innerText();
  check('hostile notice text is shown as text', feedAll.includes(MARKUP) && feedAll.includes(SCRIPT));
  await page.click('#role-practice');
  await page.waitForSelector('#inbox button.inbox-item');
  await page.locator('#inbox button.inbox-item', { hasText: MARKUP }).first().click();
  await page.waitForFunction((m) => document.querySelector('#chart').innerText.includes(m), SCRIPT);
  const bad = await page.locator('#chart').innerText();
  check('a hostile payload is shown as text in the chart', bad.includes(MARKUP) && bad.includes(SCRIPT));
  check('no element was created from sender text', (await page.locator('#chart img, #chart script, #chart svg, #inbox img, #payer-feed img, #payer-feed script').count()) === 0);
  check('nothing ran', (await page.evaluate(() => window.__pwned)) === undefined);
  check('no request left this server', foreign.length === 0, foreign.join(', '));
  check('no script error on the page', errors.filter((e) => !/Content Security Policy|Failed to load resource/.test(e)).length === 0, errors.join(' | '));
  await page.screenshot({ path: path.join(SHOTS, 'practice-hostile.png'), fullPage: true });

  // ---- forgetting the token empties the new views
  await page.click('#forget');
  check('"Forget token" empties the practice and plan views', (await page.locator('#inbox').innerText()).trim() === '' && !(await page.locator('#chart-card').isVisible()) && (await page.locator('#payer-feed').innerText()).trim() === '');

  await browser.close();
  const failed = results.filter((r) => !r[1]).length;
  console.log('\n' + results.length + ' checks, ' + failed + ' failed');
  process.exit(failed ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
