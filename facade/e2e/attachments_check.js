// Browser check that an attachment need not be an image (Playwright, Chromium). It loads the UC04a sample, then adds a
// PDF to that receipt on disk the way an older build would have recorded one (no sniffed type), and checks the page
// lists it under Documents, opens it, and counts only images under Imaging.
// Start from an EMPTY data folder. Env: FACADE (default http://localhost:8091), API_TOKEN, FACADE_DATA_DIR.
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');
const FACADE = process.env.FACADE || 'http://localhost:8091';
const TOKEN = process.env.API_TOKEN;
const DATA = process.env.FACADE_DATA_DIR;
if (!TOKEN || !DATA) { console.error('API_TOKEN and FACADE_DATA_DIR are required'); process.exit(2); }
// A picture of 8 by 8 pixels, put in place of the second photo: the page must say that it is tiny.
const TINY = Buffer.from('/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA0JCgsKCA0LCgsODg0PEyAVExISEyccHhcgLikxMC4pLSwzOko+MzZGNywtQFdBRkxOUlNSMj5aYVpQYEpRUk//2wBDAQ4ODhMREyYVFSZPNS01T09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT0//wAARCAAIAAgDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwCeiiiuU9U//9k=', 'base64');
(async () => {
  const out = process.argv[2] || '.'; const res = [];
  const ok = (n, c, d) => { res.push(c); console.log((c ? 'PASS ' : 'FAIL ') + n + (d ? ' | ' + d : '')); };
  const b = await chromium.launch();
  const ctx = await b.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 2 });
  const p = await ctx.newPage();
  const flat = async (sel) => (await p.locator(sel).innerText()).replace(/\n/g, ' | ');
  const errs = []; p.on('pageerror', e => errs.push(String(e))); p.on('console', m => { if (m.type() === 'error') errs.push(m.text()); });
  await p.goto(FACADE + '/viewer/');
  await p.fill('#token', TOKEN); await p.click('#load'); await p.waitForTimeout(500);
  await p.click('#role-practice'); await p.click('#sample-uc04a');
  await p.waitForFunction(() => document.querySelectorAll('#chart .patient-name').length === 1, null, { timeout: 60000 });

  // add a PDF to that receipt, recorded as a build before this change would have: saved, declared application/pdf, not sniffed
  const dir = path.join(DATA, 'received');
  const id = fs.readdirSync(dir)[0];
  const receipt = JSON.parse(fs.readFileSync(path.join(dir, id, 'receipt.json'), 'utf8'));
  const pdf = Buffer.from('%PDF-1.4\n1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n2 0 obj\n<< /Type /Pages /Kids [] /Count 0 >>\nendobj\ntrailer\n<< /Root 1 0 R >>\n%%EOF\n', 'latin1');
  receipt.objects.push({ entryId: 'report-1', fileKey: 'report-1', url: 'https://partner.example/Binary/report-1', declaredContentType: 'application/pdf', declaredSize: pdf.length,
    declaredSha256: 'x', status: 'saved', bytes: pdf.length, sha256: 'x', sniffedType: null, viewable: false, manifestId: receipt.objects[0].manifestId });
  const note = Buffer.from('Clinical note. Tooth #9, irreversible pulpitis.', 'utf8');
  receipt.objects.push({ entryId: 'note-1', fileKey: 'note-1', url: 'https://partner.example/Binary/note-1', declaredContentType: 'text/plain', declaredSize: note.length,
    declaredSha256: 'y', status: 'saved', bytes: note.length, sha256: 'y', sniffedType: null, viewable: false, manifestId: receipt.objects[0].manifestId });
  fs.writeFileSync(path.join(dir, id, 'images', 'note-1.bin'), note);
  const second = path.join(dir, id, 'images', receipt.objects[1].fileKey + '.bin');
  if (!fs.existsSync(second)) { throw new Error('no stored photo at ' + second); }
  fs.writeFileSync(second, TINY);
  fs.writeFileSync(path.join(dir, id, 'receipt.json'), JSON.stringify(receipt));
  fs.writeFileSync(path.join(dir, id, 'images', 'report-1.bin'), pdf);

  await p.click('#refresh-inbox'); await p.waitForSelector('#inbox .work-row'); await p.click('#inbox .work-row');
  await p.waitForSelector('#rec-tab-docs');
  // the sample already carries one document inline; the PDF and the note make three (the count arrives with the record)
  await p.waitForFunction(() => document.querySelector('#rec-tab-docs').textContent.includes('3'), null, { timeout: 15000 }).catch(() => {});
  ok('the PDF and the note are counted as documents, not as images', (await flat('#rec-tab-docs')).includes('3') && (await flat('#rec-tab-images')).includes('2') && !(await flat('#rec-tab-images')).includes('4'),
    (await flat('#rec-tab-docs')) + ' / ' + (await flat('#rec-tab-images')));
  ok('the record says three documents and two images arrived', (await flat('#chart')).includes('3 document(s) and 2 image(s)'));
  await p.click('#rec-tab-docs');
  const docs = await flat('#attached-docs');
  ok('the Documents tab lists the PDF and the note, each with an Open button', docs.includes('PDF document') && docs.includes('Text document') && docs.includes('Checksum verified') && (await p.locator('#attached-docs button[data-attachment="report-1"]').innerText()) === 'Open', docs);
  // the PDF: the server confirms from the bytes that it is a PDF (a headless browser has no PDF viewer, so only the answer is checked)
  const [answer] = await Promise.all([p.waitForResponse(r => r.url().includes('/attachments/report-1')), p.click('#attached-docs button[data-attachment="report-1"]')]);
  ok('Open asks the server for the PDF and it is served as a PDF', answer.status() === 200 && (answer.headers()['content-type'] || '').startsWith('application/pdf'), answer.headers()['content-type']);
  for (const extra of ctx.pages().slice(1)) { await extra.close().catch(() => {}); }
  // the note: opens in a new tab from a blob address, so the token never appears in an address bar
  const [tab] = await Promise.all([ctx.waitForEvent('page'), p.click('#attached-docs button[data-attachment="note-1"]')]);
  await tab.waitForURL(/^blob:/, { timeout: 15000 }).catch(() => {});
  ok('a text attachment opens in a new tab from a blob address and shows its text', tab.url().startsWith('blob:') && (await tab.locator('body').innerText()).includes('irreversible pulpitis'), tab.url().slice(0, 30));
  await tab.close();
  await p.click('#rec-tab-images');
  await p.waitForFunction(() => document.querySelectorAll('#rec-panel-images .thumb-size').length === 2, null, { timeout: 30000 }).catch(() => {});
  const imaging = await flat('#rec-panel-images');
  ok('Imaging says 2 of 2, and gives each image\'s real size, with a warning only for the tiny one', imaging.includes('2 of 2 retrieved') && /1200 × \d+ pixels/.test(imaging) && imaging.includes('8 × 8 pixels') && imaging.split('likely a placeholder').length === 2, imaging.slice(0, 600));
  await p.screenshot({ path: out + '/attachments-practice.png', fullPage: true });

  await p.click('#role-developer'); await p.click('#tab-received'); await p.waitForSelector('#list tr td');
  await p.locator('#list tr').nth(1).getByRole('button', { name: 'Open' }).click(); await p.waitForSelector('#detail-card:not([hidden])');
  const detail = await flat('#detail');
  ok('the developer\'s receipt lists every attachment with its kind and offers the PDF to open', detail.includes('Attachments') && detail.includes('PDF document') && detail.includes('Image')
    && (await p.locator('#detail button[data-attachment="report-1"]').count()) === 1);
  ok('no script errors', errs.length === 0, errs.join(' ; '));
  await b.close();
  console.log(res.filter(Boolean).length + ' of ' + res.length + ' checks passed');
  process.exit(res.every(Boolean) ? 0 : 1);
})().catch(e => { console.error(e); process.exit(1); });
