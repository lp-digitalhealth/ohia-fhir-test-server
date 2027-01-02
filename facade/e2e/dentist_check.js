// Browser check of the dentist's side (Playwright, Chromium): a referral that came through the bridge is opened and accepted.
// Started by dentist_e2e.sh. Env: FACADE, API_TOKEN. Arguments: the referral's number, a folder for screenshots, and the number of one that is an HL7 v2 message alone.
const { chromium } = require('playwright');
const { FACADE, API_TOKEN } = process.env;
(async () => {
  const number = process.argv[2], out = process.argv[3] || '.', order = process.argv[4]; const res = [];
  const ok = (n, c, d) => { res.push(c); console.log((c ? 'PASS ' : 'FAIL ') + n + (d && !c ? ' | ' + d : '')); };
  const b = await chromium.launch();
  const p = await (await b.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 2 })).newPage();
  p.setDefaultTimeout(20000);
  const errs = []; p.on('pageerror', e => errs.push(String(e))); p.on('console', m => { if (m.type() === 'error') errs.push(m.text()); });
  await p.goto(FACADE + '/viewer/');
  await p.fill('#token', API_TOKEN); await p.click('#load');
  await p.click('#role-practice');
  const row = p.locator('#bridge-inbox .work-row', { hasText: number });
  await row.waitFor();
  const line = await row.innerText();
  ok('the referral stands in the worklist, as new', ['Angela Brooks', 'New', 'Helen Voss'].every(w => line.includes(w)), line);
  ok('the other referrals are there too, each in its own row', await p.locator('#bridge-inbox .work-row').count() === 3);
  await p.screenshot({ path: out + '/dentist-inbox.png' });
  await p.locator('#bridge-inbox .work-row', { hasText: order }).click();
  await p.waitForSelector('#bridge-accept');
  const bare = await p.locator('#chart').innerText(), alerts = await p.locator('.alerts').innerText();
  ok('an order alone: the patient, who asks, the reason, the date and the insurance', ['Angela Brooks', 'Helen Voss', 'Oral evaluation before kidney transplant', 'Feb 16, 2027', 'Referral, insurance'].every(w => bare.includes(w)), bare.slice(0, 900));
  ok('no allergies or medications were sent, and the page says so, not that there are none', alerts.includes('Allergies: not sent') && alerts.includes('Medications: not sent') && !alerts.includes('No known'), alerts);
  ok('the dentist is told to ask the practice', (await p.locator('#bridge-notes').innerText()).includes('does not mean that the patient has none'));
  await p.screenshot({ path: out + '/dentist-order-alone.png', fullPage: true });
  await row.click();
  await p.waitForFunction(() => document.querySelector('#bridge-accept') && document.querySelector('.alerts').textContent.includes('No known drug allergies'));
  const record = await p.locator('#chart').innerText();
  ok('the record opens with the patient, who asks, and the doctor\'s own words', ['Angela Brooks', '1968-09-12', 'Helen Voss', 'Oral evaluation before kidney transplant'].every(w => record.includes(w)), record.slice(0, 700));
  const contact = await p.locator('.patient-contact').first().innerText();
  ok('the address and the phone are those of today, not the old ones that the note gives first', /\d/.test(contact) && !/Old Road|Oldtown|555-0100/.test(contact), contact);
  ok('it offers no exchange record, which a referral from the bridge does not have', !(await p.locator('#chart-to-exchange').count()));
  ok('the doctor\'s notes stand on the first tab, with the bleeding risk', (await p.locator('#bridge-doctor-notes').innerText()).includes('bleeding risk before any extraction'));
  ok('and what the bridge could not read: no date, no insurance', /no date to be seen by[^]*no insurance/.test(await p.locator('#bridge-notes').innerText()) && !record.includes('Referral, insurance'));
  ok('"No known drug allergies" is not an alarm', !(await p.locator('.alerts .chip.hot', { hasText: 'No known' }).count()) && (await p.locator('.alerts').innerText()).includes('No known drug allergies'));
  await p.click('#rec-tab-meds');
  const meds = await p.locator('#rec-panel-meds').innerText();
  ok('the medications came along', meds.toLowerCase().includes('clopidogrel'), meds.slice(0, 400));
  await p.click('#rec-tab-referral');
  await p.screenshot({ path: out + '/dentist-record.png', fullPage: true });

  await p.route('**/accept', r => r.abort());          // the connection breaks: it can be pressed again
  await p.click('#bridge-accept');
  await p.waitForFunction(() => !document.querySelector('#bridge-accept').disabled);
  await p.unroute('**/accept');
  errs.length = 0;
  await p.click('#bridge-accept');
  await p.waitForFunction(() => document.querySelector('#bridge-answer') && !document.querySelector('#bridge-accept'));
  const bar = await p.locator('#bridge-answer').innerText();
  ok('after Accept the record says so, and the button is gone', bar.includes('Accepted'), bar);
  await p.waitForFunction(n => [...document.querySelectorAll('#bridge-inbox .work-row')].some(r => r.textContent.includes(n) && r.textContent.includes('Accepted')), number);
  ok('so does the worklist, and the others are still new', (await p.locator('#bridge-inbox .work-row', { hasText: 'New' }).count()) === 2);
  await p.screenshot({ path: out + '/dentist-accepted.png', fullPage: true });
  ok('no error on the page', !errs.length, errs.join(' | '));
  await b.close();
  process.exit(res.every(Boolean) ? 0 : 1);
})().catch(e => { console.log('FAIL ' + e); process.exit(1); });
