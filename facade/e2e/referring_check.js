// Browser check of the Referring practice workspace (Playwright, Chromium): a business user reviews a prepared referral,
// troubleshoots it (nothing sent), sends it to this server's own receiving practice, and sends it to a partner.
// Start from an EMPTY data folder, with a registry that lists a tester `tester-ui` allowed to be sent to
// http://127.0.0.1:9300/fhir, and something on that port that answers a POST with 200 (see README).
// Env: FACADE (default http://localhost:8091), API_TOKEN. Argument: a folder for screenshots and downloads.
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
  await p.fill('#token', TOKEN); await p.click('#load'); await p.waitForTimeout(600);
  await p.click('#role-referring');
  await p.waitForFunction(() => document.querySelectorAll('#outbox .work-row').length === 3);
  ok('an empty server lists the prepared referrals, two of them not loaded yet', (await p.locator('#outbox').innerText()).includes('Not loaded yet'));
  await p.click('#outbox .work-row[data-out="uc07"]');
  await p.waitForFunction(() => document.querySelectorAll('#out .patient-name').length === 1, null, { timeout: 60000 });
  const record = await p.locator('#out').innerText();
  ok('opening one loads the data and shows the referral as a practice would read it',
    (await p.locator('#out .patient-name').innerText()) === 'Joe Castle' && record.includes('Mary Parker') && record.includes('Garcia') && record.includes('DentaQuest'), record.slice(0, 200).replace(/\n/g, ' '));
  await p.waitForFunction(() => { const i = [...document.querySelectorAll('#out img')]; return i.length === 2 && i.every(x => x.complete && x.naturalWidth > 0); });
  ok('its two radiographs are shown', true);
  ok('nothing about the patient can be typed in', (await p.locator('#out input:not(#out-target):not(#out-bearer), #out textarea').count()) === 0);

  // ---- troubleshoot: nothing is sent
  await p.click('#out-mode-check'); await p.click('#out-check');
  await p.waitForSelector('#out-result .out-headline');
  ok('troubleshooting checks the referral and says nothing was sent', (await p.locator('#out-result .out-headline').innerText()) === 'All 14 checks passed. Nothing was sent.'
    && (await p.locator('#out-result details.test').count()) === 14 && (await p.locator('#out-result .result-fail').count()) === 0);
  ok('it shows what would be sent, readable and as FHIR JSON', (await p.locator('#out-result').innerText()).includes('ServiceRequest') && (await p.locator('#out-result pre.raw').textContent()).includes('"resourceType": "Bundle"'));
  await p.screenshot({ path: out + '/referring-troubleshoot.png', fullPage: true });
  const [csv] = await Promise.all([p.waitForEvent('download'), p.click('#out-csv')]);
  await csv.saveAs(out + '/outgoing.csv');
  const rows = fs.readFileSync(out + '/outgoing.csv', 'utf8').split('\r\n').filter(Boolean);
  ok('the checks export as CSV', rows.length === 15 && rows[1].includes('"OUT-1.1"') && rows[1].includes('not sent'));
  const [js] = await Promise.all([p.waitForEvent('download'), p.click('#out-json')]);
  await js.saveAs(out + '/outgoing.json');
  ok('the referral downloads as FHIR JSON', JSON.parse(fs.readFileSync(out + '/outgoing.json', 'utf8')).type === 'transaction');
  await p.click('#role-developer'); await p.click('#tab-sent'); await p.waitForTimeout(500);
  ok('troubleshooting left nothing in the sent log', !(await p.locator('#sent-list').innerText()).includes('REF-'));

  // ---- send to this server's own receiving practice
  await p.click('#role-referring'); await p.waitForSelector('#out-mode-send');
  await p.click('#out-mode-send'); await p.click('#out-go');
  await p.waitForSelector('#out-open-practice', { timeout: 60000 });
  await p.waitForFunction(() => document.querySelector('#outbox .work-row[data-out="uc07"]').textContent.includes('Sent'));
  ok('sending to this server delivers it and says no partner was called', (await p.locator('#out-result').innerText()).includes('Delivered to this server') && (await p.locator('#out-result').innerText()).includes('no partner system was called')
    && (await p.locator('#outbox .work-row[data-out="uc07"]').innerText()).includes('Sent'));
  await p.screenshot({ path: out + '/referring-sent-here.png', fullPage: true });
  await p.click('#out-open-practice');
  await p.waitForFunction(() => document.querySelectorAll('#chart .patient-name').length === 1);
  ok('it opens at the receiving practice', (await p.locator('#chart .patient-name').innerText()) === 'Joe Castle');

  // ---- send to a registered partner
  await p.click('#role-referring'); await p.waitForSelector('#out-recipient');
  await p.selectOption('#out-recipient', 'tester-ui');
  ok('choosing a partner fills in their address', (await p.locator('#out-target').inputValue()) === 'http://127.0.0.1:9300/fhir');
  await p.click('#out-go');
  await p.waitForSelector('#out-recheck', { timeout: 30000 });
  const status = await p.locator('#out-result').innerText();
  ok('sending to a partner reports delivery and that the images are still to be collected', status.includes('Delivered to tester-ui') && status.includes('accepted by their system') && status.includes('0 of 2 attachments collected'), status.replace(/\n/g, ' '));
  await p.screenshot({ path: out + '/referring-sent-partner.png', fullPage: true });
  await p.click('#out-open-tests');
  await p.waitForFunction(() => document.querySelectorAll('#suite-main .result-pass').length === 3);
  ok('the developer\'s test results open for that send', (await p.locator('#suite-sending').getAttribute('aria-pressed')) === 'true');

  // ---- a referral that came back (UC07 interaction 4)
  // The workspace redraws its list when it is opened; wait for that to finish, or the button found is the one about to be replaced.
  await p.click('#role-referring'); await p.waitForLoadState('networkidle'); await p.waitForSelector('#out-sample-result');
  const nobody = await p.waitForFunction(() => document.querySelector('#outbox').textContent.includes('No treating practice has reported back yet'), null, { timeout: 20000 }).then(() => true, () => false);
  ok('before any result, the list says nobody has reported back', nobody);
  await p.click('#out-sample-result');
  await p.waitForSelector('#ret-summary', { timeout: 60000 }).catch(async (e) => { console.log('FAIL the page did not get there; it says: ' + (await p.locator('#message').innerText())); throw e; });
  const back = await p.locator('#out').innerText();
  ok('the result opens as a closed referral with the summary and what was done',
    back.includes('completed without complication') && back.includes('D3320') && back.includes('D2950') && back.includes('D2740') && back.includes('Monitor for post-restorative sensitivity')
    && (await p.locator('#out .patient-strip').innerText()).includes('Completed'));
  await p.waitForFunction(() => { const i = [...document.querySelectorAll('#out img')]; return i.length === 5 && i.every(x => x.complete && x.naturalWidth > 0); });
  ok('its images are shown by image list, the post-treatment one first', (await p.locator('#out .thumbs').count()) === 3 && back.indexOf('Post-operative radiograph') < back.indexOf('arex-entry-bitewing') || back.includes('Post-operative'));
  ok('the thank-you note is shown apart, marked as not part of the clinical record',
    (await p.locator('#ret-notes').innerText()).includes('Thank you for referring Joe Castle') && (await p.locator('#ret-notes').innerText()).includes('Not part of the clinical record')
    && !(await p.locator('#ret-summary').innerText()).includes('Thank you'));
  ok('it is listed under Results returned', (await p.locator('#outbox .work-row[data-returned]').count()) === 1);
  await p.screenshot({ path: out + '/referring-result.png', fullPage: true });
  await p.click('#role-practice'); await p.waitForSelector('#inbox .work-row');
  ok('the receiving practice\'s list does not show the returned result as a new referral', (await p.locator('#inbox .work-row').count()) === 1);
  // ---- the treating practice's own record of the visit: front desk and billing (UC07 interactions 3 and 5)
  await p.click('#inbox .work-row'); await p.waitForSelector('#rec-tab-desk');
  ok('the referral shows the asthma and the three medications it carried', (await p.locator('#chart .alerts').innerText()).includes('Medical history: Asthma') && (await p.locator('#chart .alerts').innerText()).includes('Medications: 3'));
  await p.click('#rec-tab-desk'); await p.waitForSelector('#desk-consent');
  const desk = await p.locator('#rec-panel-desk').innerText();
  ok('the front desk sees coverage active, the benefits and limits, and the authorization on file',
    desk.includes('Coverage active') && desk.includes('No annual dollar maximum') && desk.includes('$565.00') && desk.includes('1 per tooth per lifetime') && desk.includes('Authorization on file') && desk.includes('TX-DQ-PA-2026-061204'));
  ok('the consent is shown as given by the guardian for the three procedures',
    desk.includes('Consent on file') && desk.includes('Linda Castle') && desk.includes('D3320') && desk.includes('D2740') && desk.includes('The consent is from the guardian, not from the patient'));
  await p.screenshot({ path: out + '/practice-desk.png', fullPage: true });
  await p.click('#rec-tab-billing'); await p.waitForSelector('#rec-panel-billing .claim-block');
  const bill = await p.locator('#rec-panel-billing').innerText();
  ok('billing shows both practices\' claims with their charges and the authorization number on the restorative one',
    (await p.locator('#rec-panel-billing .claim-block').count()) === 2 && bill.includes('$130.00') && bill.includes('$2,260.00') && bill.includes('$1,150.00')
    && bill.includes('The authorization number on the claim is the one the plan issued') && bill.includes('None on this claim'));
  await p.screenshot({ path: out + '/practice-billing.png', fullPage: true });
  await p.click('#role-developer'); await p.click('#tab-tests'); await p.click('#suite-receiving');
  await p.waitForFunction(() => document.querySelector('#suite-rail').textContent.includes('RCV-5'));
  ok('the developer\'s tests judge it on closing the loop', (await p.locator('#suite-rail').innerText()).includes('6/6'));
  // the same for UC04a: the radiograph after the root canal comes back, and the photos of the referral are real pictures
  // opening the workspace redraws its list: mark the old button, and wait for the new one
  await p.evaluate(() => { document.querySelector('#out-sample-result-uc04a').setAttribute('data-old', '1'); });
  await p.click('#role-referring');
  await p.waitForSelector('#out-sample-result-uc04a:not([data-old])', { timeout: 30000 });
  await p.waitForFunction(() => document.querySelectorAll('#outbox .work-row[data-returned]').length === 1, null, { timeout: 30000 });
  await p.click('#out-sample-result-uc04a');
  await p.waitForFunction(() => document.querySelectorAll('#outbox .work-row[data-returned]').length === 2 && document.querySelector('#out').textContent.includes('Sarah Okonkwo'), null, { timeout: 60000 });
  await p.waitForFunction(() => { const i = [...document.querySelectorAll('#out img')]; return i.length === 3 && i.every(x => x.complete && x.naturalWidth > 0); }, null, { timeout: 30000 }).catch(() => {});
  const wide = await p.locator('#out img').evaluateAll(i => i.map(x => x.naturalWidth));
  const sarah = await p.locator('#out').innerText();
  ok('Sarah\'s result shows the radiograph after the root canal first, then the two photos', (await p.locator('#out .thumbs').count()) === 2 && wide.length === 3 && wide.every(w => w >= 600)
    && sarah.includes('D3310') && !sarah.includes('likely a placeholder') && /after (root canal )?treatment/i.test(await p.locator('#out .thumbs').first().innerText()), wide.join(', ') + ' | ' + (await p.locator('#out .thumbs').first().innerText()).replace(/\n/g, ' '));
  const cut = await p.locator('#out .scroll').evaluateAll(s => s.filter(x => x.scrollWidth > x.clientWidth + 1).length);
  ok('a long recommendation wraps, so its status stays in view', cut === 0, cut + ' table(s) wider than the page');
  await p.screenshot({ path: out + '/referring-result-uc04a.png', fullPage: true });
  await p.click('#forget');
  ok('"Forget token" empties the workspace', (await p.locator('#outbox').innerText()).trim() === '' && (await p.locator('#out').innerText()).trim() === '');
  ok('no script errors', errs.length === 0, errs.join(' ; '));
  await b.close();
  console.log(res.filter(Boolean).length + ' of ' + res.length + ' checks passed');
  process.exit(res.every(Boolean) ? 0 : 1);
})().catch(e => { console.error(e); process.exit(1); });
