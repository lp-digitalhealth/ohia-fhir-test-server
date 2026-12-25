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
  await page.click('#tab-received'); await page.waitForSelector('#list tr td');
  check('the page opens on the developer view', await page.locator('#role-view-developer').isVisible() && !(await page.locator('#role-view-practice').isVisible()));

  // ---- receiving practice
  await page.click('#role-practice');
  await page.waitForSelector('#inbox button.work-row');
  check('the practice view replaces the developer view', await page.locator('#role-view-practice').isVisible() && !(await page.locator('#role-view-developer').isVisible()));
  const inbox = await page.locator('#inbox').innerText();
  check('the referral request names the patient, the service, the tooth and who sent it',
    inbox.includes('Joe Castle') && inbox.includes('Root canal therapy') && inbox.includes('Tooth #4') && inbox.includes('Dr. Mary Parker'), inbox.slice(0, 300));
  await page.screenshot({ path: path.join(SHOTS, 'practice-inbox.png'), fullPage: true });

  await page.locator('#inbox button.work-row', { hasText: 'Joe Castle' }).first().click();
  await page.waitForFunction(() => { const i = [...document.querySelectorAll('#chart img')]; return i.length === 2 && i.every((x) => x.complete && x.naturalWidth > 0); }, null, { timeout: 20000 });
  const chart = await page.locator('#chart').evaluate((n) => n.textContent);
  check('the record opens on the Referral tab and the other tabs are hidden', await page.locator('#rec-panel-referral').isVisible() && !(await page.locator('#rec-panel-clinical').isVisible()));
  check('the tooth chart marks the referred tooth and only that one', (await page.locator('#chart svg.teeth g.tooth').count()) === 32 && (await page.locator('#chart g.tooth.referred').count()) === 1 && (await page.locator('#chart g.tooth.referred text').textContent()) === '4');
  check('the chart shows the patient, guardian and plan', chart.includes('Joe Castle') && chart.includes('Linda Castle') && chart.includes('DentaQuest') && chart.includes('TX-MCD-0038211'));
  check('the request shows what was asked for, the codes, the tooth, the reason and both dentists',
    chart.includes('D3320') && chart.includes('D2950') && chart.includes('D2740') && chart.includes('Tooth #4') && chart.includes('Periapical abscess without sinus') && chart.includes('Dr. Max Garcia'));
  check('the clinical information is separate and says where it came from', /Arrived electronically from Pediatric Dental Practice/.test(chart) && chart.includes('Nothing on this record was typed in at this practice.'));
  check('diagnoses, findings, procedures and reports are listed', chart.includes('Diagnoses3') && chart.includes('Findings2') && chart.includes('Completed at the referring practice3') && chart.includes('Imaging reports2'));
  check('the inline clinical note is shown as text', chart.includes('Limited oral evaluation (problem focused)'));
  check('the three asthma medicines are shown', chart.includes('Medications: 3') && chart.includes('Montelukast') && chart.includes('Albuterol'));
  await page.click('#rec-tab-images');
  check('both radiographs are decoded by the browser and named by what they are', (await page.locator('#chart img').count()) === 2 && (await page.locator('#rec-panel-images').innerText()).includes('D0270 Bitewing'));
  await page.locator('#chart button.thumb').first().click();
  check('a radiograph opens in the image viewer', await page.locator('#lightbox').isVisible() && /image\/png, \d+ bytes, sha-256 [0-9a-f]{64}/.test(await page.locator('#lightbox-meta').innerText()));
  await page.keyboard.press('ArrowRight');
  check('one key press moves one image (the listeners are attached once)', (await page.locator('#lightbox-count').innerText()) === '2 of 2', await page.locator('#lightbox-count').innerText());
  await page.keyboard.press('Escape');
  await page.screenshot({ path: path.join(SHOTS, 'practice-chart.png'), fullPage: true });

  // ---- the plan's own record, read live through Provider Access (UC07 interaction 2)
  await page.click('#rec-tab-plan');
  await page.waitForSelector('#rec-panel-plan .call-list li, #plan-record-load');
  if (await page.locator('#plan-record-load').count()) { await page.click('#plan-record-load'); }
  await page.waitForFunction(() => document.querySelector('#rec-panel-plan').textContent.includes('Claims history at the plan'), null, { timeout: 30000 });
  const planRec = await page.locator('#rec-panel-plan').evaluate((n) => n.textContent);
  check('the plan answers this practice: attribution, coverage and two earlier visits', planRec.includes('On this practice\u2019s list since') && planRec.includes('2900000185') && planRec.includes('Maximilian Garcia') && planRec.includes('D0274') && planRec.includes('D1110') && (await page.locator('#rec-panel-plan table.grid tr').count()) === 8);
  check('each requested procedure is checked against the history, and nothing is on tooth #4', planRec.includes('D3320') && planRec.includes('not in the plan\u2019s history') && planRec.includes('Earlier treatment on tooth #4') && planRec.includes('none on the plan\u2019s record'));
  check('no dollar amount is shown anywhere in the plan\'s record', !planRec.includes('$') && planRec.includes('No dollar amounts'));
  const planAsked = await page.locator('#rec-panel-plan ul.call-list li').allInnerTexts();
  check('the calls to the plan are listed, all 200, starting from the practice\'s own list', planAsked.length >= 6 && planAsked.every((c) => c.startsWith('200')) && planAsked[0].includes('/provider-access/fhir/Group?identifier='), planAsked.join(' | '));
  await page.screenshot({ path: path.join(SHOTS, 'practice-plan-record.png'), fullPage: true });

  // ---- across to the exchange and back
  await page.click('#rec-tab-referral');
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
  await page.locator('#payer-feed tr', { hasText: 'Joe Castle' }).getByRole('button', { name: 'Open' }).click();
  await page.waitForFunction(() => document.querySelector('#payer-detail').textContent.includes('D3320'));
  check('opening a notice shows the referral it is about and says no authorization or claim has arrived', (await page.locator('#payer-detail').innerText()).includes('No prior authorization request or claim has been received'));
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
  await page.waitForSelector('#inbox button.work-row');
  await page.locator('#inbox button.work-row', { hasText: MARKUP }).first().click();
  await page.waitForFunction((m) => document.querySelector('#chart').textContent.includes(m), SCRIPT);
  const bad = await page.locator('#chart').evaluate((n) => n.textContent);
  check('a hostile payload is shown as text in the chart', bad.includes(MARKUP) && bad.includes(SCRIPT));
  check('missing medications are not presented as "none taken"', bad.includes('Medications: not sent') && bad.includes('That is not the same as the patient taking none.'));
  check('no element was created from sender text', (await page.locator('#chart img, #chart script, #chart svg:not(.teeth), #chart svg.teeth *:not(g):not(title):not(polygon):not(rect):not(text):not(line), #inbox img, #payer-feed img, #payer-feed script').count()) === 0);
  check('nothing ran', (await page.evaluate(() => window.__pwned)) === undefined);
  check('no request left this server', foreign.length === 0, foreign.join(', '));
  check('no script error on the page', errors.filter((e) => !/Content Security Policy|Failed to load resource/.test(e)).length === 0, errors.join(' | '));
  await page.screenshot({ path: path.join(SHOTS, 'practice-hostile.png'), fullPage: true });

  // ---- UC03 replay: the physician's chart and the family's phone (needs the story loaded, or a reachable data host)
  await page.click('#role-physician');
  check('the replay bar shows and says it is not a live exchange', await page.locator('#story-bar').isVisible() && (await page.locator('#story-bar').innerText()).includes('not a live exchange'));
  await page.waitForSelector('#physician .blank, #phys-tab-referral');
  if (await page.locator('#story-load').isVisible()) { await page.click('#story-load'); }
  await page.waitForSelector('#phys-tab-referral', { timeout: 30000 });
  let phys = await page.locator('#physician').evaluate((n) => n.textContent);
  check('step 1: the referral is sent and no result has come back', phys.includes('Timothy Jones') && phys.includes('REF-2026-UC03-001') && phys.includes('No result yet') && !phys.includes('Aggressive periodontitis'));
  await page.click('#story-step-4');
  await page.waitForFunction(() => document.querySelector('#physician').textContent.includes('Aggressive periodontitis'));
  phys = await page.locator('#physician').evaluate((n) => n.textContent);
  check('step 4: the dentist\'s summary, new diagnosis, treatment and care plan are in the chart', phys.includes('Aggressive periodontitis, localized, slight, with bone loss') && phys.includes('D4341') && phys.includes('Six-month periodontal recall') && phys.includes('Referral closed'));
  const panel = (h) => page.locator('#phys-panel-result section').filter({ has: page.locator('h3', { hasText: h }) }).evaluate((n) => n.textContent);
  const did = await panel('Done at this visit'); const orders = await panel('Ordered, not done yet'); const care = await panel('care plan');
  check('step 4: the exam, X-rays and instructions are shown as done, scaling and root planing as ordered only', did.includes('D0150') && did.includes('D0272') && did.includes('D1330') && !did.includes('D4341') && orders.includes('D4341') && orders.includes('lower right, lower left'), did + ' | ' + orders);
  check('step 4: the care plan names the ordered treatment', care.includes('once the plan approves') && care.includes('ordered'), care);
  check('step 4: three procedures and one diagnosis came back', phys.includes('3 procedure(s), 1 new diagnosis'));
  check('step 4: the alert raised by the dentist is marked as new from dental, and the other summary is mentioned', phys.includes('New from dental: Active periodontal disease') && phys.includes('pediatric endocrinologist'));
  check('step 4: nothing runs off the side of the page', await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth));
  await page.screenshot({ path: path.join(SHOTS, 'physician.png'), fullPage: true });
  await page.click('#role-family');
  // ---- the family's phone for Joe Castle: read live from the plan's patient-access base (UC07 interaction 6)
  await page.waitForSelector('#family-plan .phone, #plan-load');
  if (await page.locator('#plan-load').count()) { await page.click('#plan-load'); }
  await page.waitForSelector('#family-plan .phone', { timeout: 30000 });
  check('for Joe the replay bar is hidden: this phone is live', !(await page.locator('#story-bar').isVisible()) && (await page.locator('#family-plan .family-side').evaluate((n) => n.textContent)).includes('Read live from the plan'));
  const plan = await page.locator('#family-plan .phone').evaluate((n) => n.textContent);
  check('the phone shows what is owed, both claims with their dentists, and the coverage', plan.includes('You owe') && plan.includes('$0.00') && plan.includes('Garcia') && plan.includes('Parker') && plan.includes('TX-MCD-0038211'), plan.slice(0, 200));
  check('the treatment claim shows its lines, the plan payment and the prior authorization number', plan.includes('D3320') && plan.includes('$1,530.00') && plan.includes('TX-DQ-PA-2026-061204') && plan.includes('DQ-EOB-2026-UC07-002'));
  const asked = await page.locator('#family-plan ul.call-list li').allInnerTexts();
  check('the calls the app made to the plan are listed and all answered 200', asked.length >= 5 && asked.every((c) => c.startsWith('200')) && asked.some((c) => c.includes('/patient-access/fhir/ExplanationOfBenefit?patient=')), asked.join(' | '));
  await page.screenshot({ path: path.join(SHOTS, 'family-plan.png'), fullPage: true });
  await page.click('#family-timothy');
  await page.waitForSelector('#family .phone');
  let fam = await page.locator('#family .phone').innerText();
  check('the family sees the visit complete and the care plan at step 4', fam.includes('Dental visit complete') && fam.includes('Six-month periodontal recall') && (await page.locator('#family ol.tracker li.on').count()) === 4);
  await page.click('#story-step-3');
  await page.waitForFunction(() => document.querySelector('#family').textContent.includes('Step 3'));
  fam = await page.locator('#family .phone').innerText();
  check('at the dental visit the phone shows nothing new, and the page says the family is not notified', !fam.includes('Dental visit complete') && !fam.toLowerCase().includes('periodontitis') && (await page.locator('#family .family-side').evaluate((n) => n.textContent)).includes('Nothing is sent to the family'));
  await page.screenshot({ path: path.join(SHOTS, 'family.png'), fullPage: true });

  // ---- forgetting the token empties the new views
  await page.click('#forget');
  check('"Forget token" empties the practice, plan, physician and family views', (await page.locator('#inbox').evaluate((n) => n.textContent)).trim() === '' && (await page.locator('#chart').evaluate((n) => n.textContent)).trim() === '' && (await page.locator('#payer-feed').evaluate((n) => n.textContent)).trim() === '' && (await page.locator('#physician').evaluate((n) => n.textContent)).trim() === '' && (await page.locator('#family').evaluate((n) => n.textContent)).trim() === '' && (await page.locator('#family-plan').evaluate((n) => n.textContent)).trim() === '');

  await browser.close();
  const failed = results.filter((r) => !r[1]).length;
  console.log('\n' + results.length + ' checks, ' + failed + ' failed');
  process.exit(failed ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
