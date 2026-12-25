// Browser check of the HIE seat (Playwright, Chromium): the UC03 sample referral is sent through this server's HIE seat
// to its own dental receiver, and the receiving practice sees a medical-to-dental referral with its route.
// Start from an EMPTY data folder. Env: FACADE (default http://localhost:8091), API_TOKEN. Argument: a screenshot folder.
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
  await p.fill('#token', TOKEN); await p.click('#load'); await p.waitForTimeout(500);
  await p.click('#role-practice'); await p.click('#sample-uc03');
  await p.waitForFunction(() => document.querySelectorAll('#chart .patient-name').length === 1, null, { timeout: 60000 });
  await p.waitForSelector('#chart .route-strip:not([hidden])');
  const chart = await p.locator('#chart').innerText();
  ok('the referral arrives as Timothy Jones from the pediatrician', (await p.locator('#chart .patient-name').innerText()) === 'Timothy Jones' && chart.includes('Smith'));
  const strip = await p.locator('#chart .route-strip').innerText();
  ok('the record shows the route through the HIE', strip.includes('Northeast Medical Group') && strip.includes('Connie') && strip.includes('Cornell Scott-Hill') && strip.includes('Passed on unchanged: 44 records'), strip.replace(/\n/g, ' '));
  ok('the medical alerts a dentist needs are at the top', (await p.locator('#chart .alerts').innerText()).length > 20, (await p.locator('#chart .alerts').innerText()).replace(/\n/g, ' '));
  ok('a UC03 record has no front desk or billing tabs (those are UC07\'s)', (await p.locator('#rec-tab-desk').count()) === 0);
  await p.screenshot({ path: out + '/hie-practice.png', fullPage: true });
  await p.click('#role-developer'); await p.click('#tab-tests');
  await p.waitForFunction(() => document.querySelector('#suite-rail').textContent.includes('RCV-6'));
  const rail = await p.locator('#suite-rail').innerText();
  ok('the developer\'s tests judge it, with a Through the HIE group and no failures', rail.includes('Through the HIE') && (await p.locator('#suite-main .result-fail').count()) === 0
    && (await p.locator('#suite-run option').first().textContent()).includes('UC03'));

  // ---- this server as the UC03 sender (needs a registered tester `tester-ui` answering POSTs on 127.0.0.1:9300, see README)
  p.on('dialog', d => d.accept());
  await p.click('#role-referring');
  await p.waitForFunction(() => document.querySelectorAll('#outbox .work-row[data-out]').length === 3);
  await p.click('#outbox .work-row[data-out="uc03"]');
  await p.waitForFunction(() => document.querySelectorAll('#out .patient-name').length === 1);
  ok('the pediatrician\'s outgoing referral opens, with a choice of exchange and receiver', (await p.locator('#out .patient-name').innerText()) === 'Timothy Jones'
    && (await p.locator('#out-via option').count()) === 2 && (await p.locator('#out-to').isVisible()) && (await p.locator('#out').innerText()).includes('health information exchange'));
  await p.click('#out-mode-check'); await p.click('#out-check'); await p.waitForSelector('#out-result .out-headline');
  ok('troubleshooting says the image checks do not apply and finds no problem', (await p.locator('#out-result .out-headline').innerText()).includes('do not apply')
    && (await p.locator('#out-result .result-fail').count()) === 0);
  await p.click('#out-mode-send'); await p.click('#out-go'); await p.waitForSelector('#out-open-practice', { timeout: 60000 });
  ok('sent through this server\'s HIE seat to its own dental receiver', (await p.locator('#out-result').innerText()).includes('Delivered through Connie to this server'));
  await p.selectOption('#out-to', 'tester-ui'); await p.click('#out-go');
  await p.waitForFunction(() => document.querySelector('#out-result').textContent.includes('Delivered through Connie to tester-ui'), null, { timeout: 30000 });
  ok('sent through this server\'s HIE seat to a partner\'s receiver', (await p.locator('#out-open-practice').count()) === 0);
  await p.screenshot({ path: out + '/hie-send-partner-receiver.png', fullPage: true });
  await p.selectOption('#out-via', 'tester-ui');
  ok('choosing a partner\'s exchange hides the receiver choice', await p.locator('#out-to').isHidden());
  await p.click('#out-go');
  await p.waitForFunction(() => document.querySelector('#out-result').textContent.includes('Handed to tester-ui'), null, { timeout: 30000 });
  ok('sent to a partner\'s exchange, which decides the rest', (await p.locator('#out-result').innerText()).includes('their exchange\u2019s to do'));
  await p.click('#out-open-tests'); await p.waitForFunction(() => document.querySelectorAll('#suite-main details.test').length === 6);
  ok('the sending tests show delivery passed and nothing to collect', (await p.locator('#suite-main .result-fail').count()) === 0 && (await p.locator('#suite-main .result-wait').count()) === 0);

  // ---- records ahead of the visit, and one visit's two summaries
  await p.click('#role-referring'); await p.waitForSelector('#outbox .work-row[data-out="uc03"]');
  // the referral is still open from before: choose the message on the form that is there (re-opening redraws it)
  await p.selectOption('#out-via', ''); await p.selectOption('#out-step', '2'); await p.click('#out-go');
  await p.waitForFunction(() => document.querySelector('#out-result').textContent.includes('Delivered through Connie to this server'), null, { timeout: 60000 });
  await p.click('#role-practice');
  const labelled = await p.waitForFunction(() => document.querySelector('#inbox').textContent.includes('Medical records ahead of the visit'), null, { timeout: 20000 }).then(() => true, () => false);
  ok('the records sent ahead of the visit arrive at the dental practice, labelled as such', labelled, (await p.locator('#inbox').innerText()).replace(/\n/g, ' | ').slice(0, 900) + ' MSG ' + (await p.locator('#message').innerText()));
  // The workspace redraws when it is opened; wait for that to finish, or the step chosen is on a form about to be replaced.
  await p.click('#role-referring'); await p.waitForLoadState('networkidle'); await p.waitForSelector('#outbox .work-row[data-out="uc03"]');
  await p.selectOption('#out-step', '4');
  ok('the two summaries have two fixed recipients, so there is no receiver to choose', await p.locator('#out-to').isHidden());
  await p.click('#out-go');
  await p.waitForFunction(() => document.querySelector('#out-result').textContent.includes('to 2 recipients'), null, { timeout: 60000 }).catch(async (e) => { console.log('FAIL the summaries were not reported as sent; the result says: ' + (await p.locator('#out-result').innerText()).replace(/\n/g, ' | ') + ' MSG ' + (await p.locator('#message').innerText())); throw e; });
  await p.waitForFunction(() => document.querySelectorAll('#outbox .work-row[data-returned]').length === 2);
  const rows = await p.locator('#outbox .work-row[data-returned]').allInnerTexts();
  ok('each recipient has its own entry under Results returned', rows.some(t => t.includes('Northeast Medical Group')) && rows.some(t => t.includes('Diabetes Program')), rows.join(' | ').replace(/\n/g, ' '));
  await p.locator('#outbox .work-row[data-returned]').filter({ hasText: 'Diabetes Program' }).click();
  await p.waitForFunction(() => (document.querySelector('#ret-summary') || {}).textContent && document.querySelector('#ret-summary').textContent.includes('Diabetes Program'));
  const endo = await p.locator('#out').innerText();
  ok('the endocrinologist sees the summary written for them, with the risk flag and the route', endo.includes('Type 1 diabetes') && (await p.locator('#ret-flags').innerText()).toLowerCase().includes('glycemic')
    && (await p.locator('#out .route-strip').innerText()).includes('Connie'));
  await p.screenshot({ path: out + '/hie-summary-endocrinologist.png', fullPage: true });
  await p.locator('#outbox .work-row[data-returned]').filter({ hasText: 'Northeast Medical Group' }).click();
  await p.waitForFunction(() => document.querySelector('#ret-summary').textContent.includes('Northeast Medical Group'));
  ok('the pediatrician sees a different summary', (await p.locator('#ret-summary').innerText()).includes('per referral from Northeast Medical Group'));
  const back = await p.locator('#out').innerText();
  ok('the visit\'s three procedures show as done, and the scaling and root planing only as ordered', ['D0150', 'D0272', 'D1330'].every((c) => back.slice(back.indexOf('Treatment performed'), back.indexOf('Ordered, not done yet')).includes(c))
    && back.slice(back.indexOf('Ordered, not done yet'), back.indexOf('Follow-up plan')).includes('D4341') && back.slice(back.indexOf('Follow-up plan')).includes('once the plan approves'), back.slice(back.indexOf('Treatment performed'), back.indexOf('Treatment performed') + 700));
  ok('no script errors', errs.length === 0, errs.join(' ; '));
  await b.close();
  console.log(res.filter(Boolean).length + ' of ' + res.length + ' checks passed');
  process.exit(res.every(Boolean) ? 0 : 1);
})().catch(e => { console.error(e); process.exit(1); });
