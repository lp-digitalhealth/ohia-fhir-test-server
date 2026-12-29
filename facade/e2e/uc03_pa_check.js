// Browser check of UC03 interaction 3 (Playwright, Chromium): the dental practice asks the Connecticut stand-in plan whether
// scaling and root planing needs authorization, and the plan's side shows the request taken in by one party and
// decided by another. Start from an EMPTY data folder. Env: FACADE (default http://localhost:8091), API_TOKEN.
const { chromium } = require('playwright');
const FACADE = process.env.FACADE || 'http://localhost:8091';
const TOKEN = process.env.API_TOKEN;
if (!TOKEN) { console.error('API_TOKEN is required'); process.exit(2); }
(async () => {
  const out = process.argv[2] || '.'; const res = [];
  const ok = (n, c, d) => { res.push(c); console.log((c ? 'PASS ' : 'FAIL ') + n + (d ? ' | ' + d : '')); };
  const b = await chromium.launch();
  const p = await (await b.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 2 })).newPage();
  const flat = async (sel) => (await p.locator(sel).innerText()).replace(/\n/g, ' | ');
  const errs = []; p.on('pageerror', e => errs.push(String(e))); p.on('console', m => { if (m.type() === 'error') errs.push(m.text()); });
  await p.goto(FACADE + '/viewer/');
  await p.fill('#token', TOKEN); await p.click('#load'); await p.waitForTimeout(500);
  await p.click('#role-practice'); await p.click('#sample-uc03');
  await p.waitForFunction(() => document.querySelectorAll('#chart .patient-name').length === 1, null, { timeout: 60000 });
  await p.click('#rec-tab-auth');
  await p.waitForSelector('#auth-hops', { timeout: 30000 }).catch(() => {});
  const auth = await flat('#rec-panel-auth');
  ok('the practice asks the Connecticut stand-in about the treatment ordered at the visit, and it answers that D4341 needs authorization',
    auth.includes('authorization is required') && auth.includes('D4341') && auth.includes('/cds-services/ctdhp-d4341-pa-check') && !auth.includes('DentaQuest'), auth.slice(0, 500));
  ok('the plan\'s diagnosis question is answered from the dentist\'s order, not the referral', auth.includes('Aggressive periodontitis') && !auth.includes('K05.00'));
  ok('it shows the two parties that handle a request, with nothing submitted yet', (await p.locator('#auth-hops .step').count()) === 2
    && (await flat('#auth-hops')).includes('BeneCare') && (await flat('#auth-hops')).includes('Gainwell') && (await flat('#auth-hops')).includes('No request submitted yet'));
  ok('the plan\'s documentation questions are listed', auth.includes('Scaling & Root Planing') && auth.includes('/payer/fhir/Questionnaire/$questionnaire-package'), auth.slice(auth.indexOf('HUSKY B / CTDHP'), auth.indexOf('HUSKY B / CTDHP') + 500));
  await p.click('#rec-tab-plan'); await p.waitForFunction(() => document.querySelector('#rec-panel-plan').textContent.includes('Not asked'));
  ok('reading the plan\'s own record of the patient is still DentaQuest only, and says so', (await flat('#rec-panel-plan')).includes('no question was sent'));

  await p.click('#role-payer'); await p.click('#pa-sample-ct');
  await p.waitForFunction(() => document.querySelector('#pa-detail').textContent.includes('CT-HUSKYB-PA-2026-00318'), null, { timeout: 60000 });
  const plan = await flat('#pa-detail');
  ok('the plan\'s side shows the request assigned by BeneCare and approved by Gainwell, with the published number',
    plan.includes('Timothy') && plan.includes('D4341') && plan.includes('BeneCare') && plan.includes('Gainwell') && plan.includes('BC-ASSIGN-') && plan.includes('separate addresses'), plan.slice(0, 400));
  const dx = await p.locator('#pa-detail section').filter({ has: p.locator('h3', { hasText: 'Diagnoses' }) }).innerText();
  ok('the plan sees the diagnosis as text, with no code', dx.includes('Aggressive periodontitis, localized, slight') && !/K05/.test(dx), dx);
  // the page fetches the images after it shows the request; if they never come, the check below fails
  await p.waitForFunction(() => document.querySelectorAll('#pa-detail img').length >= 2, null, { timeout: 30000 }).catch(() => {});
  ok('both bitewings are on file with the plan', !plan.includes('not received') && (await p.locator('#pa-detail img').count()) === 2);
  ok('each line shows its area of the mouth', plan.includes('Lower right quadrant') && plan.includes('Lower left quadrant'));
  await p.screenshot({ path: out + '/uc03-pa-plan.png', fullPage: true });

  await p.click('#role-practice'); await p.waitForSelector('#inbox .work-row'); await p.click('#inbox .work-row');
  await p.waitForSelector('#rec-tab-auth'); await p.click('#rec-tab-auth');
  await p.waitForFunction(() => (document.querySelector('#auth-hops') || {}).textContent && document.querySelector('#auth-hops').textContent.includes('CT-HUSKYB-PA-2026-00318'), null, { timeout: 30000 }).catch(() => {});
  ok('back at the practice, the request shows as assigned, then approved', (await flat('#auth-hops')).includes('Authorization CT-HUSKYB-PA-2026-00318') && (await flat('#auth-hops')).includes('BC-ASSIGN-') && (await flat('#auth-hops')).includes('Approved by Gainwell') && (await p.locator('#auth-hops .mark-pass').count()) === 2, await flat('#auth-hops'));
  await p.screenshot({ path: out + '/uc03-pa-practice.png', fullPage: true });
  ok('no script errors', errs.length === 0, errs.join(' ; '));
  await b.close();
  console.log(res.filter(Boolean).length + ' of ' + res.length + ' checks passed');
  process.exit(res.every(Boolean) ? 0 : 1);
})().catch(e => { console.error(e); process.exit(1); });
