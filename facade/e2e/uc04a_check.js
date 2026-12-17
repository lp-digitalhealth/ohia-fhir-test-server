// Browser check of UC04a (teledentistry referral with two intraoral photos) on the role workspaces (Playwright, Chromium):
// the receiving practice's record, the referring practice's outgoing referral (troubleshoot and send), and the tests.
// Start from an EMPTY data folder. Env: FACADE (default http://localhost:8091), API_TOKEN. Argument: a screenshot folder.
const { chromium } = require('playwright');
const FACADE = process.env.FACADE || 'http://localhost:8091';
const TOKEN = process.env.API_TOKEN;
if (!TOKEN) { console.error('API_TOKEN is required'); process.exit(2); }
(async () => {
  const out = process.argv[2] || '.'; const res = [];
  const ok = (n, c, d) => { res.push(c); console.log((c ? 'PASS ' : 'FAIL ') + n + (d ? ' | ' + d : '')); };
  const flat = async (sel) => (await p.locator(sel).innerText()).replace(/\n/g, ' | ');
  const b = await chromium.launch();
  const p = await (await b.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 2 })).newPage();
  const errs = []; p.on('pageerror', e => errs.push(String(e))); p.on('console', m => { if (m.type() === 'error') errs.push(m.text()); });
  p.on('dialog', d => d.accept());
  await p.goto(FACADE + '/viewer/');
  await p.fill('#token', TOKEN); await p.click('#load'); await p.waitForTimeout(500);

  // ---- receiving practice
  await p.click('#role-practice'); await p.click('#sample-uc04a');
  await p.waitForFunction(() => document.querySelectorAll('#chart .patient-name').length === 1, null, { timeout: 60000 });
  const head = await flat('#chart .patient');
  ok('the referral opens as Sarah Okonkwo with who referred her', (await p.locator('#chart .patient-name').innerText()) === 'Sarah Okonkwo', head.slice(0, 300));
  ok('the worklist row names the service asked for', !(await flat('#inbox')).includes('No service named'), (await flat('#inbox')).slice(0, 300));
  const referral = await flat('#rec-panel-referral');
  ok('the Referral tab says what is asked for and why', referral.length > 80 && !referral.includes('No procedure was named'), referral.slice(0, 400));
  await p.click('#rec-tab-images');
  await p.waitForFunction(() => { const i = [...document.querySelectorAll('#rec-panel-images img')]; return i.length === 2 && i.every(x => x.complete && x.naturalWidth > 0); }, null, { timeout: 30000 }).catch(() => {});
  ok('both intraoral photos are shown', (await p.locator('#rec-panel-images img').count()) === 2, await flat('#rec-panel-images'));
  ok('a UC04a record has no UC07-only tabs', (await p.locator('#rec-tab-desk').count()) === 0 && (await p.locator('#rec-tab-billing').count()) === 0);
  await p.click('#rec-tab-plan'); await p.waitForFunction(() => document.querySelector('#rec-panel-plan').textContent.includes('Not asked'));
  const plan = await flat('#rec-panel-plan');
  ok('the Plan\'s record tab says this server does not play her plan, and asks nothing', plan.includes('Aetna Dental') && plan.includes('no question was sent') && !plan.includes('/provider-access/'), plan.slice(0, 300));
  await p.click('#rec-tab-auth'); await p.waitForFunction(() => document.querySelector('#rec-panel-auth').textContent.includes('Not asked'));
  const auth = await flat('#rec-panel-auth');
  ok('the Authorization tab does the same, and does not show an answer her plan never gave', auth.includes('Aetna Dental') && !auth.includes('The plan answered') && !auth.includes('/cds-services'), auth.slice(0, 300));
  await p.screenshot({ path: out + '/uc04a-practice.png', fullPage: true });

  // ---- referring practice
  await p.click('#role-referring');
  await p.waitForFunction(() => document.querySelectorAll('#outbox .work-row[data-out]').length === 3);
  await p.click('#outbox .work-row[data-out="uc04a"]');
  await p.waitForFunction(() => document.querySelectorAll('#out .patient-name').length === 1, null, { timeout: 60000 });
  ok('the outgoing UC04a referral opens for review', (await p.locator('#out .patient-name').innerText()) === 'Sarah Okonkwo', (await flat('#out')).slice(0, 500));
  await p.waitForFunction(() => { const i = [...document.querySelectorAll('#out img')]; return i.length === 2 && i.every(x => x.complete && x.naturalWidth > 0); }, null, { timeout: 30000 }).catch(() => {});
  ok('its two photos are shown', (await p.locator('#out img').count()) === 2);
  await p.click('#out-mode-check'); await p.click('#out-check'); await p.waitForSelector('#out-result .out-headline');
  ok('troubleshooting finds no problem', (await p.locator('#out-result .result-fail').count()) === 0, await p.locator('#out-result .out-headline').innerText());
  await p.click('#out-mode-send'); await p.click('#out-go'); await p.waitForSelector('#out-open-practice', { timeout: 60000 });
  ok('it can be sent to this server\'s receiving practice', (await flat('#out-result')).includes('Delivered to this server'));
  await p.screenshot({ path: out + '/uc04a-referring.png', fullPage: true });

  // ---- developer tests
  await p.click('#out-open-tests');
  await p.waitForFunction(() => document.querySelectorAll('#suite-main details.test').length >= 14);
  await p.waitForFunction(() => { const o = document.querySelector('#suite-run option'); return o && o.textContent.includes('UC04a'); }, null, { timeout: 20000 }).catch(() => {}); // the run list fills a moment after the tests open
  ok('the receiving tests judge a UC04a referral with no failure', (await p.locator('#suite-main .result-fail').count()) === 0 && (await p.locator('#suite-run option').first().textContent()).includes('UC04a'),
    (await p.locator('#suite-main .result-fail').count()) + ' failing: ' + (await p.locator('#suite-main details.test-fail summary').allInnerTexts()).join(' ; ').replace(/\n/g, ' '));
  ok('no script errors', errs.length === 0, errs.join(' ; '));
  await b.close();
  console.log(res.filter(Boolean).length + ' of ' + res.length + ' checks passed');
  process.exit(res.every(Boolean) ? 0 : 1);
})().catch(e => { console.error(e); process.exit(1); });
