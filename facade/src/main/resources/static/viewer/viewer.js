// The test server's page: the same exchanges seen by the developer, the receiving practice and the dental plan.
//
// SAFETY RULES (a test in the repository enforces the first three):
//  1. Everything a sender controls is inserted with textContent / text nodes. Never innerHTML.
//  2. No eval, no Function constructor, no document.write.
//  3. No inline handlers or inline styles; the page's CSP forbids them.
//  4. Images are fetched with the token and shown from blob: URLs, and only if the server says they
//     are an image (the server decides that from the bytes, not from anything the sender declared).
(function () {
  'use strict';

  var TOKEN_KEY = 'ohiaViewerToken';
  var token = '';
  var blobGroups = { received: [], send: [], sent: [], practice: [], pa: [] , out: [] };

  function $(id) { return document.getElementById(id); }

  function el(tag, text, cls) {
    var e = document.createElement(tag);
    if (cls) { e.className = cls; }
    if (text !== undefined && text !== null) { e.textContent = String(text); }
    return e;
  }

  function clear(node) {
    while (node.firstChild) { node.removeChild(node.firstChild); }
  }

  function say(text, isError) {
    var m = $('message');
    m.textContent = text || '';
    m.className = isError ? 'message error' : 'message';
  }

  function readStoredToken() {
    try { return window.sessionStorage.getItem(TOKEN_KEY) || ''; } catch (e) { return ''; }
  }

  function storeToken(value) {
    try {
      if (value) { window.sessionStorage.setItem(TOKEN_KEY, value); } else { window.sessionStorage.removeItem(TOKEN_KEY); }
    } catch (e) { /* storage may be blocked; the token then lives only in memory */ }
  }

  function failure(r) {
    if (r.status === 401) { return Promise.reject(new Error('The access token was not accepted.')); }
    return r.json().catch(function () { return {}; }).then(function (b) {
      throw new Error(b && b.error ? b.error : 'The server answered ' + r.status + '.');
    });
  }

  function api(path) {
    return fetch(path, { headers: { 'Authorization': 'Bearer ' + token, 'Accept': 'application/json' }, cache: 'no-store' })
      .then(function (r) { return r.ok ? r : failure(r); });
  }

  function apiPost(path, body) {
    var headers = { 'Authorization': 'Bearer ' + token, 'Accept': 'application/json' };
    var init = { method: 'POST', headers: headers, cache: 'no-store' };
    if (body !== undefined) { headers['Content-Type'] = 'application/json'; init.body = JSON.stringify(body); }
    return fetch(path, init).then(function (r) { return r.ok ? r : failure(r); });
  }

  function useCaseLabel(id) { return id === 'uc07' ? 'UC07' : id === 'uc03' ? 'UC03' : 'UC04a'; }

  function badge(text, kind) { return el('span', text, 'badge ' + kind); }

  function statusBadge(status) {
    if (status === 'saved') { return badge('saved, digest verified', 'ok'); }
    if (status === 'not-pulled') { return badge('not pulled', 'warn'); }
    return badge(status, 'bad');
  }

  function shortTime(iso) {
    var d = new Date(iso);
    return isNaN(d.getTime()) ? String(iso) : d.toLocaleString();
  }

  // ---------------------------------------------------------------- list

  function renderList(receipts) {
    var host = $('list');
    clear(host);
    if (!receipts.length) {
      host.appendChild(el('p', 'Nothing received yet.', 'empty'));
      return;
    }
    var table = el('table');
    var head = el('tr');
    ['Received', 'Use case', 'Referral', 'Manifest', 'Images', 'Findings', ''].forEach(function (h) { head.appendChild(el('th', h)); });
    table.appendChild(head);
    receipts.forEach(function (r) {
      var saved = r.objects.filter(function (o) { return o.status === 'saved'; }).length;
      var row = el('tr');
      row.appendChild(el('td', shortTime(r.receivedAt)));
      row.appendChild(el('td', useCaseLabel(r.useCase)));
      row.appendChild(el('td', r.referralId || '(none)', 'mono'));
      row.appendChild(el('td', r.manifestId || '(none)', 'mono'));
      row.appendChild(el('td', r.state === 'pending' ? 'pulling images... (Refresh)' : saved + ' of ' + r.objects.length + ' saved'));
      row.appendChild(el('td', r.findings.length));
      var cell = el('td');
      var open = el('button', 'Open', 'link');
      open.type = 'button';
      open.addEventListener('click', function () { showDetail(r.id); });
      cell.appendChild(open);
      row.appendChild(cell);
      table.appendChild(row);
    });
    host.appendChild(table);
  }

  function loadList() {
    if (!token) { say('Enter the access token first.', true); return Promise.resolve(); }
    say('Loading...');
    var only = $('filter-usecase').value;
    return api('/ode/receipts?limit=50' + (only ? '&useCase=' + encodeURIComponent(only) : '')).then(function (r) { return r.json(); }).then(function (data) {
      renderList(data);
      say('Loaded ' + data.length + ' receipt(s).');
    }).catch(function (e) { say(e.message, true); });
  }

  // ---------------------------------------------------------------- detail

  function fact(dl, name, value) {
    dl.appendChild(el('dt', name));
    dl.appendChild(el('dd', value === null || value === undefined || value === '' ? '(none)' : value));
  }

  function releaseBlobs(group) {
    blobGroups[group].forEach(function (u) { URL.revokeObjectURL(u); });
    blobGroups[group] = [];
  }

  function showDetail(id) {
    say('Loading receipt...');
    api('/ode/receipts/' + encodeURIComponent(id)).then(function (r) { return r.json(); }).then(function (r) {
      renderDetail(r);
      say('');
      // The receipt card sits below the whole list. With more than a few receipts it is off screen, so Open looked like it did nothing.
      var card = $('detail-card');
      if (card && card.scrollIntoView) { card.scrollIntoView({ block: 'start' }); }
    }).catch(function (e) { say(e.message, true); });
  }

  function renderDetail(r) {
    releaseBlobs('received');
    $('detail-card').hidden = false;
    var host = $('detail');
    clear(host);

    var dl = el('dl', null, 'facts');
    fact(dl, 'Received', shortTime(r.receivedAt));
    fact(dl, 'Use case', useCaseLabel(r.useCase));
    fact(dl, 'Referral id', r.referralId);
    fact(dl, 'Manifest id', r.manifestId);
    var dropped = r.findings.some(function (f) { return f.code === 'SUBSCRIPTION_NOT_STORED'; });
    fact(dl, 'Payload stored', !r.accepted ? 'no' : (dropped
      ? 'yes, but without its Subscription (' + r.hapiEntries + ' entries; see the findings)'
      : 'yes, exactly as received (' + r.hapiEntries + ' entries)'));
    fact(dl, 'Sender (ARex base)', r.sender);
    fact(dl, 'Token endpoint', r.tokenEndpoint);
    fact(dl, 'authorization_details type', r.authorizationDetailsType);
    fact(dl, 'Callback to the sender', r.state === 'pending' ? 'still running: refresh in a moment'
      : r.state === 'failed' ? 'crashed before it finished (see the findings)'
      : r.state === 'interrupted' ? 'cut off by a server restart (see the findings)' : 'finished');
    fact(dl, 'Pull stopped because', r.stoppedBecause);
    host.appendChild(dl);

    var across = el('button', 'What this means: open it as the receiving practice', 'secondary');
    across.type = 'button';
    across.id = 'detail-to-practice';
    across.addEventListener('click', function () { showRole('practice'); openChart(r.id); });
    host.appendChild(el('p', null, 'row')).appendChild(across);

    host.appendChild(el('h3', 'Checks for ' + useCaseLabel(r.useCase) + ' interaction 1'));
    var checks = el('ul', null, 'checks');
    checks.id = 'detail-checks';
    checks.appendChild(el('li', 'Checking...', 'muted'));
    host.appendChild(checks);
    loadChecks(r, checks);

    host.appendChild(el('h3', 'Findings'));
    var ul = el('ul', null, 'findings');
    if (!r.findings.length) {
      ul.appendChild(el('li', 'No findings.', 'none'));
    }
    r.findings.forEach(function (f) {
      var li = el('li');
      li.appendChild(el('span', f.code, 'finding-code'));
      if (f.specRef) { li.appendChild(el('span', '  (' + f.specRef + ')', 'finding-ref')); }
      li.appendChild(el('div', f.message));
      ul.appendChild(li);
    });
    host.appendChild(ul);

    host.appendChild(el('h3', 'Attachments'));
    if (!r.objects.length) {
      host.appendChild(el('p', 'No attachments.', 'empty'));
    } else {
      var wrap = el('div', null, 'scroll');
      var table = el('table');
      var head = el('tr');
      var manifests = {};
      r.objects.forEach(function (o) { if (o.manifestId) { manifests[o.manifestId] = true; } });
      var several = Object.keys(manifests).length > 1;
      (several ? ['Entry', 'Manifest', 'Kind', 'Result', 'Bytes', 'SHA-256 (computed)'] : ['Entry', 'Kind', 'Result', 'Bytes', 'SHA-256 (computed)']).forEach(function (h) { head.appendChild(el('th', h)); });
      table.appendChild(head);
      r.objects.forEach(function (o) {
        var row = el('tr');
        row.appendChild(el('td', o.entryId, 'mono'));
        if (several) { row.appendChild(el('td', o.manifestId || '', 'mono')); }
        row.appendChild(el('td', kindLabel(o) || (o.declaredContentType || '')));
        var s = el('td');
        s.appendChild(statusBadge(o.status));
        row.appendChild(s);
        row.appendChild(el('td', o.bytes));
        row.appendChild(el('td', o.sha256 || '', 'mono'));
        table.appendChild(row);
      });
      wrap.appendChild(table);
      host.appendChild(wrap);

      var files = r.objects.filter(function (o) { return o.status === 'saved' && !isImageObject(o) && o.fileKey; });
      if (files.length) {
        host.appendChild(el('h3', 'Documents'));
        host.appendChild(el('p', 'Attachments that are not images. A PDF or a text file opens in a new tab; any other kind of file is downloaded.', 'note'));
        files.forEach(function (o) {
          var line = el('p', null, 'row');
          line.appendChild(attachmentButton(r.id, o));
          line.appendChild(el('span', o.entryId + ' (' + (kindLabel(o) || 'File') + ', ' + o.bytes + ' bytes)', 'mono'));
          host.appendChild(line);
        });
      }
      var thumbs = el('div', null, 'thumbs');
      host.appendChild(thumbs);
      addThumbs(thumbs, 'received', r.objects.filter(function (o) { return o.viewable && o.fileKey; }).map(function (o) {
        return {
          path: '/ode/receipts/' + encodeURIComponent(r.id) + '/images/' + encodeURIComponent(o.fileKey),
          label: o.entryId,
          meta: (o.sniffedType || '') + ', ' + o.bytes + ' bytes, sha-256 ' + (o.sha256 || '')
        };
      }));
    }

    host.appendChild(el('h3', 'Steps'));
    var steps = el('ul', null, 'findings');
    r.steps.forEach(function (s) {
      var li = el('li', null);
      li.appendChild(badge(s.ok ? 'ok' : 'stopped', s.ok ? 'ok' : 'bad'));
      li.appendChild(el('span', '  ' + s.name + ': ' + s.detail));
      steps.appendChild(li);
    });
    if (!r.steps.length) { steps.appendChild(el('li', 'No pull was attempted.', 'none')); }
    host.appendChild(steps);
  }

  // ---------------------------------------------------------------- downloads

  // The server hands non-image files over as a forced download (application/octet-stream), so they are never opened
  // as a page here. The file name is built from OUR safe key and the declared type, never from sender text.
  function extensionFor(type) {
    if (type === 'application/pdf') { return '.pdf'; }
    if (type === 'text/plain') { return '.txt'; }
    return '.bin';
  }

  // A collected attachment is not always an image: it can be a document such as a PDF report or a plain-text note.
  // The server says what each one is (kind: image, pdf, text or other), decided from its bytes.
  function isImageObject(o) {
    if (o.kind) { return o.kind === 'image'; }
    return !!o.viewable || /^image\//.test(o.declaredContentType || '');
  }

  function kindLabel(o) {
    return o.kind === 'image' ? 'Image' : o.kind === 'pdf' ? 'PDF document' : o.kind === 'text' ? 'Text document' : o.kind === 'other' ? 'File' : '';
  }

  // Opens a PDF or a text attachment in a new tab, in the browser's own viewer. The file is fetched with the token and
  // only opened if the server, having looked at the bytes, says it is a PDF or plain text; anything else is saved.
  function openAttachment(path, name) {
    var tab = window.open('', '_blank');
    return fetch(path, { headers: { 'Authorization': 'Bearer ' + token }, cache: 'no-store' }).then(function (resp) {
      if (!resp.ok) { throw new Error('The server answered ' + resp.status + '.'); }
      var type = (resp.headers.get('Content-Type') || '').split(';')[0].trim();
      return resp.blob().then(function (blob) { return { blob: blob, type: type }; });
    }).then(function (x) {
      var safe = x.type === 'application/pdf' || x.type === 'text/plain';
      var url = URL.createObjectURL(new Blob([x.blob], { type: safe ? x.type : 'application/octet-stream' }));
      if (safe && tab) {
        tab.location = url;
      } else {
        if (tab) { tab.close(); }
        var link = document.createElement('a');
        link.href = url;
        link.download = name + (x.type === 'application/pdf' ? '.pdf' : x.type === 'text/plain' ? '.txt' : '.bin');
        document.body.appendChild(link);
        link.click();
        document.body.removeChild(link);
      }
      setTimeout(function () { URL.revokeObjectURL(url); }, 60000);
    }).catch(function (e) { if (tab) { tab.close(); } say(e.message, true); });
  }

  function attachmentButton(receiptId, o) {
    var open = o.kind === 'pdf' || o.kind === 'text';
    var b = el('button', open ? 'Open' : 'Download', 'secondary small');
    b.type = 'button';
    b.setAttribute('data-attachment', o.fileKey);
    b.addEventListener('click', function () {
      openAttachment('/ode/receipts/' + encodeURIComponent(receiptId) + '/attachments/' + encodeURIComponent(o.fileKey), o.fileKey);
    });
    return b;
  }

  function downloadButton(receiptId, o) {
    var button = el('button', 'Download ' + o.entryId + ' (' + o.bytes + ' bytes)', 'secondary');
    button.type = 'button';
    button.addEventListener('click', function () {
      fetch('/ode/receipts/' + encodeURIComponent(receiptId) + '/images/' + encodeURIComponent(o.fileKey),
        { headers: { 'Authorization': 'Bearer ' + token }, cache: 'no-store' })
        .then(function (resp) { return resp.ok ? resp.blob() : Promise.reject(new Error('The server answered ' + resp.status + '.')); })
        .then(function (blob) {
          var url = URL.createObjectURL(blob);
          var link = document.createElement('a');
          link.href = url;
          link.download = o.fileKey + extensionFor(o.declaredContentType);
          document.body.appendChild(link);
          link.click();
          document.body.removeChild(link);
          setTimeout(function () { URL.revokeObjectURL(url); }, 10000);
        })
        .catch(function (e) { say(e.message, true); });
    });
    return button;
  }

  // ---------------------------------------------------------------- images

  // An item is { path, label, meta, url }. The picture is fetched with the token and shown from a blob: URL, and only
  // if the server says it is a JPEG or PNG (the server decides that from the bytes). Anything else is not shown.
  function addThumbs(host, group, items) {
    items.forEach(function (item, index) { addThumb(host, group, items, index); });
  }

  function addThumb(host, group, items, index) {
    var item = items[index];
    var fig = el('figure');
    var caption = el('figcaption', item.label + (item.meta ? ' (' + item.meta.split(', sha-256')[0] + ')' : ''));
    fig.appendChild(caption);
    host.appendChild(fig);
    fetch(item.path, { headers: { 'Authorization': 'Bearer ' + token }, cache: 'no-store' })
      .then(function (r) {
        var type = r.headers.get('Content-Type') || '';
        if (!r.ok || (type !== 'image/jpeg' && type !== 'image/png')) { throw new Error('not shown: the server did not mark it as an image'); }
        return r.blob();
      })
      .then(function (blob) {
        item.url = URL.createObjectURL(blob);
        blobGroups[group].push(item.url);
        var button = el('button', null, 'thumb');
        button.type = 'button';
        button.setAttribute('aria-label', 'Enlarge ' + item.label);
        var img = document.createElement('img');
        img.alt = 'Image ' + item.label;
        // say how big the picture really is: a thumbnail stretches a tiny placeholder into a large flat square
        img.addEventListener('load', function () {
          var w = img.naturalWidth;
          var h = img.naturalHeight;
          if (!w || !h) { return; }
          var size = el('span', ' ' + w + ' \u00D7 ' + h + ' pixels' + (w < 64 && h < 64 ? '. Very small: shown enlarged; it is likely a placeholder, not a photograph.' : ''), w < 64 && h < 64 ? 'thumb-size small-image' : 'thumb-size');
          caption.appendChild(size);
        });
        img.src = item.url;
        button.appendChild(img);
        button.addEventListener('click', function () { openLightbox(items, index, button); });
        fig.insertBefore(button, caption);
      })
      .catch(function (e) { item.url = null; caption.textContent = item.label + ': ' + e.message; });
  }

  // ---------------------------------------------------------------- lightbox

  var lb = { items: [], index: 0, opener: null };

  function lightboxOpen() { return !$('lightbox').hidden; }

  function shownItems() { return lb.items.filter(function (i) { return i.url; }); }

  function renderLightbox() {
    var list = shownItems();
    var item = list[lb.index];
    if (!item) { closeLightbox(); return; }
    $('lightbox-title').textContent = item.label;
    $('lightbox-meta').textContent = item.meta || '';
    $('lightbox-img').src = item.url;
    $('lightbox-img').alt = 'Image ' + item.label;
    $('lightbox-count').textContent = (lb.index + 1) + ' of ' + list.length;
    $('lightbox-prev').disabled = list.length < 2;
    $('lightbox-next').disabled = list.length < 2;
  }

  function openLightbox(items, index, opener) {
    lb.items = items;
    lb.opener = opener || null;
    var clicked = items[index];
    lb.index = Math.max(0, shownItems().indexOf(clicked));
    $('lightbox-stage').className = 'lightbox-stage';
    $('lightbox-zoom').textContent = 'Actual size';
    $('lightbox').hidden = false;
    renderLightbox();
    $('lightbox-close').focus();
  }

  function closeLightbox() {
    $('lightbox').hidden = true;
    $('lightbox-img').removeAttribute('src');
    if (lb.opener && document.body.contains(lb.opener)) { lb.opener.focus(); }
    lb = { items: [], index: 0, opener: null };
  }

  function stepLightbox(by) {
    var n = shownItems().length;
    if (n < 2) { return; }
    lb.index = (lb.index + by + n) % n;
    renderLightbox();
  }

  function toggleZoom() {
    var stage = $('lightbox-stage');
    var actual = stage.className.indexOf('actual') >= 0;
    stage.className = actual ? 'lightbox-stage' : 'lightbox-stage actual';
    $('lightbox-zoom').textContent = actual ? 'Actual size' : 'Fit to screen';
  }

  // ---------------------------------------------------------------- tabs

  var VIEWS = ['tests', 'received', 'send', 'sent', 'log'];
  var currentView = 'tests';

  function showView(name) {
    VIEWS.forEach(function (v) {
      $('view-' + v).hidden = v !== name;
      $('tab-' + v).setAttribute('aria-pressed', v === name ? 'true' : 'false');
    });
    currentView = name;
    if (!token) { return; }
    if (name === 'tests') { loadSuite(); }
    if (name === 'received') { loadList(); }
    if (name === 'send') { loadClients(); refreshSeedStatus(); }
    if (name === 'sent') { loadSent(); }
    if (name === 'log') { loadLog(); }
  }

  $('lightbox-close').addEventListener('click', closeLightbox);
  $('lightbox-prev').addEventListener('click', function () { stepLightbox(-1); });
  $('lightbox-next').addEventListener('click', function () { stepLightbox(1); });
  $('lightbox-zoom').addEventListener('click', toggleZoom);
  $('lightbox').addEventListener('click', function (ev) { if (ev.target === $('lightbox')) { closeLightbox(); } });
  document.addEventListener('keydown', function (ev) {
    if (!lightboxOpen()) { return; }
    if (ev.key === 'Escape') { closeLightbox(); }
    else if (ev.key === 'ArrowLeft') { stepLightbox(-1); }
    else if (ev.key === 'ArrowRight') { stepLightbox(1); }
  });

  // ---------------------------------------------------------------- send

  var clients = [];
  var lastAutoTarget = '';

  function sendSay(text, isError) {
    var m = $('send-message');
    m.textContent = text || '';
    m.className = isError ? 'message error' : 'message';
  }

  function chosenUseCase() { return $('send-usecase').value; }

  function chosenClient() {
    var id = $('send-client').value;
    return clients.filter(function (c) { return c.clientId === id; })[0] || null;
  }

  function fillTargetFromClient() {
    var c = chosenClient();
    var box = $('send-target');
    var first = c && c.allowedTargetPrefixes.length ? c.allowedTargetPrefixes[0] : '';
    if (box.value === '' || box.value === lastAutoTarget) { box.value = first; lastAutoTarget = first; }
  }

  function loadClients() {
    return api('/ode/clients').then(function (r) { return r.json(); }).then(function (list) {
      clients = list;
      var select = $('send-client');
      var keep = select.value;
      clear(select);
      if (!list.length) { select.appendChild(el('option', 'No testers are registered yet')); select.disabled = true; sendSay('The organizer must register a tester first.', true); return; }
      select.disabled = false;
      list.forEach(function (c) {
        var label = c.clientId + ' (plays ' + c.organizations[chosenUseCase()] + ')';
        var o = el('option', label);
        o.value = c.clientId;
        select.appendChild(o);
      });
      if (keep) { select.value = keep; }
      fillTargetFromClient();
    }).catch(function (e) { sendSay(e.message, true); });
  }

  function renderPreview(uc, p) {
    releaseBlobs('send');
    var host = $('send-preview');
    clear(host);
    if (!p.seeded) { host.appendChild(el('p', 'Load the data to see the images.', 'empty')); return; }
    var thumbs = el('div', null, 'thumbs');
    host.appendChild(thumbs);
    addThumbs(thumbs, 'send', p.payloads.map(function (x) {
      return {
        path: '/ode/package/images/' + encodeURIComponent(uc) + '/' + encodeURIComponent(x.entryId),
        label: x.entryId,
        meta: x.contentType + ', ' + x.size + ' bytes, sha-256 ' + x.sha256
      };
    }));
  }

  function refreshSeedStatus() {
    var uc = chosenUseCase();
    return api('/ode/package?useCase=' + encodeURIComponent(uc)).then(function (r) { return r.json(); }).then(function (p) {
      renderPreview(uc, p);
      $('seed-status').textContent = p.seeded
        ? useCaseLabel(uc) + ' data is loaded (' + p.resources + ' resources, ' + p.payloads.length + ' image(s), data version ' + String(p.ref).slice(0, 7) + ').'
        : useCaseLabel(uc) + ' data is not loaded yet. Click "Load the data" first.';
    }).catch(function (e) { $('seed-status').textContent = e.message; });
  }

  function seedData() {
    var uc = chosenUseCase();
    $('seed-button').disabled = true;
    sendSay('Loading ' + useCaseLabel(uc) + ' data from the data repository...');
    return apiPost('/ode/admin/seed?useCase=' + encodeURIComponent(uc)).then(function (r) { return r.json(); }).then(function (s) {
      sendSay('Loaded ' + s.resources + ' resources and verified ' + s.payloadsVerified + ' image(s) (data version ' + String(s.ref).slice(0, 7) + ').');
      return refreshSeedStatus();
    }).catch(function (e) { sendSay(e.message, true); }).then(function () { $('seed-button').disabled = false; });
  }

  function renderSendResult(r) {
    var host = $('send-result');
    clear(host);
    var dl = el('dl', null, 'facts');
    var kind = r.outcome === 'delivered' ? 'ok' : 'bad';
    dl.appendChild(el('dt', 'Outcome'));
    var dd = el('dd');
    dd.appendChild(badge(r.outcome, kind));
    dl.appendChild(dd);
    fact(dl, 'Use case', useCaseLabel(r.useCase));
    fact(dl, 'Tester', r.clientId);
    fact(dl, 'Sent to', r.targetBaseUrl);
    fact(dl, 'Their answer', r.targetStatus > 0 ? String(r.targetStatus) : '(no answer)');
    fact(dl, 'Referral id', r.referralId);
    fact(dl, 'Image list (manifest)', r.manifestId);
    fact(dl, 'Images available until', shortTime(r.manifestExpires));
    fact(dl, 'Error', r.error);
    fact(dl, 'Their reply (start)', r.targetResponseExcerpt);
    host.appendChild(dl);
    var tests = el('button', 'See the test results for this send', 'secondary');
    tests.type = 'button';
    tests.addEventListener('click', function () { openSuite('sending', r.sendId); });
    host.appendChild(tests);
  }

  function sendReferral(ev) {
    ev.preventDefault();
    var c = chosenClient();
    var target = $('send-target').value.trim();
    if (!c) { sendSay('Pick a tester first.', true); return; }
    if (!target) { sendSay('Enter the address to send to.', true); return; }
    if (!window.confirm('Send the ' + useCaseLabel(chosenUseCase()) + ' referral to ' + c.clientId + ' at ' + target + '?')) { return; }
    var body = { clientId: c.clientId, targetBaseUrl: target, useCase: chosenUseCase() };
    var bearer = $('send-bearer').value;
    if (bearer) { body.targetBearerToken = bearer; }
    $('send-button').disabled = true;
    sendSay('Sending...');
    clear($('send-result'));
    apiPost('/ode/send', body).then(function (r) { return r.json(); }).then(function (r) {
      sendSay(r.outcome === 'delivered' ? 'Delivered.' : 'Not delivered: ' + r.outcome + '.', r.outcome !== 'delivered');
      renderSendResult(r);
    }).catch(function (e) { sendSay(e.message, true); }).then(function () {
      $('send-bearer').value = '';
      $('send-button').disabled = false;
    });
  }

  // ---------------------------------------------------------------- sent log

  function showSentImages(s) {
    releaseBlobs('sent');
    var host = $('sent-detail');
    clear(host);
    $('sent-detail-card').hidden = false;
    host.appendChild(el('p', useCaseLabel(s.useCase) + ' referral ' + (s.referralId || '') + ' sent to ' + s.clientId, 'note'));
    api('/ode/manifests/' + encodeURIComponent(s.manifestId)).then(function (r) { return r.json(); }).then(function (m) {
      if (!m.entries.length) { host.appendChild(el('p', 'This referral carried no images.', 'empty')); return; }
      var thumbs = el('div', null, 'thumbs');
      host.appendChild(thumbs);
      addThumbs(thumbs, 'sent', m.entries.map(function (e) {
        return {
          path: '/ode/sends/' + encodeURIComponent(s.sendId) + '/images/' + encodeURIComponent(e.entryId),
          label: e.entryId,
          meta: e.contentType + ', ' + e.size + ' bytes, sha-256 ' + e.sha256
        };
      }));
    }).catch(function (e) { host.appendChild(el('p', e.message, 'message error')); });
  }

  function loadSent() {
    return api('/ode/sends?limit=50').then(function (r) { return r.json(); }).then(function (rows) {
      var host = $('sent-list');
      clear(host);
      if (!rows.length) { host.appendChild(el('p', 'Nothing sent yet.', 'empty')); return; }
      var table = el('table');
      var head = el('tr');
      ['Sent', 'Use case', 'Tester', 'Sent to', 'Outcome', 'Their answer', 'Referral', ''].forEach(function (h) { head.appendChild(el('th', h)); });
      table.appendChild(head);
      rows.forEach(function (s) {
        var row = el('tr');
        row.appendChild(el('td', shortTime(s.at)));
        row.appendChild(el('td', useCaseLabel(s.useCase)));
        row.appendChild(el('td', s.clientId));
        row.appendChild(el('td', s.targetBaseUrl, 'mono'));
        var o = el('td');
        o.appendChild(badge(s.outcome, s.outcome === 'delivered' ? 'ok' : 'bad'));
        row.appendChild(o);
        row.appendChild(el('td', s.targetStatus > 0 ? s.targetStatus : '-'));
        row.appendChild(el('td', s.referralId || '(none)', 'mono'));
        var cell = el('td');
        var open = el('button', 'Images', 'link');
        open.type = 'button';
        open.addEventListener('click', function () { showSentImages(s); });
        cell.appendChild(open);
        row.appendChild(cell);
        table.appendChild(row);
      });
      host.appendChild(table);
    }).catch(function (e) { say(e.message, true); });
  }


  // ---------------------------------------------------------------- reading a received Bundle
  //
  // A payload is whatever a sender posted. Every value read from it is shown as text; nothing in it is trusted to
  // have the right shape, so each reader below accepts anything and answers '' when the value is not there.

  var REF = /(?:^|\/)([A-Z][A-Za-z]+)\/([A-Za-z0-9\-.]{1,64})(?:\/_history\/[^\/]+)?$/;

  function str(v) { return typeof v === 'string' ? v : (typeof v === 'number' ? String(v) : ''); }
  function arr(v) { return Array.isArray(v) ? v : (v && typeof v === 'object' ? [v] : []); }
  function obj(v) { return v && typeof v === 'object' && !Array.isArray(v) ? v : {}; }

  function refKey(reference) {
    var m = REF.exec(str(reference).split('?')[0]);
    return m ? m[1] + '/' + m[2] : '';
  }

  function indexBundle(bundle) {
    var idx = { byRef: Object.create(null), byType: Object.create(null) };
    arr(obj(bundle).entry).forEach(function (e) {
      var r = obj(obj(e).resource);
      var t = str(r.resourceType);
      if (!t) { return; }
      if (!idx.byType[t]) { idx.byType[t] = []; }
      idx.byType[t].push(r);
      idx.byRef[t + '/' + str(r.id)] = r;
    });
    return idx;
  }

  function all(idx, type) { return idx.byType[type] || []; }
  function resolve(idx, reference) { return idx.byRef[refKey(obj(reference).reference)] || null; }

  // Of several addresses, phones or names: the first that is good today, and one for a while, for bills or to stay anonymous only if there is no other.
  // None if all are old. BridgeReferrals.java has the same rule for the worklist.
  function current(list) {
    var today = new Date().toISOString();
    var good = arr(list).filter(function (x) {
      var start = str(obj(obj(x).period).start).slice(0, 10), end = str(obj(obj(x).period).end).slice(0, 10);
      return ['old', 'maiden'].indexOf(str(obj(x).use)) < 0 && !(end && end < today.slice(0, end.length)) && !(start > today.slice(0, start.length));
    });
    return good.filter(function (x) { return ['temp', 'billing', 'anonymous', 'nickname'].indexOf(str(obj(x).use)) < 0; })[0] || good[0];
  }

  function personName(r) {
    var n = obj(r).name;
    if (typeof n === 'string') { return n; }
    var first = obj(current(n) || arr(n)[0]);
    if (str(first.text)) { return first.text; }
    return arr(first.given).map(str).concat([str(first.family)]).filter(Boolean).join(' ');
  }

  // The reference's own display text, else the name of what it points at (a role gives its practitioner), else the reference.
  function display(idx, reference) {
    var ref = obj(reference);
    if (str(ref.display)) { return ref.display; }
    var target = resolve(idx, ref);
    if (target) {
      if (target.resourceType === 'PractitionerRole') { return display(idx, target.practitioner); }
      var name = personName(target);
      if (name) { return name; }
    }
    return str(ref.reference);
  }

  function organizationOf(idx, reference) {
    var target = resolve(idx, reference);
    if (target && target.resourceType === 'PractitionerRole') { return display(idx, target.organization); }
    if (target && target.resourceType === 'Organization') { return personName(target); }
    return '';
  }

  function concept(c) {
    var cc = obj(c);
    if (str(cc.text)) { return cc.text; }
    var first = obj(arr(cc.coding)[0]);
    return str(first.display) || str(first.code);
  }

  // Each coding as "code: display", for the places where the code itself matters (procedures, diagnoses).
  function codings(c) {
    return arr(obj(c).coding).map(function (x) {
      var code = str(obj(x).code);
      var text = str(obj(x).display);
      return code && text ? code + ': ' + text : (code || text);
    }).filter(Boolean);
  }

  function tooth(bodySite) {
    return arr(bodySite).map(concept).filter(Boolean).join(', ');
  }

  function day(value) {
    var v = str(value);
    if (!v) { return ''; }
    return clock(v);
  }

  function noteText(r) { return arr(obj(r).note).map(function (n) { return str(obj(n).text); }).filter(Boolean).join(' '); }

  // The referral request itself, as the receiving practice needs it.
  function referralRequest(idx) {
    var requests = all(idx, 'ServiceRequest');
    return obj(requests.filter(function (s) { return arr(s.identifier).some(function (i) { return str(obj(i).system) === 'urn:ohia:referral-id'; }); })[0] || requests[0]);
  }

  function referralOf(idx) {
    var sr = referralRequest(idx);
    var task = all(idx, 'Task').filter(function (t) { return refKey(obj(t.focus).reference) === 'ServiceRequest/' + str(sr.id); })[0] || all(idx, 'Task')[0];
    var patient = resolve(idx, sr.subject) || all(idx, 'Patient')[0] || {};
    var coverage = obj(all(idx, 'Coverage')[0]);
    var guardian = all(idx, 'RelatedPerson')[0];
    var firstProblem = obj(all(idx, 'Condition')[0]);
    return {
      present: !!all(idx, 'ServiceRequest').length,
      patient: personName(patient) || display(idx, sr.subject),
      birthDate: str(patient.birthDate),
      gender: str(patient.gender),
      guardian: guardian ? personName(guardian) + (concept(arr(guardian.relationship)[0]) ? ' (' + concept(arr(guardian.relationship)[0]) + ')' : '') : '',
      from: display(idx, sr.requester),
      fromPractice: organizationOf(idx, sr.requester) || display(idx, obj(task).requester),
      to: display(idx, arr(sr.performer)[0]),
      priority: str(sr.priority),
      seenBy: str(obj(sr.occurrencePeriod).end),
      asked: str(sr.authoredOn) || str(obj(task).authoredOn),
      service: concept(sr.code),
      serviceCodes: codings(sr.code).concat(arr(sr.orderDetail).reduce(function (a, d) { return a.concat(codings(d)); }, [])),
      reasons: arr(sr.reasonCode).reduce(function (a, c) { return a.concat(codings(c).length ? codings(c) : [concept(c)]); }, []).filter(Boolean),
      tooth: tooth(sr.bodySite) || tooth(firstProblem.bodySite),
      taskPresent: !!task,
      taskPoints: !!task && refKey(obj(task.focus).reference) === 'ServiceRequest/' + str(sr.id),
      closed: !!task && refKey(obj(task.focus).reference) === 'ServiceRequest/' + str(sr.id) && str(task.status) === 'completed',
      status: task ? str(task.status) : str(sr.status),
      step: task ? concept(task.businessStatus) : '',
      payer: coverage.payor ? display(idx, arr(coverage.payor)[0]) : '',
      plan: concept(coverage.type) || str(obj(arr(coverage['class'])[0]).name),
      memberId: str(coverage.subscriberId) || str(obj(arr(coverage.identifier)[0]).value),
      coverageStatus: str(coverage.status),
      coverageStart: str(obj(coverage.period).start),
      coverageEnd: str(obj(coverage.period).end),
      subscriber: display(idx, coverage.subscriber),
      relationship: concept(coverage.relationship),
      group: arr(coverage['class']).filter(function (c) { return str(obj(arr(obj(obj(c).type).coding)[0]).code) === 'group'; }).map(function (c) { return str(obj(c).value); })[0] || '',
      email: str(obj(current(arr(patient.telecom).filter(function (t) { return str(obj(t).system) === 'email'; }))).value),
      otherContact: !!(arr(patient.telecom).length || arr(patient.address).length),
      phone: str(obj(current(arr(patient.telecom).filter(function (t) { return str(obj(t).system) === 'phone'; }))).value),
      address: (function (a) { return arr(a.line).map(str).concat([str(a.city), str(a.state), str(a.postalCode)]).filter(Boolean).join(', '); }(obj(current(patient.address)))),
      toPracticeNpi: (function (org) { return arr(obj(org).identifier).filter(function (i) { return str(obj(i).system) === 'http://hl7.org/fhir/sid/us-npi'; }).map(function (i) { return str(obj(i).value); })[0] || ''; }(
        (function (target) { return target && target.resourceType === 'PractitionerRole' ? resolve(idx, target.organization) : target; }(resolve(idx, arr(sr.performer)[0]))))),
      toothNumbers: toothNumbers(sr.bodySite).concat(toothNumbers(firstProblem.bodySite)),
      requested: [obj(sr.code)].concat(arr(sr.orderDetail)).reduce(function (a, c) {
        return a.concat(arr(obj(c).coding).map(function (x) { return { code: str(obj(x).code), text: str(obj(x).display) }; }));
      }, [])
    };
  }

  function payloadOf(receiptId) {
    return fetch('/ode/receipts/' + encodeURIComponent(receiptId) + '/payload', { headers: { 'Authorization': 'Bearer ' + token, 'Accept': 'application/fhir+json' }, cache: 'no-store' })
      .then(function (r) {
        if (r.status === 404) { return null; }
        if (!r.ok) { return failure(r); }
        return r.json();
      });
  }

  // ---------------------------------------------------------------- roles

  var ROLES = ['developer', 'referring', 'ehr', 'practice', 'payer', 'physician', 'family', 'story'];
  var currentRole = 'developer';

  function showRole(name) {
    currentRole = name;
    ROLES.forEach(function (r) {
      $('role-view-' + r).hidden = r !== name;
      $('role-' + r).setAttribute('aria-pressed', r === name ? 'true' : 'false');
    });
    $('story-bar').hidden = name !== 'physician' && !(name === 'family' && familyWho === 'timothy');
    if (name === 'story') { renderStory7(); return; }
    if (!token) { say('Enter the access token first.', true); return; }
    if (name === 'developer') { showView(currentView); }
    if (name === 'referring') { loadOutbox(); }
    if (name === 'ehr') { loadEhr(); }
    if (name === 'practice') { loadInbox(); }
    if (name === 'payer') { loadPaList(); loadPayer(''); }
    if (name === 'physician') { loadStory(); }
    if (name === 'family') { showFamily(familyWho); }
  }

  // ---------------------------------------------------------------- medical practice (EHR): records without FHIR, pushed as 360X

  var ehrOpen = '';
  var EHR_OUTCOME = { delivered: ['Received by the bridge', 'good'], 'rejected-by-target': ['Refused by the bridge', 'hot'], unreachable: ['No answer from the bridge', 'hot'], sending: ['Sent, result not recorded', ''] };

  function clearEhr() {
    ehrOpen = '';
    clear($('ehr-list'));
    clear($('ehr-card'));
    $('ehr-name').textContent = 'Medical practice';
    $('ehr-card').hidden = true;
    $('ehr-empty').hidden = false;
  }

  function getJson(path) { return api(path).then(function (r) { return r.json(); }); }

  function loadEhr() {
    if (!token) { say('Enter the access token first.', true); return Promise.resolve(); }
    say('');
    return getJson('/ode/ehr/referrals').then(function (orders) {
      var host = $('ehr-list');
      clear(host);
      if (!orders.length) {
        var box = el('div', null, 'pad');
        box.appendChild(el('p', 'No records yet.', 'empty'));
        var load = el('button', "Load the practice's records", 'small');
        load.type = 'button';
        load.id = 'ehr-load';
        load.addEventListener('click', function () {
          load.disabled = true;
          say("Loading the practice's records...");
          apiPost('/ode/admin/seed-ehr?useCase=uc08').then(loadEhr).catch(function (e) { load.disabled = false; say(e.message, true); });
        });
        box.appendChild(load);
        host.appendChild(box);
        return;
      }
      var list = el('ul', null, 'work');
      orders.forEach(function (o) {
        var open = el('button', null, 'work-row');
        open.type = 'button';
        open.setAttribute('data-order', o.id);
        if (o.id === ehrOpen) { open.setAttribute('aria-current', 'true'); }
        var top = el('span', null, 'work-top');
        top.appendChild(el('span', o.patient, 'work-who'));
        top.appendChild(el('span', clock(o.ordered_at), 'work-when'));
        open.appendChild(top);
        open.appendChild(el('span', o.title, 'work-what'));
        var foot = el('span', null, 'work-foot');
        if (o.seen_by) { foot.appendChild(chip('See by ' + day(o.seen_by))); }
        var last = o.last_push && EHR_OUTCOME[o.last_push.outcome];
        foot.appendChild(last ? chip(last[0], last[1]) : chip('Not pushed yet', 'calm'));
        foot.appendChild(el('span', 'To ' + o.refer_to, 'work-from'));
        open.appendChild(foot);
        open.addEventListener('click', function () { openEhr(o.id); });
        var li = el('li');
        li.appendChild(open);
        list.appendChild(li);
      });
      host.appendChild(list);
    }).catch(function (e) { clear($('ehr-list')); say(e.message, true); });
  }

  function openEhr(id) {
    ehrOpen = id;
    document.querySelectorAll('#ehr-list .work-row').forEach(function (b) {
      if (b.getAttribute('data-order') === id) { b.setAttribute('aria-current', 'true'); } else { b.removeAttribute('aria-current'); }
    });
    var path = '/ode/ehr/referrals/' + encodeURIComponent(id);
    return Promise.all([getJson(path), getJson(path + '/messages'), getJson('/ode/ehr/bridge'), getJson('/ode/clients')]).then(function (got) {
      if (ehrOpen !== id) { return; }   // another one was opened, or the token was forgotten, meanwhile
      renderEhr(id, got[0], got[1], got[2], got[3]);
    }).catch(function (e) { say(e.message, true); });
  }

  function ehrBlock(host, title) {
    var box = el('section', null, 'block');
    var head = el('div', null, 'block-head');
    head.appendChild(el('h3', title));
    box.appendChild(head);
    var body = el('div', null, 'pad');
    box.appendChild(body);
    host.appendChild(box);
    return body;
  }

  function renderEhr(id, r, messages, bridge, registered) {
    var host = $('ehr-card');
    clear(host);
    $('ehr-empty').hidden = true;
    host.hidden = false;
    $('ehr-name').textContent = r.practice.name;
    var p = r.patient;
    var head = el('div', null, 'patient');
    var names = el('div');
    names.appendChild(el('p', p.family_name + ', ' + p.given_name, 'patient-name'));
    names.appendChild(el('p', 'Chart ' + p.patient_number + '  ·  DOB ' + p.birth_date + '  ·  ' + p.sex, 'patient-sub'));
    names.appendChild(el('p', [p.phone, p.street, p.city + ', ' + p.state + ' ' + p.zip].join('  ·  '), 'patient-contact'));
    head.appendChild(names);
    var strip = el('div', null, 'patient-strip');
    field(strip, 'Order', r.order.id);
    field(strip, 'To be seen by', r.order.seen_by && day(r.order.seen_by));
    head.appendChild(strip);
    host.appendChild(head);
    var panel = el('div', null, 'rec-panel');
    var pad = el('div', null, 'rec-panels');
    pad.appendChild(panel);
    host.appendChild(pad);

    function person(c) { return c.given_name + ' ' + c.family_name + (c.suffix ? ', ' + c.suffix : ''); }
    var order = ehrBlock(panel, 'Referral order');
    order.classList.add('field-grid');
    field(order, 'Ordered by', person(r.clinician));
    field(order, 'Refer to', person(r.recipient) + ', ' + r.recipient_practice.name);
    field(order, 'Ordered', clock(r.order.ordered_at));
    order.parentNode.appendChild(el('p', r.order.reason, 'pad doc-text'));

    ehrPush(ehrBlock(panel, 'Push to the bridge'), id, bridge, registered, messages);
    ehrMessages(panel, messages);

    var note = ehrBlock(panel, 'Visit note, ' + clock(r.document.written_at));
    note.appendChild(el('p', r.document.history, 'doc-text'));
    note.appendChild(el('p', r.document.assessment, 'doc-text ehr-gap'));
    var cols = el('div', null, 'two-col');
    panel.appendChild(cols);
    panelTable(cols, 'Problems', ['Problem', 'ICD-10-CM', 'SNOMED CT', 'Since'], r.problem, function (x) { return [x.name, x.icd10, x.snomed, x.onset]; }, 'None recorded.');
    panelTable(cols, 'Medications', ['Medication', 'RxNorm'], r.medication, function (x) { return [x.name + (x.note ? ' (' + x.note + ')' : ''), x.rxnorm]; }, 'None recorded.');
    panelTable(cols, 'Allergies', ['Allergy'], r.allergy, function (x) { return [x.name]; }, 'Nothing recorded.');
    panelTable(cols, 'Insurance', ['Kind', 'Plan', 'Payer', 'Member id'], r.coverage, function (x) { return [x.kind, x.plan, x.payer, x.member_id]; }, 'None recorded.');
  }

  function ehrPush(body, id, bridge, registered, messages) {
    body.classList.add('out-send');
    body.appendChild(el('p', 'The practice builds a 360X package from this record and pushes it over HTTPS to the bridge, which turns it into FHIR for the dentist. 360X itself uses Direct secure email: this push step is not 360X.', 'muted'));
    var form = el('form', null, 'out-form');
    form.autocomplete = 'off';
    function input(label, inputId, node) {
      var row = el('p', null, 'field');
      var l = el('label', label);
      l.htmlFor = inputId;
      node.id = inputId;
      row.appendChild(l);
      row.appendChild(node);
      return row;
    }
    var select = el('select');
    var own = el('option', "This server's bridge");
    own.value = '';
    select.appendChild(own);
    registered.forEach(function (c) {
      if (c.clientId === bridge.clientId) { return; }
      var o = el('option', c.clientId + ' (a registered partner system)');
      o.value = c.clientId;
      select.appendChild(o);
    });
    form.appendChild(input('Bridge', 'ehr-bridge', select));
    var problem = !bridge.registered ? 'The organizer must register "' + bridge.clientId + '" with this address first.' : !bridge.tokenSet ? 'The organizer has not set the bridge\u2019s token yet, so it will refuse a push.' : '';
    var where = el('p', bridge.url + (problem ? '. ' + problem : ''), problem ? 'message error' : 'muted');
    where.id = 'ehr-where';
    form.appendChild(where);
    var other = el('div');
    var target = el('input');
    target.type = 'text';
    target.spellcheck = false;
    other.appendChild(input('Its address for 360X packages', 'ehr-target', target));
    var bearer = el('input');
    bearer.type = 'password';
    bearer.autocomplete = 'off';
    other.appendChild(input('Its access token (used for this one push, never stored)', 'ehr-bearer', bearer));
    form.appendChild(other);
    var buttons = el('p', null, 'toolbar');
    var go = el('button', 'Push referral');
    go.type = 'submit';
    go.id = 'ehr-push';
    var look = el('button', 'Preview (nothing is sent)', 'secondary');
    look.type = 'button';
    look.id = 'ehr-preview';
    buttons.appendChild(go);
    buttons.appendChild(look);
    form.appendChild(buttons);
    body.appendChild(form);
    var result = el('div', null, 'out-result');
    result.id = 'ehr-result';
    body.appendChild(result);
    function sync() {
      var c = registered.filter(function (x) { return x.clientId === select.value; })[0];
      other.hidden = !c;
      where.hidden = !!c;
      go.disabled = !c && !bridge.registered;
      target.value = c && c.allowedTargetPrefixes.length ? c.allowedTargetPrefixes[0] : '';
    }
    select.addEventListener('change', sync);
    sync();

    function run(button, words, work) {
      go.disabled = true;
      look.disabled = true;
      clear(result);
      result.appendChild(el('p', words, 'muted'));
      return work.then(function (x) { return x.json(); }).catch(function (e) {
        clear(result);
        result.appendChild(el('p', e.message, 'message error'));
      }).then(function (x) { bearer.value = ''; look.disabled = false; go.disabled = !select.value && !bridge.registered; return x; });
    }
    var path = '/ode/ehr/referrals/' + encodeURIComponent(id);
    look.addEventListener('click', function () {
      run(look, 'Building the message...', apiPost(path + '/preview')).then(function (m) {
        if (!m) { return; }
        clear(result);
        result.appendChild(el('p', 'Built from the record, ' + m.packageBytes + ' bytes as a package. Nothing was sent.', 'out-headline'));
        ehrFiles(result, m, true);
      });
    });
    /** The last push that this bridge received, or may have received. */
    function earlier() {
      var to = select.value || bridge.clientId;
      // 500 and above can come from what stands before the bridge, after the bridge received the order
      return messages.filter(function (m) { return m.client_id === to && (m.outcome !== 'rejected-by-target' || m.http_status >= 500); })[0];
    }
    form.addEventListener('submit', function (ev) {
      ev.preventDefault();
      var before = earlier();
      if (!before) { push(); return; }
      clear(result);
      var ask = el('div', null, 'ehr-again');
      ask.id = 'ehr-again';
      ask.setAttribute('role', 'alert');
      ask.appendChild(el('p', (before.outcome === 'delivered' ? 'This bridge already received this order, ' : 'This bridge may already have received this order, ') + clock(before.created_at) +
        '. Pushing it again replaces the referral that the dentist has. Push it again?', 'out-headline'));
      var row = el('p', null, 'toolbar');
      var yes = el('button', 'Push again');
      yes.type = 'button';
      yes.id = 'ehr-push-again';
      yes.addEventListener('click', push);
      var no = el('button', 'Do not push', 'secondary');
      no.type = 'button';
      no.id = 'ehr-push-not';
      no.addEventListener('click', function () { clear(result); go.focus(); });
      row.appendChild(yes);
      row.appendChild(no);
      ask.appendChild(row);
      result.appendChild(ask);
      no.focus();
    });
    select.addEventListener('change', function () { clear(result); });

    function push() {
      var request = select.value ? { clientId: select.value, targetUrl: target.value.trim(), bearerToken: bearer.value } : {};
      run(go, 'Building the package and pushing it...', apiPost(path + '/push', request)).then(function (m) {
        if (ehrOpen !== id) { return; }
        if (m) { openEhr(id).then(loadEhr); return; }   // the new message is the first in the list of sent messages
        // The answer was lost, and the order may be on its way. The error stays on the page; the next push has to ask.
        getJson(path + '/messages').then(function (now) { messages = now; }, function () {
          messages = [{ client_id: request.clientId || bridge.clientId, outcome: 'sending', created_at: new Date().toISOString() }].concat(messages);
        });
      });
    }
  }

  /** The two parts of the package, readable. */
  function ehrFiles(host, m, open) {
    [['HL7 v2 order (OMG^O19)', m.hl7v2.replace(/\r/g, '\n')], ['C-CDA document', m.document]].forEach(function (f, i) {
      var d = el('details', null, 'out-more');
      d.open = open && i === 0;
      d.appendChild(el('summary', f[0]));
      d.appendChild(el('pre', f[1], 'raw'));
      host.appendChild(d);
    });
  }

  function ehrMessages(host, messages) {
    var body = ehrBlock(host, 'Messages sent');
    body.id = 'ehr-messages';
    if (!messages.length) { body.appendChild(el('p', 'Nothing was sent for this order.', 'empty')); return; }
    messages.forEach(function (m, i) {
      var words = EHR_OUTCOME[m.outcome];
      var box = el('div', null, 'out-status');
      box.setAttribute('data-outcome', m.outcome);
      box.appendChild(el('p', words[0] + ', ' + clock(m.created_at), 'out-headline' + (m.outcome === 'delivered' || m.outcome === 'sending' ? '' : ' bad')));
      var a = m.answer && typeof m.answer === 'object' ? m.answer : {};
      var steps = el('ul', null, 'steps');
      if (m.outcome === 'delivered') {
        steps.appendChild(stepLine(a.file || a.task_id ? 'pass' : 'none', a.file ? 'The bridge wrote the FHIR file ' + a.file
          : a.task_id ? 'The bridge stored the referral on its FHIR server: Task/' + String(a.task_id).replace(/^Task\//, '') : 'The bridge named no FHIR record', ''));
      } else {
        steps.appendChild(stepLine('fail', (m.http_status ? 'Answer ' + m.http_status : 'No answer'), a.detail ? String(a.detail) : typeof m.answer === 'string' && m.answer ? m.answer : m.error || ''));
      }
      if (m.outcome === 'unreachable') { steps.appendChild(stepLine('none', 'The bridge may still have received it. Ask before you push again.', '')); }
      if (m.outcome === 'delivered' && m.error) { steps.appendChild(stepLine('none', m.error, '')); }
      box.appendChild(steps);
      if (m.outcome === 'delivered' && arr(a.loss_notes).length) {
        box.appendChild(el('p', 'Notes from the bridge', 'field-label ehr-gap'));
        var notes = el('ul', null, 'steps ehr-notes');
        arr(a.loss_notes).forEach(function (n) { notes.appendChild(stepLine('none', String(n), '')); });
        box.appendChild(notes);
      }
      var tech = el('details', null, 'out-more ehr-tech');
      tech.open = m.outcome === 'unreachable';     // a wrong address is a likely cause
      tech.appendChild(el('summary', 'Technical details'));
      tech.appendChild(el('p', 'Sent to ' + m.client_id + ' at ' + m.target_url + '. Message number ' + m.control_id + '.', 'muted step-detail'));
      box.appendChild(tech);
      ehrFiles(box, m, false);
      body.appendChild(box);
      if (i === 0 && messages.length > 1) { body.appendChild(el('p', 'Earlier', 'field-label ehr-gap')); }
    });
  }

  // Opens one received exchange in the developer's view, from any other view.
  function showExchange(receiptId) {
    showRole('developer');
    showView('received');
    showDetail(receiptId);
    $('detail-card').scrollIntoView();
  }

  // ---------------------------------------------------------------- developer: checks for one received referral

  function checkLine(state, text, detail) {
    var li = el('li');
    li.appendChild(badge(state === 'pass' ? 'pass' : state === 'fail' ? 'fail' : state === 'wait' ? 'waiting' : 'not checked',
      state === 'pass' ? 'ok' : state === 'fail' ? 'bad' : 'warn'));
    li.appendChild(el('span', ' ' + text, 'check-name'));
    if (detail) { li.appendChild(el('span', ' ' + detail, 'muted')); }
    return li;
  }

  function loadChecks(r, host) {
    var uc07 = r.useCase === 'uc07';
    Promise.all([
      payloadOf(r.id),
      uc07 ? api('/ode/payer/notifications?limit=100&referralId=' + encodeURIComponent(r.referralId || '')).then(function (x) { return x.json(); }) : Promise.resolve([])
    ]).then(function (got) {
      var payload = got[0];
      var notices = got[1].filter(function (n) { return n.receiptId === r.id; });
      var ref = payload ? referralOf(indexBundle(payload)) : null;
      var unknown = 'unknown';
      var saved = r.objects.filter(function (o) { return o.status === 'saved'; }).length;
      var pending = r.state === 'pending';
      clear(host);
      host.appendChild(checkLine(r.accepted ? 'pass' : 'fail', 'The Bundle was stored', r.hapiEntries + ' entries'));
      host.appendChild(checkLine(!ref ? unknown : ref.present ? 'pass' : 'fail', 'It carries a referral request (ServiceRequest)'));
      host.appendChild(checkLine(r.referralId ? 'pass' : 'fail', 'The referral has a referral id', r.referralId || ''));
      host.appendChild(checkLine(!ref ? unknown : ref.taskPoints ? 'pass' : 'fail', 'A Task tracks the referral and points at it',
        ref && ref.taskPresent && !ref.taskPoints ? 'a Task is present but its focus is not the referral' : ''));
      host.appendChild(checkLine(r.manifestId ? 'pass' : 'fail', 'It carries a list of its attachments (ARex manifest)', r.manifestId || ''));
      // this server's own sample was copied in by an organizer: no sender was called, so the callback is not judged
      var local = r.findings.some(function (x) { return x.code === 'SAMPLE_LOADED_LOCALLY'; });
      host.appendChild(checkLine(local ? unknown : pending ? 'wait' : (r.state === 'complete' && !r.stoppedBecause && r.steps.length ? 'pass' : 'fail'),
        'The attachments could be asked for from the sender', local ? 'this server\u2019s own sample: no sender was called' : pending ? 'still running' : (r.stoppedBecause || '')));
      host.appendChild(checkLine(pending ? 'wait' : (r.objects.length && saved === r.objects.length ? 'pass' : 'fail'),
        'Every attachment arrived and matches its checksum', saved + ' of ' + r.objects.length));
      if (uc07) {
        host.appendChild(checkLine(!payload ? unknown : notices.length ? 'pass' : 'fail', 'It carries the notice to the dental plan',
          notices.length ? 'to ' + (notices[0].notification.recipient || '') : ''));
      }
      if (!payload) {
        host.appendChild(el('li', 'Some checks could not be made: this referral was received before the server kept payloads.', 'muted'));
      }
    }).catch(function (e) {
      clear(host);
      host.appendChild(el('li', e.message, 'message error'));
    });
  }

  // ---------------------------------------------------------------- developer: everything in and out

  function loadLog() {
    return Promise.all([
      api('/ode/receipts?limit=100').then(function (r) { return r.json(); }),
      api('/ode/sends?limit=100').then(function (r) { return r.json(); })
    ]).then(function (got) {
      var rows = got[0].map(function (r) { return { at: r.receivedAt, received: r }; })
        .concat(got[1].map(function (s) { return { at: s.at, sent: s }; }));
      rows.sort(function (a, b) { return new Date(b.at).getTime() - new Date(a.at).getTime(); });
      var host = $('log-list');
      clear(host);
      if (!rows.length) { host.appendChild(el('p', 'Nothing received or sent yet.', 'empty')); return; }
      var table = el('table');
      var head = el('tr');
      ['When', 'Direction', 'Use case', 'What', 'Other party', 'Result', ''].forEach(function (h) { head.appendChild(el('th', h)); });
      table.appendChild(head);
      rows.forEach(function (x) {
        var row = el('tr');
        var r = x.received;
        var s = x.sent;
        row.appendChild(el('td', shortTime(x.at)));
        var dir = el('td');
        dir.appendChild(el('span', r ? 'In' : 'Out', r ? 'dir in' : 'dir out'));
        row.appendChild(dir);
        row.appendChild(el('td', useCaseLabel((r || s).useCase)));
        row.appendChild(el('td', 'Referral ' + ((r || s).referralId || '(no id)'), 'mono'));
        row.appendChild(el('td', r ? (r.sender || '(not known)') : s.clientId + ' at ' + s.targetBaseUrl, 'mono'));
        var result = el('td');
        if (r) {
          var saved = r.objects.filter(function (o) { return o.status === 'saved'; }).length;
          result.appendChild(badge(r.state === 'pending' ? 'pulling images' : r.state === 'complete' ? 'stored' : r.state, r.state === 'complete' ? 'ok' : r.state === 'pending' ? 'warn' : 'bad'));
          result.appendChild(el('span', ' ' + r.hapiEntries + ' entries, ' + saved + ' of ' + r.objects.length + ' attachments, ' + r.findings.length + ' finding(s)'));
        } else {
          result.appendChild(badge(s.outcome, s.outcome === 'delivered' ? 'ok' : 'bad'));
          result.appendChild(el('span', s.targetStatus > 0 ? ' answered ' + s.targetStatus : ' no answer'));
        }
        row.appendChild(result);
        var cell = el('td');
        var open = el('button', 'Open', 'link');
        open.type = 'button';
        open.addEventListener('click', function () {
          if (r) { showExchange(r.id); } else { showView('sent'); showSentImages(s); }
        });
        cell.appendChild(open);
        row.appendChild(cell);
        table.appendChild(row);
      });
      host.appendChild(table);
    }).catch(function (e) { say(e.message, true); });
  }

  // ---------------------------------------------------------------- receiving practice: the worklist

  var openReceipt = '';

  function chip(text, kind) { return el('span', text, 'chip' + (kind ? ' ' + kind : '')); }

  function priorityKind(p) { return p === 'routine' ? 'calm' : (p === 'urgent' || p === 'asap' || p === 'stat' ? 'hot' : ''); }

  function clock(iso) {
    // a date with no time is shown as that calendar day, never shifted by the reader's time zone
    var only = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(iso));
    if (only) { return new Date(Number(only[1]), Number(only[2]) - 1, Number(only[3])).toLocaleDateString(undefined, { month: 'short', day: 'numeric', year: 'numeric' }); }
    var d = new Date(iso);
    if (isNaN(d.getTime())) { return String(iso); }
    return d.toLocaleDateString(undefined, { month: 'short', day: 'numeric' }) + ', ' + d.toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' });
  }

  function markOpenRow() {
    Array.prototype.forEach.call(document.querySelectorAll('#inbox button.work-row, #bridge-inbox button.work-row'), function (b) {
      b.setAttribute('aria-current', b.getAttribute('data-receipt') === openReceipt ? 'true' : 'false');
    });
  }

  // Referrals that came as 360X, as a C-CDA alone or as an HL7 v2 message alone: the bridge stored them on the FHIR server, so there is no receipt for them.
  function bridgeStatus(f) {
    return f.status === 'requested' || f.status === 'received' ? ['New', 'calm'] : [f.step || f.status, f.status === 'accepted' ? 'good' : ''];
  }

  function loadBridgeInbox() {
    var host = $('bridge-inbox');
    var asked = token;
    return getJson('/ode/bridge/referrals').then(function (got) {
      if (token !== asked) { return; }        // the token was forgotten meanwhile
      clear(host);
      if (!got.referrals.length) { return; }
      host.appendChild(el('p', got.referrals.length + ' through the 360X bridge, newest first', 'work-count'));
      var list = el('ul', null, 'work');
      got.referrals.forEach(function (f) {
        var li = el('li');
        var open = el('button', null, 'work-row');
        open.type = 'button';
        open.setAttribute('data-receipt', 'bridge:' + f.taskId);
        var top = el('span', null, 'work-top');
        top.appendChild(el('span', f.patient || 'Referral ' + f.number, 'work-who'));
        top.appendChild(el('span', clock(f.receivedAt), 'work-when'));
        open.appendChild(top);
        open.appendChild(el('span', f.service || 'No service named', 'work-what'));
        var foot = el('span', null, 'work-foot');
        var state = bridgeStatus(f);
        foot.appendChild(chip(state[0], state[1]));
        if (f.seenBy) { foot.appendChild(chip('See by ' + day(f.seenBy))); }
        foot.appendChild(el('span', f.number + (f.from ? ', ' + f.from : ''), 'work-from'));
        open.appendChild(foot);
        open.addEventListener('click', function () { openBridgeReferral(f.taskId); });
        li.appendChild(open);
        list.appendChild(li);
      });
      host.appendChild(list);
      markOpenRow();
    }).catch(function (e) {
      clear(host);
      host.appendChild(el('p', 'The referrals from the 360X bridge could not be read. ' + e.message, 'empty pad'));
    });
  }

  function openBridgeReferral(taskId) {
    say('Opening the record...');
    openReceipt = 'bridge:' + taskId;
    return getJson('/ode/bridge/referrals/' + encodeURIComponent(taskId)).then(function (got) {
      if (openReceipt !== 'bridge:' + taskId) { return; }        // another one was opened meanwhile
      var f = got.referral;
      renderChart({ id: 'bridge:' + taskId, bridge: f, receivedAt: f.receivedAt, referralId: f.number, objects: [], state: 'complete' }, got.bundle);
      say('');
    }).catch(function (e) { say(e.message, true); });
  }

  // The dentist's answer. The server tells the bridge, which makes the 360X message for the doctor, and changes the referral's Task.
  function acceptBar(f) {
    var bar = el('div', null, 'answer-bar');
    bar.id = 'bridge-answer';
    var state = bridgeStatus(f);
    bar.appendChild(chip(state[0], state[1]));
    if (!f.canAccept) { bar.appendChild(el('span', f.note)); return bar; }
    bar.appendChild(el('span', 'The doctor is waiting for an answer.'));
    var b = el('button', 'Accept referral');
    b.type = 'button';
    b.id = 'bridge-accept';
    b.addEventListener('click', function () {
      b.disabled = true;
      say('Accepting...');
      apiPost('/ode/bridge/referrals/' + encodeURIComponent(f.taskId) + '/accept').then(function () {
        return Promise.all([loadBridgeInbox(), openReceipt === 'bridge:' + f.taskId ? openBridgeReferral(f.taskId) : null]);
      }).then(function () { say('Referral ' + f.number + ' is accepted. The bridge has made the answer for the doctor.'); })
        .catch(function (e) { b.disabled = false; say(e.message, true); });
    });
    bar.appendChild(b);
    return bar;
  }

  function loadInbox() {
    loadBridgeInbox();
    say('Loading referrals...');
    return api('/ode/receipts?limit=30').then(function (r) { return r.json(); }).then(function (receipts) {
      return Promise.all(receipts.map(function (r) {
        return payloadOf(r.id).catch(function () { return null; }).then(function (p) { return { receipt: r, referral: p ? referralOf(indexBundle(p)) : null }; });
      }));
    }).then(function (rows) {
      return api('/ode/hie/routes?limit=200').then(function (r) { return r.json(); }).catch(function () { return []; }).then(function (routes) {
        var by = Object.create(null);
        routes.forEach(function (x) { if (x.receiptId) { by[x.receiptId] = x; } });
        rows.forEach(function (x) { x.route = by[x.receipt.id] || null; });
        return rows;
      });
    }).then(function (everything) {
      // a closed referral is the treating practice's report back: it belongs to the referring practice's workspace
      var items = everything.filter(function (x) { return !(x.referral && x.referral.closed); });
      var host = $('inbox');
      clear(host);
      say('');
      if (!items.length) { host.appendChild(el('p', 'No referrals have been received as FHIR.', 'empty pad')); return; }
      host.appendChild(el('p', items.length + ' received, newest first', 'work-count'));
      var list = el('ul', null, 'work');
      items.forEach(function (x) {
        var r = x.receipt;
        var f = x.referral;
        var li = el('li');
        var open = el('button', null, 'work-row');
        open.type = 'button';
        open.setAttribute('data-receipt', r.id);
        var top = el('span', null, 'work-top');
        top.appendChild(el('span', f && f.patient ? f.patient : 'Referral ' + (r.referralId || ''), 'work-who'));
        top.appendChild(el('span', clock(r.receivedAt), 'work-when'));
        open.appendChild(top);
        if (f) {
          open.appendChild(el('span', f.service || 'No service named', 'work-what'));
          var foot = el('span', null, 'work-foot');
          if (f.priority) { foot.appendChild(chip(f.priority, priorityKind(f.priority))); }
          if (f.seenBy) { foot.appendChild(chip('See by ' + day(f.seenBy))); }
          if (f.tooth) { foot.appendChild(chip('Tooth ' + shortTooth(f.tooth))); }
          if (x.route && x.route.kind === 'records') { foot.appendChild(chip('Medical records ahead of the visit', 'good')); }
          foot.appendChild(el('span', f.from || 'Unnamed sender', 'work-from'));
          open.appendChild(foot);
        } else {
          open.appendChild(el('span', 'Received before referral contents were kept. Only the exchange record is available.', 'work-what'));
        }
        open.addEventListener('click', function () { openChart(r.id); });
        li.appendChild(open);
        list.appendChild(li);
      });
      host.appendChild(list);
      markOpenRow();
    }).catch(function (e) { say(e.message, true); });
  }

  // ---------------------------------------------------------------- receiving practice: the patient record

  var TOOTH_SYSTEM = 'ADAUniversalToothDesignationSystem';
  var SVG = 'http://www.w3.org/2000/svg';

  // The permanent teeth named by a body site, as Universal numbers 1 to 32. Anything else is ignored here and still shown as text.
  function toothNumbers(bodySite) {
    var out = [];
    arr(bodySite).forEach(function (b) {
      arr(obj(b).coding).forEach(function (c) {
        var code = str(obj(c).code);
        if (str(obj(c).system).indexOf(TOOTH_SYSTEM) >= 0 && /^([1-9]|[12][0-9]|3[0-2])$/.test(code)) { out.push(Number(code)); }
      });
    });
    return out;
  }

  function shortTooth(text) {
    var m = /#\s?(\d{1,2}|[A-T])\b/.exec(text);
    return m ? '#' + m[1] : text;
  }

  function age(birthDate) {
    var m = /^(\d{4})-(\d{2})-(\d{2})/.exec(birthDate);
    if (!m) { return ''; }
    var now = new Date();
    var years = now.getFullYear() - Number(m[1]);
    if (now.getMonth() + 1 < Number(m[2]) || (now.getMonth() + 1 === Number(m[2]) && now.getDate() < Number(m[3]))) { years--; }
    return years >= 0 && years < 130 ? String(years) : '';
  }

  function svgEl(name, attrs, text) {
    var e = document.createElementNS(SVG, name);
    Object.keys(attrs || {}).forEach(function (k) { e.setAttribute(k, String(attrs[k])); });
    if (text !== undefined) { e.textContent = String(text); }
    return e;
  }

  // A plain chart of the 32 permanent teeth in Universal numbering: upper 1 to 16, lower 32 to 17, as seen facing the patient.
  // `marks` maps a tooth number to { referred: boolean, notes: [text] }.
  function toothChart(marks) {
    var W = 36, GAP = 3, PAD = 8, MID = 10;
    var width = PAD * 2 + 16 * W + 15 * GAP + MID;
    var svg = svgEl('svg', { viewBox: '0 0 ' + width + ' 190', role: 'img', 'class': 'teeth' });
    svg.appendChild(svgEl('title', {}, 'Tooth chart, Universal numbering'));
    function crownWidth(position) { return position <= 2 || position >= 13 ? 32 : (position <= 4 || position >= 11 ? 26 : 22); }
    function draw(number, column, upper) {
      var x = PAD + column * (W + GAP) + (column >= 8 ? MID : 0);
      var cw = crownWidth(column);
      var cx = x + W / 2;
      var mark = marks[number];
      var g = svgEl('g', { 'class': 'tooth' + (mark ? (mark.referred ? ' referred' : ' noted') : '') });
      g.appendChild(svgEl('title', {}, 'Tooth ' + number + (mark ? ': ' + (mark.referred ? 'referred. ' : '') + mark.notes.join('; ') : '')));
      var crownY = upper ? 58 : 100;
      var rootTip = upper ? 22 : 168;
      var rootBase = upper ? 60 : 130;
      g.appendChild(svgEl('polygon', { points: (cx - cw / 2 + 4) + ',' + rootBase + ' ' + (cx + cw / 2 - 4) + ',' + rootBase + ' ' + (cx + 3) + ',' + rootTip + ' ' + (cx - 3) + ',' + rootTip, 'class': 'root' }));
      g.appendChild(svgEl('rect', { x: cx - cw / 2, y: crownY, width: cw, height: 32, rx: 8, ry: 9, 'class': 'crown' }));
      g.appendChild(svgEl('text', { x: cx, y: upper ? 14 : 186, 'text-anchor': 'middle' }, number));
      svg.appendChild(g);
    }
    for (var i = 0; i < 16; i++) { draw(i + 1, i, true); draw(32 - i, i, false); }
    svg.appendChild(svgEl('line', { x1: PAD, y1: 95, x2: width - PAD, y2: 95, 'class': 'teeth-line' }));
    svg.appendChild(svgEl('line', { x1: width / 2, y1: 20, x2: width / 2, y2: 170, 'class': 'teeth-line' }));
    return svg;
  }

  function panelTable(host, title, headers, items, cells, none) {
    var box = el('section', null, 'block');
    var head = el('div', null, 'block-head');
    head.appendChild(el('h3', title));
    head.appendChild(el('span', String(items.length), 'count'));
    box.appendChild(head);
    if (!items.length) { box.appendChild(el('p', none, 'empty pad')); host.appendChild(box); return; }
    var wrap = el('div', null, 'scroll');
    var table = el('table', null, 'grid');
    var tr = el('tr');
    headers.forEach(function (h) { tr.appendChild(el('th', h)); });
    table.appendChild(tr);
    items.forEach(function (item) {
      var row = el('tr');
      cells(item).forEach(function (c) {
        var td = el('td');
        if (c && typeof c === 'object' && c.nodeType) { td.appendChild(c); } else { td.textContent = c === null || c === undefined ? '' : String(c); }
        if (td.textContent.length > 60) { td.className = 'long'; }
        row.appendChild(td);
      });
      table.appendChild(row);
    });
    wrap.appendChild(table);
    box.appendChild(wrap);
    host.appendChild(box);
  }

  function coded(c) {
    var first = obj(arr(obj(c).coding)[0]);
    var span = el('span');
    if (str(first.code)) { span.appendChild(el('span', first.code, 'code')); }
    span.appendChild(el('span', (str(first.code) ? ' ' : '') + (str(first.display) || str(obj(c).text))));
    return span;
  }

  // A note sent inline as text/plain is shown as text. Anything else is named but not opened here.
  function inlineText(attachment) {
    var a = obj(attachment);
    if (str(a.contentType).split(';')[0] !== 'text/plain' || !str(a.data)) { return ''; }
    try {
      var raw = window.atob(a.data.replace(/\s+/g, ''));
      var bytes = new Uint8Array(raw.length);
      for (var i = 0; i < raw.length; i++) { bytes[i] = raw.charCodeAt(i); }
      return new TextDecoder('utf-8').decode(bytes);
    } catch (e) { return ''; }
  }

  function isImageEntry(d) {
    return arr(obj(obj(d).meta).profile).some(function (p) { return str(p).indexOf('arex-content-entry') >= 0; });
  }

  function openChart(receiptId) {
    say('Opening the record...');
    openReceipt = receiptId;
    Promise.all([
      api('/ode/receipts/' + encodeURIComponent(receiptId)).then(function (r) { return r.json(); }),
      payloadOf(receiptId)
    ]).then(function (got) { if (openReceipt === receiptId) { renderChart(got[0], got[1]); say(''); } }).catch(function (e) { say(e.message, true); });
  }

  function field(host, label, value) {
    var box = el('div', null, 'field-cell');
    box.appendChild(el('span', label, 'field-label'));
    box.appendChild(el('span', value || '—', 'field-value'));
    host.appendChild(box);
    return box;
  }

  function renderChart(r, payload) {
    releaseBlobs('practice');
    openReceipt = r.id;
    markOpenRow();
    $('chart-card').hidden = false;
    $('chart-empty').hidden = true;
    var host = $('chart');
    clear(host);

    if (!payload) {
      host.appendChild(el('p', 'This referral was received before the server kept referral contents, so there is no record to show. The exchange record is still available.', 'blank'));
      host.appendChild(exchangeButton(r.id));
      return;
    }
    var idx = indexBundle(payload);
    var f = referralOf(idx);
    var source = f.fromPractice || f.from || 'the sender';

    // ---- patient header
    var head = el('div', null, 'patient');
    var id = el('div', null, 'patient-id');
    id.appendChild(el('span', (f.patient || '?').split(/\s+/).map(function (w) { return w.charAt(0); }).join('').slice(0, 2).toUpperCase(), 'avatar'));
    var names = el('div');
    names.appendChild(el('p', f.patient || 'Patient not named', 'patient-name'));
    var yrs = age(f.birthDate);
    names.appendChild(el('p', [f.birthDate ? 'DOB ' + f.birthDate : '', yrs ? yrs + ' yrs' : '', f.gender].filter(Boolean).join('  ·  '), 'patient-sub'));
    if (f.phone || f.address) { names.appendChild(el('p', [f.phone, f.address].filter(Boolean).join('  ·  '), 'patient-contact')); }
    else if (f.otherContact) { names.appendChild(el('p', ['No current phone or address in the patient\'s data', f.email].filter(Boolean).join('  ·  '), 'patient-contact')); }
    id.appendChild(names);
    head.appendChild(id);
    var strip = el('div', null, 'patient-strip');
    if (f.guardian) { field(strip, 'Responsible party', f.guardian); }
    field(strip, 'Primary insurance', f.payer || f.plan);
    field(strip, 'Subscriber ID', f.memberId);
    field(strip, 'Referred by', f.from);
    field(strip, 'Referred for', f.tooth ? 'Tooth ' + shortTooth(f.tooth) : '');
    head.appendChild(strip);
    host.appendChild(head);
    if (r.bridge) { host.appendChild(acceptBar(r.bridge)); }

    // ---- tabs
    var problems = all(idx, 'Condition');
    var findings = all(idx, 'Observation');
    var done = all(idx, 'Procedure');
    var reports = all(idx, 'DiagnosticReport');
    var meds = all(idx, 'MedicationStatement').concat(all(idx, 'MedicationRequest'));
    var allergies = all(idx, 'AllergyIntolerance');
    var flags = all(idx, 'Flag');
    var docs = all(idx, 'DocumentReference').filter(function (d) { return !isImageEntry(d); });
    var pictures = r.objects.filter(function (o) { return o.viewable && o.fileKey; });
    var imageEntries = r.objects.filter(isImageObject);
    var attached = r.objects.filter(function (o) { return !isImageObject(o); });

    var tabs = el('div', null, 'rec-tabs');
    tabs.setAttribute('role', 'tablist');
    var panels = el('div', null, 'rec-panels');
    var names2 = [];
    function tab(key, label, count) {
      var b = el('button', null, 'rec-tab');
      b.type = 'button';
      b.id = 'rec-tab-' + key;
      b.setAttribute('role', 'tab');
      b.appendChild(el('span', label));
      if (count !== undefined) { b.appendChild(el('span', String(count), 'count')); }
      var p = el('div', null, 'rec-panel');
      p.id = 'rec-panel-' + key;
      p.setAttribute('role', 'tabpanel');
      names2.push(key);
      b.addEventListener('click', function () { pick(key); });
      tabs.appendChild(b);
      panels.appendChild(p);
      return p;
    }
    function pick(key) {
      names2.forEach(function (n) {
        $('rec-panel-' + n).hidden = n !== key;
        $('rec-tab-' + n).setAttribute('aria-selected', n === key ? 'true' : 'false');
      });
    }
    var pReferral = tab('referral', 'Referral');
    var pClinical = tab('clinical', 'Clinical', problems.length + findings.length + done.length + reports.length);
    var pMeds = tab('meds', 'Medications & allergies', meds.length + allergies.length);
    var pDocs = tab('docs', 'Documents', docs.length + attached.length);
    var pImages = tab('images', 'Imaging', imageEntries.length);
    var pPlan = tab('plan', 'Plan\u2019s record');
    var planAsked = false;
    tabs.lastChild.addEventListener('click', function () { if (!planAsked) { planAsked = true; loadPlanRecord(pPlan, f); } });
    var pAuth = tab('auth', 'Authorization');
    var authAsked = false;
    tabs.lastChild.addEventListener('click', function () { if (!authAsked) { authAsked = true; loadAuthorization(pAuth, idx, f, r); } });
    if (r.useCase === 'uc07') {
      var pDesk = tab('desk', 'Eligibility & consent');
      var deskAsked = false;
      tabs.lastChild.addEventListener('click', function () { if (!deskAsked) { deskAsked = true; loadDesk(pDesk, idx); } });
      var pBilling = tab('billing', 'Billing');
      var billAsked = false;
      tabs.lastChild.addEventListener('click', function () { if (!billAsked) { billAsked = true; loadBilling(pBilling, idx); } });
    }
    var alerts = el('div', null, 'alerts');
    alerts.appendChild(el('span', 'Medical alerts', 'alerts-label'));
    problems.filter(function (c) { return arr(c.category).some(function (k) { return arr(obj(k).coding).some(function (x) { return str(obj(x).code) === 'problem-list-item'; }); }); })
      .forEach(function (c) { alerts.appendChild(chip('Medical history: ' + (str(obj(c.code).text) || concept(c.code)), 'hot')); });
    flags.forEach(function (x) { alerts.appendChild(chip(concept(x.code) || 'Alert', 'hot')); });
    allergies.forEach(function (a) { alerts.appendChild(/^no known/i.test(concept(a.code)) ? chip(concept(a.code), 'plain') : chip('Allergy: ' + concept(a.code), 'hot')); });
    if (!allergies.length) { alerts.appendChild(chip('Allergies: not sent', 'plain')); }
    alerts.appendChild(chip(meds.length ? 'Medications: ' + meds.length : 'Medications: not sent', 'plain'));
    if (f.guardian) { alerts.appendChild(chip('Minor or dependent: consent from ' + f.guardian.replace(/\s*\(.*$/, ''), 'calm')); }
    host.appendChild(alerts);
    host.appendChild(tabs);
    var clinicalCount = problems.length + findings.length + done.length + reports.length + meds.length + allergies.length + flags.length;
    var gain = el('p', null, 'provenance');
    gain.appendChild(el('strong', 'Arrived electronically from ' + source + ', ' + clock(r.receivedAt) + '. '));
    gain.appendChild(el('span', 'Referral, ' + (all(idx, 'Coverage').length ? 'insurance, ' : '') + clinicalCount + ' clinical entries, ' + (docs.length + attached.filter(function (o) { return o.status === 'saved'; }).length) + ' document(s) and ' + pictures.length + ' image(s) came ready to file. Nothing on this record was typed in at this practice.'));
    host.appendChild(gain);
    var strip = el('div', null, 'route-strip');
    strip.hidden = true;
    host.appendChild(strip);
    if (!r.bridge) { loadRouteStrip(strip, r.id); }
    host.appendChild(panels);

    // ---- Referral
    panelTable(pReferral, 'Requested treatment', ['Code', 'Description', 'Tooth', 'Referring provider', 'Status'], f.requested, function (p) {
      return [p.code ? el('span', p.code, 'code') : '', p.text, f.tooth ? shortTooth(f.tooth) : '', f.from, chip('Referred in', 'calm')];
    }, f.service || 'No procedure was named.');
    if (f.requested.length && f.service) { pReferral.lastChild.appendChild(el('p', f.service, 'pane-foot')); }

    var cols = el('div', null, 'two-col');
    var left = el('section', null, 'block');
    var lh = el('div', null, 'block-head');
    lh.appendChild(el('h3', 'Referral'));
    if (f.priority) { lh.appendChild(chip(f.priority, priorityKind(f.priority))); }
    if (f.seenBy) { lh.appendChild(chip('See by ' + day(f.seenBy))); }
    left.appendChild(lh);
    var dl = el('dl', null, 'facts pad');
    dl.appendChild(el('dt', 'Reason (diagnosis)'));
    var why = el('dd');
    if (!f.reasons.length) { why.textContent = '(none)'; }
    f.reasons.forEach(function (c) {
      var line = el('div');
      var cut = c.indexOf(': ');
      if (cut > 0) { line.appendChild(el('span', c.slice(0, cut), 'code')); line.appendChild(el('span', ' ' + c.slice(cut + 2))); } else { line.textContent = c; }
      why.appendChild(line);
    });
    dl.appendChild(why);
    fact(dl, 'Tooth', f.tooth);
    fact(dl, 'Referring provider', [f.from, f.fromPractice].filter(Boolean).join(', '));
    fact(dl, 'Referred to', f.to);
    fact(dl, 'Date written', day(f.asked));
    fact(dl, 'Received', shortTime(r.receivedAt));
    fact(dl, 'Referral ID', r.referralId);
    fact(dl, 'Referral status', [f.status, f.step].filter(Boolean).join(' · '));
    left.appendChild(dl);
    var actions = el('p', null, 'row pad');
    if (!r.bridge) { actions.appendChild(exchangeButton(r.id)); }
    left.appendChild(actions);
    cols.appendChild(left);

    var right = el('section', null, 'block');
    var rh = el('div', null, 'block-head');
    rh.appendChild(el('h3', 'Insurance'));
    if (f.coverageStatus) { rh.appendChild(chip(f.coverageStatus, f.coverageStatus === 'active' ? 'good' : 'hot')); }
    right.appendChild(rh);
    var dl2 = el('dl', null, 'facts pad');
    fact(dl2, 'Carrier', f.payer);
    fact(dl2, 'Plan', f.plan);
    fact(dl2, 'Subscriber', [f.subscriber, f.relationship ? '(' + f.relationship + ')' : ''].filter(Boolean).join(' '));
    fact(dl2, 'Subscriber ID', f.memberId);
    if (f.group) { fact(dl2, 'Group', f.group); }
    fact(dl2, 'Effective', [f.coverageStart, f.coverageEnd].filter(Boolean).join(' to '));
    right.appendChild(dl2);
    right.appendChild(el('p', 'As the referring practice recorded it. Eligibility has not been re-checked with the carrier from here.', 'pane-foot'));
    cols.appendChild(right);
    pReferral.appendChild(cols);
    if (r.bridge) {          // free text that 360X carries, and what the bridge could not read: the dentist has to see both
      notesBlock('bridge-doctor-notes', 'Notes from the referring practice', obj(all(idx, 'ServiceRequest')[0]).note);
      notesBlock('bridge-notes', 'What the bridge tells you', obj(all(idx, 'Task')[0]).note);
    }
    function notesBlock(id, title, notes) {
      var said = arr(notes).map(function (n) { return str(obj(n).text); }).filter(Boolean);
      if (!said.length) { return; }
      var box = el('section', null, 'block');
      box.id = id;
      var bh = el('div', null, 'block-head');
      bh.appendChild(el('h3', title));
      box.appendChild(bh);
      said.forEach(function (t) { box.appendChild(el('p', t, 'doc-text pad')); });
      pReferral.appendChild(box);
    }

    // ---- Clinical
    var marks = {};
    function mark(numbers, note, referred) {
      numbers.forEach(function (n) {
        if (!marks[n]) { marks[n] = { referred: false, notes: [] }; }
        if (referred) { marks[n].referred = true; }
        if (note) { marks[n].notes.push(note); }
      });
    }
    var sr = obj(all(idx, 'ServiceRequest')[0]);
    mark(toothNumbers(sr.bodySite), '', true);
    problems.forEach(function (c) { mark(toothNumbers(c.bodySite), concept(c.code), false); });
    findings.forEach(function (o) { mark(toothNumbers(o.bodySite), concept(o.code), false); });
    done.forEach(function (p) { mark(toothNumbers(p.bodySite), concept(p.code), false); });
    if (!toothNumbers(sr.bodySite).length && problems.length) { mark(toothNumbers(obj(problems[0]).bodySite), '', true); }
    var chartBox = el('section', null, 'block');
    var ch = el('div', null, 'block-head');
    ch.appendChild(el('h3', 'Tooth chart'));
    var legend = el('span', null, 'legend');
    legend.appendChild(el('span', null, 'swatch referred'));
    legend.appendChild(el('span', 'Referred'));
    legend.appendChild(el('span', null, 'swatch noted'));
    legend.appendChild(el('span', 'Other finding'));
    ch.appendChild(legend);
    chartBox.appendChild(ch);
    var stage = el('div', null, 'teeth-stage');
    stage.appendChild(el('span', 'Right', 'teeth-side'));
    stage.appendChild(toothChart(marks));
    stage.appendChild(el('span', 'Left', 'teeth-side'));
    chartBox.appendChild(stage);
    pClinical.appendChild(chartBox);

    panelTable(pClinical, 'Diagnoses', ['Diagnosis', 'Tooth', 'Status', 'Recorded', 'By'], problems, function (c) {
      return [coded(c.code), shortTooth(tooth(c.bodySite)), [concept(c.clinicalStatus), concept(c.verificationStatus)].filter(Boolean).join(', '), day(c.recordedDate), display(idx, c.asserter) || source];
    }, 'None sent with this referral.');
    panelTable(pClinical, 'Findings', ['Finding', 'Tooth', 'Result', 'Date', 'By'], findings, function (o) {
      var parts = arr(o.component).map(function (c) { return concept(obj(c).code) + ': ' + (str(obj(c).valueString) || concept(obj(c).valueCodeableConcept)); });
      var value = concept(o.valueCodeableConcept) || str(o.valueString);
      return [concept(o.code), shortTooth(tooth(o.bodySite)), [value].concat(parts).filter(Boolean).join(' | '), day(o.effectiveDateTime), display(idx, arr(o.performer)[0]) || source];
    }, 'None sent with this referral.');
    panelTable(pClinical, 'Completed at the referring practice', ['Procedure', 'Tooth', 'Status', 'Date', 'By'], done, function (p) {
      return [coded(p.code), shortTooth(tooth(p.bodySite)), str(p.status), day(p.performedDateTime), display(idx, obj(arr(p.performer)[0]).actor) || source];
    }, 'None sent with this referral.');
    panelTable(pClinical, 'Imaging reports', ['Study', 'Conclusion', 'Date', 'By'], reports, function (d) {
      return [coded(d.code), str(d.conclusion), day(d.effectiveDateTime), display(idx, arr(d.performer)[0]) || source];
    }, 'None sent with this referral.');
    if (flags.length) {
      panelTable(pClinical, 'Alerts', ['Alert', 'Status', 'Raised by'], flags, function (x) { return [concept(x.code), str(x.status), display(idx, x.author) || source]; }, '');
    }

    // ---- Medications and allergies
    panelTable(pMeds, 'Medications', ['Medication', 'Directions', 'Status', 'Reported by'], meds, function (m) {
      return [concept(m.medicationCodeableConcept) || display(idx, m.medicationReference), arr(m.dosage || m.dosageInstruction).map(function (d) { return str(obj(d).text); }).filter(Boolean).join('; '),
        str(m.status), display(idx, m.informationSource) || source];
    }, 'None sent with this referral. That is not the same as the patient taking none.');
    panelTable(pMeds, 'Allergies', ['Allergy', 'Status', 'Note'], allergies, function (a) { return [concept(a.code), concept(a.clinicalStatus), noteText(a)]; },
      'None sent with this referral. That is not the same as the patient having none.');

    // ---- Documents
    if (!docs.length && !attached.length) { pDocs.appendChild(el('p', 'None sent with this referral.', 'empty pad')); }
    if (attached.length) {
      // documents that came as attachments (collected from the sender like the images, and checked the same way)
      panelTable(pDocs, 'Attached documents', ['Document', 'Kind', 'Size', 'Received', ''], attached, function (o) {
        var entry = obj(idx.byRef['DocumentReference/' + o.entryId]);
        var a = obj(obj(arr(entry.content)[0]).attachment);
        var kind = obj(arr(obj(entry.type).coding)[0]);
        var name = str(a.title) || str(entry.description) || [str(kind.code), str(kind.display) || concept(entry.type)].filter(Boolean).join(' ') || o.entryId;
        var got = o.status === 'saved';
        return [name + (str(entry.date) ? ', ' + day(entry.date) : ''), got ? kindLabel(o) : (o.declaredContentType || ''), got ? o.bytes + ' bytes' : '',
          got ? chip('Checksum verified', 'good') : chip(r.state === 'pending' ? 'Still being fetched' : 'Not received', r.state === 'pending' ? 'calm' : 'hot'),
          got && o.fileKey ? attachmentButton(r.id, o) : ''];
      }, 'None.');
      pDocs.lastChild.id = 'attached-docs';
    }
    docs.forEach(function (d) {
      var a = obj(obj(arr(d.content)[0]).attachment);
      var card = el('section', null, 'block');
      var dh = el('div', null, 'block-head');
      dh.appendChild(el('h3', str(a.title) || concept(d.type) || 'Document'));
      dh.appendChild(el('span', [display(idx, arr(d.author)[0]), day(d.date)].filter(Boolean).join('  ·  '), 'muted'));
      card.appendChild(dh);
      var text = inlineText(a);
      if (text) { card.appendChild(el('p', text, 'doc-text pad')); }
      else if (str(d.description)) { card.appendChild(el('p', d.description, 'doc-text pad')); }
      else { card.appendChild(el('p', 'The content was not sent inline' + (str(a.contentType) ? ' (' + a.contentType + ')' : '') + '.', 'empty pad')); }
      pDocs.appendChild(card);
    });

    // ---- Imaging
    var imgBox = el('section', null, 'block');
    var ih = el('div', null, 'block-head');
    ih.appendChild(el('h3', 'Radiographs and photos'));
    ih.appendChild(el('span', pictures.length + ' of ' + imageEntries.length + ' retrieved, checksum verified', 'muted'));
    imgBox.appendChild(ih);
    if (r.state === 'pending') { imgBox.appendChild(el('p', 'The images are still being fetched from the sender. Refresh in a moment.', 'empty pad')); }
    else if (!imageEntries.length) { imgBox.appendChild(el('p', 'No images were sent with this referral.' + (attached.length ? ' Its attachments are documents: see the Documents tab.' : ''), 'empty pad')); }
    else {
      var thumbs = el('div', null, 'thumbs pad');
      imgBox.appendChild(thumbs);
      addThumbs(thumbs, 'practice', pictures.map(function (o) {
        var entry = obj(idx.byRef['DocumentReference/' + o.entryId]);
        var kind = obj(arr(obj(entry.type).coding)[0]);
        var name = [str(kind.code), str(kind.display) || concept(entry.type)].filter(Boolean).join(' ');
        return {
          path: '/ode/receipts/' + encodeURIComponent(r.id) + '/images/' + encodeURIComponent(o.fileKey),
          label: (name || o.entryId) + (str(entry.date) ? ', ' + day(entry.date) : ''),
          meta: (o.sniffedType || '') + ', ' + o.bytes + ' bytes, sha-256 ' + (o.sha256 || '')
        };
      }));
    }
    pImages.appendChild(imgBox);

    pick('referral');
  }

  function exchangeButton(receiptId) {
    var back = el('button', 'View the exchange', 'secondary small');
    back.type = 'button';
    back.id = 'chart-to-exchange';
    back.addEventListener('click', function () { showExchange(receiptId); });
    return back;
  }

  // ---------------------------------------------------------------- receiving practice: the plan's own record (UC07 interaction 2, Provider Access)
  //
  // LIVE: read from this server playing the dental plan, at /provider-access/fhir. The practice names itself by NPI and
  // finds the member by the member ID on the referral. The plan answers only for members on that practice's list.

  var PRA = '/provider-access/fhir';

  // This server stands in for a short list of plans (GET /ode/payer/plans). A patient covered by any other plan has
  // nobody to ask here, and asking a stand-in anyway would show an answer that plan never gave.
  var planRules = null;

  function plansPlayed() {
    if (!planRules) {
      planRules = api('/ode/payer/plans').then(function (r) { return r.json(); });
      planRules.catch(function () { planRules = null; });
    }
    return planRules;
  }

  function planFor(rules, f) {
    var text = ((f.payer || '') + ' ' + (f.plan || '')).toLowerCase();
    return rules.filter(function (p) { return p.payerMatch.some(function (w) { return text.indexOf(w.toLowerCase()) >= 0; }); })[0] || null;
  }

  function notAsked(host, f, what, why) {
    clear(host);
    var box = el('section', null, 'block');
    var head = el('div', null, 'block-head');
    head.appendChild(el('h3', what));
    head.appendChild(chip('Not asked', 'plain'));
    box.appendChild(head);
    box.appendChild(el('p', why, 'pad'));
    host.appendChild(box);
  }

  function loadPlanRecord(host, f) {
    plansPlayed().then(function (rules) {
      var rule = planFor(rules, f);
      if (!rule || rule.id !== 'dentaquest') {
        notAsked(host, f, 'The plan\u2019s record of this patient', 'This patient\u2019s plan is ' + (f.payer || 'not named') + '. Reading what a plan already holds on a patient (Provider Access) is built for one plan only, DentaQuest (UC07), so no question was sent. Open a DentaQuest member, such as Joe Castle, to see this tab at work.');
        return;
      }
      askPlanRecord(host, f);
    }).catch(function (e) { clear(host); host.appendChild(el('p', e.message, 'message error pad')); });
  }

  function askPlanRecord(host, f) {
    clear(host);
    host.appendChild(el('p', 'Asking the plan...', 'empty pad'));
    var calls = [];
    function ask(path) {
      return fetch(PRA + path, { headers: { 'Authorization': 'Bearer ' + token, 'Accept': 'application/fhir+json', 'X-Requesting-Provider-NPI': f.toPracticeNpi }, cache: 'no-store' }).then(function (r) {
        calls.push({ path: PRA + path, status: r.status });
        if (r.status === 401) { throw new Error('The access token was not accepted.'); }
        return r.ok ? r.json() : null;
      });
    }
    function of(bundle, type) { return arr(obj(bundle).entry).map(function (e) { return obj(obj(e).resource); }).filter(function (r) { return r.resourceType === type; }); }
    function notLoaded(bundle) { return arr(obj(bundle).entry).some(function (e) { return obj(obj(e).resource).resourceType === 'OperationOutcome'; }); }
    if (!f.toPracticeNpi) {
      clear(host);
      host.appendChild(el('p', 'The referral does not carry an NPI for the receiving practice, so this practice cannot identify itself to the plan.', 'blank'));
      return;
    }
    ask('/Group?identifier=' + encodeURIComponent('http://hl7.org/fhir/sid/us-npi|' + f.toPracticeNpi)).then(function (found) {
      if (notLoaded(found)) { planNotLoaded(host, f, calls); return null; }
      var lists = of(found, 'Group');
      return ask('/Patient?identifier=' + encodeURIComponent(f.memberId)).then(function (who) {
        var member = of(who, 'Patient')[0];
        if (!member) { renderPlanRecord(host, f, { lists: lists, member: null, coverage: [], claims: [], names: {}, calls: calls }); return null; }
        var id = encodeURIComponent(str(member.id));
        return Promise.all([ask('/Coverage?beneficiary=Patient/' + id), ask('/ExplanationOfBenefit?patient=' + id)]).then(function (got) {
          var claims = of(got[1], 'ExplanationOfBenefit');
          var refs = {};
          claims.forEach(function (e) {
            arr(e.careTeam).forEach(function (c) { refs[refKey(obj(obj(c).provider).reference)] = true; });
            arr(e.supportingInfo).forEach(function (x) { if (obj(x).valueReference) { refs[refKey(obj(obj(x).valueReference).reference)] = true; } });
          });
          lists.forEach(function (g) { arr(g.member).forEach(function (m) { arr(obj(m).extension).forEach(function (x) { if (obj(x).valueReference) { refs[refKey(obj(obj(x).valueReference).reference)] = true; } }); }); });
          var wanted = Object.keys(refs).filter(function (k) { return /^(Practitioner|Organization)\/[A-Za-z0-9\-.]{1,64}$/.test(k); });
          return Promise.all(wanted.map(function (k) { return ask('/' + k).catch(function () { return null; }); })).then(function (people) {
            var names = Object.create(null);
            people.forEach(function (p, i) { if (p) { names[wanted[i]] = personName(p); } });
            renderPlanRecord(host, f, { lists: lists, member: member, coverage: of(got[0], 'Coverage'), claims: claims, names: names, calls: calls });
          });
        });
      });
    }).catch(function (e) { clear(host); host.appendChild(el('p', e.message, 'message error pad')); });
  }

  function planCalls(calls) {
    var box = el('section', null, 'block');
    var bh = el('div', null, 'block-head');
    bh.appendChild(el('h3', 'What this practice asked the plan'));
    bh.appendChild(el('span', String(calls.length), 'count'));
    box.appendChild(bh);
    var ul = el('ul', null, 'call-list');
    calls.forEach(function (c) {
      var li = el('li');
      li.appendChild(badge(String(c.status), c.status === 200 ? 'ok' : 'bad'));
      li.appendChild(el('span', ' GET ' + c.path, 'mono'));
      ul.appendChild(li);
    });
    box.appendChild(ul);
    box.appendChild(el('p', 'Each request names the practice by its NPI. Not built yet: proof that the caller is that practice (the shared access token stands in for it) and the standard’s bulk export.', 'pane-foot'));
    return box;
  }

  function planNotLoaded(host, f, calls) {
    clear(host);
    var box = el('div', null, 'blank');
    box.appendChild(el('p', 'The plan has no Provider Access data loaded on this server.'));
    var load = el('button', 'Load the plan’s data', 'small');
    load.type = 'button';
    load.id = 'plan-record-load';
    load.addEventListener('click', function () {
      load.disabled = true;
      apiPost('/ode/admin/seed-provider-access').then(function () { loadPlanRecord(host, f); }).catch(function (e) { say(e.message, true); load.disabled = false; });
    });
    box.appendChild(el('p', null, 'row')).appendChild(load);
    host.appendChild(box);
    host.appendChild(planCalls(calls));
  }

  function renderPlanRecord(host, f, d) {
    clear(host);
    if (!d.member) {
      host.appendChild(el('p', 'The plan returned nothing for member ' + (f.memberId || '(no member ID)') + '. A practice sees a member only while the member is on its list at the plan'
        + (d.lists.length ? '; this practice has a list, but this member is not on it.' : ', and the plan holds no list for this practice (NPI ' + f.toPracticeNpi + ').'), 'blank'));
      host.appendChild(planCalls(d.calls));
      return;
    }
    var lines = [];
    d.claims.sort(function (a, b) { return str(obj(b.billablePeriod).start).localeCompare(str(obj(a.billablePeriod).start)); });
    d.claims.forEach(function (e) {
      var team = arr(e.careTeam);
      var rendering = team.filter(function (c) { return arr(obj(obj(c).role).coding).some(function (x) { return str(obj(x).code) === 'rendering'; }); })[0] || team[0];
      var facility = arr(e.supportingInfo).filter(function (x) { return obj(x).valueReference; }).map(function (x) { return d.names[refKey(obj(obj(x).valueReference).reference)]; }).filter(Boolean)[0] || '';
      var status = str(obj(arr(obj(obj(e.payment).type).coding)[0]).code) || str(e.outcome);
      arr(e.item).forEach(function (it) {
        var svc = obj(arr(obj(it.productOrService).coding)[0]);
        lines.push({ date: str(it.servicedDate) || str(obj(e.billablePeriod).start), code: str(svc.code), text: str(svc.display), teeth: toothNumbers(it.bodySite), toothText: tooth(it.bodySite),
          dentist: d.names[refKey(obj(obj(rendering).provider).reference)] || '', practice: facility, status: status });
      });
    });
    var membership = null;
    d.lists.forEach(function (g) { arr(g.member).forEach(function (m) { if (refKey(obj(obj(m).entity).reference) === 'Patient/' + str(d.member.id)) { membership = { group: g, member: m }; } }); });
    var c = obj(d.coverage[0]);

    var gain = el('p', null, 'provenance inset');
    gain.appendChild(el('strong', 'Read from the plan just now, in ' + d.calls.length + ' requests. '));
    gain.appendChild(el('span', 'Coverage and ' + d.claims.length + ' earlier claim(s) for a patient this practice has not seen yet. No phone call, no portal login.'));
    host.appendChild(gain);

    // ---- what it means for the treatment being requested
    var box = el('section', null, 'block');
    var bh = el('div', null, 'block-head');
    bh.appendChild(el('h3', 'Before you request authorization'));
    box.appendChild(bh);
    var ul = el('ul', null, 'checks flush');
    f.requested.forEach(function (p) {
      var hit = lines.filter(function (l) { return l.code === p.code; })[0];
      ul.appendChild(checkLine(hit ? 'wait' : 'pass', p.code + ' ' + p.text, hit ? 'already on the plan’s record, ' + clock(hit.date) : 'not in the plan’s history'));
    });
    var onTooth = lines.filter(function (l) { return l.teeth.some(function (t) { return f.toothNumbers.indexOf(t) >= 0; }); });
    if (f.toothNumbers.length) {
      ul.appendChild(checkLine(onTooth.length ? 'wait' : 'pass', 'Earlier treatment on tooth #' + f.toothNumbers[0], onTooth.length ? onTooth.map(function (l) { return l.code + ' on ' + clock(l.date); }).join('; ') : 'none on the plan’s record'));
    }
    var films = lines.filter(function (l) { return /^D0[23]/.test(l.code); })[0];
    var li = el('li');
    li.appendChild(el('span', 'Most recent radiographs on the plan’s record: ', 'check-name'));
    li.appendChild(el('span', films ? films.code + ' ' + films.text + ', ' + clock(films.date) : 'none', 'muted'));
    ul.appendChild(li);
    var pas = d.claims.filter(function (e) { return str(e.use) === 'preauthorization' || arr(e.insurance).some(function (i) { return arr(obj(i).preAuthRef).length; }); });
    var li2 = el('li');
    li2.appendChild(el('span', 'Earlier prior authorizations: ', 'check-name'));
    li2.appendChild(el('span', pas.length ? String(pas.length) : 'none returned by the plan', 'muted'));
    ul.appendChild(li2);
    box.appendChild(ul);
    host.appendChild(box);

    // ---- coverage and attribution, as the plan holds them
    var cols = el('div', null, 'two-col');
    var cov = el('section', null, 'block');
    var ch = el('div', null, 'block-head');
    ch.appendChild(el('h3', 'Coverage, from the plan'));
    if (str(c.status)) { ch.appendChild(chip(c.status, c.status === 'active' ? 'good' : 'hot')); }
    cov.appendChild(ch);
    var dl = el('dl', null, 'facts pad');
    fact(dl, 'Member', personName(d.member));
    fact(dl, 'Plan', concept(c.type) || str(obj(arr(c.payor)[0]).display));
    fact(dl, 'Subscriber ID', str(c.subscriberId));
    fact(dl, 'Effective', [clock(str(obj(c.period).start)), clock(str(obj(c.period).end))].filter(Boolean).join(' to '));
    fact(dl, 'Plan’s record updated', clock(str(obj(c.meta).lastUpdated)));
    cov.appendChild(dl);
    cov.appendChild(el('p', 'This is the plan’s own record, not the copy the referring practice sent.', 'pane-foot'));
    cols.appendChild(cov);
    var att = el('section', null, 'block');
    var ah = el('div', null, 'block-head');
    ah.appendChild(el('h3', 'Why the plan answers this practice'));
    att.appendChild(ah);
    var dl2 = el('dl', null, 'facts pad');
    if (membership) {
      var ext = {};
      arr(membership.member.extension).forEach(function (x) { ext[str(obj(x).url).split('/').pop()] = obj(x); });
      fact(dl2, 'On this practice’s list since', clock(str(obj(membership.member.period).start)));
      fact(dl2, 'Attributed to', d.names[refKey(obj(obj(ext['ext-attributedProvider']).valueReference).reference)] || str(obj(obj(ext['ext-attributedProvider']).valueReference).reference));
      fact(dl2, 'Practice NPI', f.toPracticeNpi);
      fact(dl2, 'List', str(membership.group.name));
    } else {
      fact(dl2, 'List', 'The member was returned, but no list naming them was found.');
    }
    att.appendChild(dl2);
    att.appendChild(el('p', 'A practice can read a member’s record only while the member is on its list at the plan.', 'pane-foot'));
    cols.appendChild(att);
    host.appendChild(cols);

    // ---- the history itself
    panelTable(host, 'Claims history at the plan', ['Date', 'Code', 'Procedure', 'Tooth', 'Dentist', 'Practice', 'Status'], lines, function (l) {
      return [clock(l.date), l.code ? el('span', l.code, 'code') : '', l.text, l.toothText ? shortTooth(l.toothText) : '', l.dentist, l.practice, chip(l.status || 'processed', l.status === 'paid' ? 'good' : 'calm')];
    }, 'The plan holds no earlier claims for this member.');
    host.lastChild.appendChild(el('p', 'No dollar amounts: a plan does not share payment or cost-sharing details with providers through this route.', 'pane-foot'));
    host.appendChild(planCalls(d.calls));
  }

  // ---------------------------------------------------------------- prior authorization (UC07 interaction 2)
  //
  // The server plays the plan with a FIXED rule (see PriorAuthService). The practice's tab asks the plan, live, whether
  // the referred treatment needs authorization and what documentation it wants; both calls only read. The plan's
  // workspace lists the requests the plan has received and what a reviewer would have in front of them.


  function decisionChip(r) { return chip(r.outcome === 'complete' ? 'Approved' : (r.outcome || 'received'), r.outcome === 'complete' ? 'good' : 'calm'); }

  function callList(title, calls, foot) {
    var box = el('section', null, 'block');
    var bh = el('div', null, 'block-head');
    bh.appendChild(el('h3', title));
    bh.appendChild(el('span', String(calls.length), 'count'));
    box.appendChild(bh);
    var ul = el('ul', null, 'call-list');
    calls.forEach(function (c) {
      var li = el('li');
      li.appendChild(badge(String(c.status), c.status === 200 ? 'ok' : 'bad'));
      li.appendChild(el('span', ' ' + c.method + ' ' + c.path, 'mono'));
      ul.appendChild(li);
    });
    box.appendChild(ul);
    if (foot) { box.appendChild(el('p', foot, 'pane-foot')); }
    return box;
  }

  function loadAuthorization(host, idx, f, r) {
    clear(host);
    host.appendChild(el('p', 'Asking the plan...', 'empty pad'));
    plansPlayed().then(function (rules) {
      var rule = planFor(rules, f);
      if (!rule) {
        notAsked(host, f, 'Does this treatment need authorization?', 'This patient\u2019s plan is ' + (f.payer || 'not named') + '. This server stands in for ' + rules.map(function (p) { return p.label; }).join(' and ')
          + ' only, so there is no plan here to ask and no question was sent.');
        return null;
      }
      // UC03: the treatment is ordered at the dental visit, weeks after the referral, so the order is in the practice's
      // own visit record, not in what the pediatrician sent.
      if (r && r.useCase === 'uc03') {
        return practiceRecordFor(idx, 'uc03').then(function (rec) {
          var order = rec ? all(rec, 'ServiceRequest').filter(function (o) { return arr(obj(o.code).coding).some(function (c) { return rule.codes.indexOf(str(obj(c).code)) >= 0; }); })[0] : null;
          if (!order) {
            notAsked(host, f, 'Does this treatment need authorization?', 'The referral asks for an evaluation, which needs no authorization. A treatment order appears here after the dental visit; this practice has no visit record for this patient yet.');
            return;
          }
          askAuthorization(host, rec, f, rule, order);
        });
      }
      askAuthorization(host, idx, f, rule, all(idx, 'ServiceRequest')[0]);
      return null;
    }).catch(function (e) { clear(host); host.appendChild(el('p', e.message, 'message error pad')); });
  }

  function askAuthorization(host, idx, f, rule, order) {
    clear(host);
    host.appendChild(el('p', 'Asking the plan...', 'empty pad'));
    var calls = [];
    function send(method, path, body, type) {
      var init = { method: method, headers: { 'Authorization': 'Bearer ' + token, 'Accept': 'application/json' }, cache: 'no-store' };
      if (body !== undefined) { init.headers['Content-Type'] = type; init.body = JSON.stringify(body); }
      return fetch(path, init).then(function (r) {
        calls.push({ method: method, path: path, status: r.status });
        if (r.status === 401) { throw new Error('The access token was not accepted.'); }
        return r.ok ? r.json() : null;
      });
    }
    var coverage = all(idx, 'Coverage')[0];
    var patient = all(idx, 'Patient')[0];
    var asked = arr(obj(order).code && [obj(order).code].concat(arr(order.orderDetail))).reduce(function (a, c) { return a.concat(arr(obj(c).coding).map(function (x) { return str(obj(x).code); })); }, []).filter(Boolean);
    if (!order) { clear(host); host.appendChild(el('p', 'This referral carries no order to ask the plan about.', 'blank')); return; }
    var hook = { hook: 'order-sign', hookInstance: (window.crypto && window.crypto.randomUUID) ? window.crypto.randomUUID() : String(Date.now()),
      context: { userId: str(obj(arr(order.performer)[0]).reference) || 'Practitioner/unknown', patientId: str(obj(patient).id), draftOrders: { resourceType: 'Bundle', type: 'collection', entry: [{ resource: order }] } } };
    if (coverage) { hook.prefetch = { coverage: { resourceType: 'Bundle', type: 'searchset', entry: [{ resource: coverage }] } }; }
    send('POST', '/cds-services/' + encodeURIComponent(rule.serviceId), hook, 'application/json').then(function (answer) {
      var cards = arr(obj(answer).cards);
      var info = {};
      arr(obj(answer).systemActions).forEach(function (a) {
        arr(obj(obj(a).resource).extension).forEach(function (x) {
          if (str(obj(x).url).indexOf('ext-coverage-information') >= 0) { arr(obj(x).extension).forEach(function (p) { info[str(obj(p).url)] = str(obj(p).valueCode) || str(obj(p).valueCanonical) || str(obj(p).valueDate); }); }
        });
      });
      var needs = cards.length > 0;
      var next = needs && info.questionnaire
        ? send('POST', '/payer/fhir/Questionnaire/$questionnaire-package', { resourceType: 'Parameters', parameter: [{ name: 'questionnaire', valueCanonical: info.questionnaire }] }, 'application/fhir+json')
        : Promise.resolve(null);
      return next.then(function (pack) {
        var q = null;
        arr(obj(pack).parameter).forEach(function (p) { if (str(obj(p).name) === 'PackageBundle') { q = obj(obj(arr(obj(obj(p).resource).entry)[0]).resource); } });
        return send('GET', '/ode/payer/prior-authorizations?memberId=' + encodeURIComponent(f.memberId || ''), undefined).then(function (onFile) {
          renderAuthorization(host, f, { answered: !!answer, cards: cards, info: info, questionnaire: q, onFile: arr(onFile), calls: calls, rule: rule, asked: asked,
            // the diagnosis behind the treatment order, which can differ from the reason for the referral
            reasons: arr(order.reasonCode).map(concept).filter(Boolean) });
        });
      });
    }).catch(function (e) { clear(host); host.appendChild(el('p', e.message, 'message error pad')); });
  }

  function renderAuthorization(host, f, d) {
    clear(host);
    var needs = d.cards.length > 0;
    var gain = el('p', null, 'provenance inset');
    gain.appendChild(el('strong', needs ? 'The plan answered at once: authorization is required. ' : d.answered ? 'The plan answered at once: no authorization requirement was returned. ' : 'The plan did not answer. '));
    gain.appendChild(el('span', 'Asked when the order is entered, not discovered when a claim is denied. No phone call, no portal login.'));
    host.appendChild(gain);

    // ---- the plan's answer about the order
    var box = el('section', null, 'block');
    var bh = el('div', null, 'block-head');
    bh.appendChild(el('h3', 'Does this treatment need authorization?'));
    bh.appendChild(chip(needs ? 'Authorization required' : 'No requirement returned', needs ? 'hot' : 'good'));
    box.appendChild(bh);
    if (!needs) { box.appendChild(el('p', 'The plan returned no card for ' + (d.asked.join(', ') || 'this order') + '. This server’s stand-in for ' + d.rule.label + ' has one rule, for ' + d.rule.codes.join(', ') + '.', 'empty pad')); }
    if (d.rule.hops.length > 1) {
      var track = el('section', null, 'block');
      track.id = 'auth-hops';
      var th = el('div', null, 'block-head');
      th.appendChild(el('h3', 'Who handles a request for this plan'));
      track.appendChild(th);
      var approved = d.onFile.filter(function (x) { return x.plan === d.rule.id; })[0];
      var stepsList = el('ul', null, 'steps pad');
      d.rule.hops.forEach(function (hop, n) {
        var last = n === d.rule.hops.length - 1;
        stepsList.appendChild(stepLine(approved ? 'pass' : 'none', approved && approved.hops[n] ? approved.hops[n] : hop,
          approved ? (last ? 'Authorization ' + approved.preAuthRef + ', ' + clock(approved.receivedAt) : clock(approved.receivedAt)) : 'No request submitted yet'));
      });
      track.appendChild(stepsList);
      track.appendChild(el('p', 'Two separate parties, each with its own address on this server: a practice sends the request to BeneCare (/payer/benecare/fhir), which assigns it and hands it to Gainwell (/payer/gainwell/fhir), which approves it. A partner can stand in for either one.', 'pane-foot'));
      host.appendChild(box);
      host.appendChild(track);
    }
    d.cards.forEach(function (c) {
      var card = el('div', null, 'cds-card');
      card.appendChild(el('p', str(obj(c).summary), 'cds-summary'));
      card.appendChild(el('p', str(obj(c).detail), 'doc-text'));
      card.appendChild(el('p', 'From ' + (str(obj(obj(c).source).label) || 'the plan'), 'muted'));
      box.appendChild(card);
    });
    if (needs) {
      var dl = el('dl', null, 'facts pad');
      fact(dl, 'Covered', d.info.covered);
      fact(dl, 'Authorization', d.info['pa-needed']);
      fact(dl, 'Documentation', [d.info['doc-needed'], d.info['doc-purpose']].filter(Boolean).join(', '));
      fact(dl, 'Recorded on the order', d.info.date ? 'yes, ' + d.info.date : 'no (the plan was not given the coverage)');
      box.appendChild(dl);
    }
    if (d.rule.hops.length <= 1) { host.appendChild(box); }

    // ---- what the plan wants documented
    if (d.questionnaire) {
      var hints = [
        { test: /tooth/i, value: f.toothNumbers.length ? String(f.toothNumbers[0]) : '' },
        { test: /diagnos(is|es)\b/i, value: arr(d.reasons).map(function (r) { return r.split(': ')[0]; }).join('; ') },
        { test: /services requested/i, value: f.requested.map(function (p) { return p.code; }).join('; ') }
      ];
      panelTable(host, str(d.questionnaire.title) || 'Documentation the plan requires', ['Question', 'Required', 'Already in the referral'], arr(d.questionnaire.item), function (it) {
        var hint = hints.filter(function (h) { return h.test.test(str(obj(it).text)); })[0];
        return [str(obj(it).text), obj(it).required === true ? chip('Required', 'hot') : '', hint && hint.value ? hint.value : ''];
      }, 'The questionnaire has no questions.');
      host.lastChild.appendChild(el('p', 'The questions come from the plan. The third column is this page matching three of them to what the referral already carries; a real system would pre-fill more from the chart.', 'pane-foot'));
    }

    // ---- what the plan has on file for this patient
    panelTable(host, 'Requests on file at the plan for this patient', ['Submitted', 'Request', 'Procedures', 'Decision', 'Authorization number', 'Valid through', 'Documents'], d.onFile, function (r) {
      var saved = r.documents.filter(function (x) { return x.status === 'saved'; }).length;
      return [clock(r.receivedAt), r.requestId || '', r.codes.join(', '), decisionChip(r), el('span', r.preAuthRef || '', 'code'), clock(r.validTo), saved + ' of ' + r.documents.length + ' received'];
    }, 'No request has been submitted to the plan for this patient.');
    host.lastChild.appendChild(el('p', 'Submitting a request from this screen is not built. A request appears here when a practice’s system posts one to the plan, or when the organizer loads the sample in the Dental plan workspace.', 'pane-foot'));
    host.appendChild(callList('What this practice asked the plan', d.calls, 'The first two are the standard calls (CDS Hooks order-sign, then the questionnaire package). The last reads this server’s own list of requests; a practice would know that from the answer to its submission.'));
  }

  function loadPaList() {
    return api('/ode/payer/prior-authorizations?limit=100').then(function (r) { return r.json(); }).then(function (list) {
      var host = $('pa-list');
      clear(host);
      if (!list.length) { host.appendChild(el('p', 'No prior authorization request has been received.', 'empty pad')); return; }
      var table = el('table', null, 'grid pick');
      var head = el('tr');
      ['Received', 'Member', 'Practice', 'Procedures', 'Decision', 'Authorization number', 'Valid through', 'Documents', ''].forEach(function (h) { head.appendChild(el('th', h)); });
      table.appendChild(head);
      list.forEach(function (r) {
        var row = el('tr');
        var saved = r.documents.filter(function (x) { return x.status === 'saved'; }).length;
        row.appendChild(el('td', clock(r.receivedAt)));
        row.appendChild(el('td', r.member || '', 'strong'));
        row.appendChild(el('td', r.practice || ''));
        row.appendChild(el('td', r.codes.join(', '), 'mono'));
        row.appendChild(el('td')).appendChild(decisionChip(r));
        row.appendChild(el('td', r.preAuthRef || '', 'mono'));
        row.appendChild(el('td', clock(r.validTo)));
        row.appendChild(el('td', r.state === 'pending' ? 'retrieving...' : saved + ' of ' + r.documents.length));
        var cell = el('td');
        var open = el('button', 'Open', 'link');
        open.type = 'button';
        open.addEventListener('click', function () { showPa(r.id); });
        cell.appendChild(open);
        row.appendChild(cell);
        table.appendChild(row);
      });
      host.appendChild(table);
    }).catch(function (e) { say(e.message, true); });
  }

  function showPa(id) {
    var base = '/ode/payer/prior-authorizations/' + encodeURIComponent(id);
    function fhir(path) { return fetch(path, { headers: { 'Authorization': 'Bearer ' + token, 'Accept': 'application/fhir+json' }, cache: 'no-store' }).then(function (r) { return r.ok ? r.json() : failure(r); }); }
    say('Opening the request...');
    Promise.all([api(base).then(function (r) { return r.json(); }), fhir(base + '/request'), fhir(base + '/response')]).then(function (got) {
      renderPa(got[0], indexBundle(got[1]), obj(obj(arr(obj(got[2]).entry)[0]).resource), base);
      say('');
    }).catch(function (e) { say(e.message, true); });
  }

  function renderPa(r, idx, answer, base) {
    releaseBlobs('pa');
    $('pa-detail-card').hidden = false;
    var host = $('pa-detail');
    clear(host);
    var claim = obj(all(idx, 'Claim')[0]);
    var patient = resolve(idx, claim.patient) || {};
    var dentist = arr(claim.careTeam).map(function (c) { return display(idx, obj(c).provider); }).filter(Boolean)[0] || '';

    var head = el('div', null, 'patient');
    var who = el('div', null, 'patient-id');
    who.appendChild(el('span', (r.member || '?').split(/\s+/).map(function (w) { return w.charAt(0); }).join('').slice(0, 2).toUpperCase(), 'avatar'));
    var names = el('div');
    names.appendChild(el('p', r.member || 'Member not named', 'patient-name'));
    names.appendChild(el('p', [str(patient.birthDate) ? 'DOB ' + patient.birthDate : '', age(str(patient.birthDate)) ? age(str(patient.birthDate)) + ' yrs' : '', str(patient.gender)].filter(Boolean).join('  ·  '), 'patient-sub'));
    who.appendChild(names);
    head.appendChild(who);
    var strip = el('div', null, 'patient-strip');
    field(strip, 'Requesting practice', [r.practice, r.practiceNpi ? 'NPI ' + r.practiceNpi : ''].filter(Boolean).join(', '));
    field(strip, 'Treating dentist', dentist);
    field(strip, 'Request', r.requestId);
    field(strip, 'Received', clock(r.receivedAt));
    var dec = field(strip, 'Decision', '');
    clear(dec.lastChild);
    dec.lastChild.appendChild(decisionChip(r));
    field(strip, 'Authorization number', r.preAuthRef);
    field(strip, 'Valid', clock(r.validFrom) + ' to ' + clock(r.validTo));
    if (r.hops && r.hops.length) { field(strip, 'Handled by', r.hops.join('; then ')); }
    head.appendChild(strip);
    host.appendChild(head);

    var notes = el('div', null, 'alerts');
    notes.appendChild(el('span', 'About this decision', 'alerts-label'));
    r.notes.forEach(function (n) { notes.appendChild(el('span', n, 'note-line')); });
    host.appendChild(notes);
    var body = el('div', null, 'rec-panels');
    host.appendChild(body);

    // ---- the lines and the decision on each
    var decided = {};
    arr(answer.item).forEach(function (i) {
      var code = '';
      arr(obj(i).adjudication).forEach(function (a) { arr(obj(a).extension).forEach(function (x) { arr(obj(x).extension).forEach(function (y) {
        var c = obj(arr(obj(obj(y).valueCodeableConcept).coding)[0]);
        if (str(c.code)) { code = str(c.code) + ' ' + str(c.display); }
      }); }); });
      decided[String(obj(i).itemSequence)] = code;
    });
    panelTable(body, 'Services requested', ['Line', 'Code', 'Procedure', 'Tooth or area', 'Decision'], arr(claim.item), function (i) {
      var svc = obj(arr(obj(i.productOrService).coding)[0]);
      return [String(i.sequence), svc.code ? el('span', str(svc.code), 'code') : '', str(svc.display), shortTooth(tooth([i.bodySite])), decided[String(i.sequence)] ? chip(decided[String(i.sequence)], 'good') : ''];
    }, 'The request names no service.');
    body.lastChild.appendChild(el('p', str(answer.disposition), 'pane-foot'));

    var cols = el('div', null, 'two-col');
    body.appendChild(cols);
    // a dental request carries no coded diagnosis: the dentist's diagnosis is text, on the order behind the request
    var wanted = arr(claim.item).map(function (i) { return str(obj(arr(obj(i.productOrService).coding)[0]).code); });
    var diagnoses = arr(claim.diagnosis).map(function (x) { return obj(x).diagnosisCodeableConcept; });
    if (!diagnoses.length) {
      all(idx, 'ServiceRequest').forEach(function (o) {
        var codes = [o.code].concat(arr(o.orderDetail)).reduce(function (a, c) { return a.concat(arr(obj(c).coding).map(function (x) { return str(obj(x).code); })); }, []);
        if (codes.some(function (c) { return c && wanted.indexOf(c) >= 0; })) { diagnoses = diagnoses.concat(arr(o.reasonCode)); }
      });
    }
    panelTable(cols, 'Diagnoses', [arr(claim.diagnosis).length ? 'Diagnosis' : 'Diagnosis (from the order)'], diagnoses, function (c) { return [coded(c)]; }, 'None on the request or its order.');
    var answers = all(idx, 'QuestionnaireResponse').reduce(function (a, q) { return a.concat(arr(q.item)); }, []);
    panelTable(cols, 'Documentation answers', ['Question', 'Answer'], answers, function (it) {
      return [str(obj(it).text), arr(obj(it).answer).map(function (a) {
        var x = obj(a);
        return typeof x.valueBoolean === 'boolean' ? (x.valueBoolean ? 'Yes' : 'No') : (str(x.valueString) || str(x.valueDate) || concept(x.valueCoding ? { coding: [x.valueCoding] } : null));
      }).join('; ')];
    }, 'No questionnaire answers came with the request.');

    // ---- the supporting documents the plan retrieved
    var docs = el('section', null, 'block');
    var dh = el('div', null, 'block-head');
    dh.appendChild(el('h3', 'Supporting documents'));
    dh.appendChild(el('span', r.state === 'pending' ? 'still being retrieved' : r.documents.filter(function (x) { return x.status === 'saved'; }).length + ' of ' + r.documents.length + ' received, checksum verified', 'muted'));
    docs.appendChild(dh);
    if (!r.documents.length) { docs.appendChild(el('p', r.state === 'pending' ? 'Refresh in a moment.' : 'None.', 'empty pad')); }
    var missing = r.documents.filter(function (x) { return x.status !== 'saved'; });
    if (missing.length) {
      var ul = el('ul', null, 'findings pad');
      missing.forEach(function (x) { ul.appendChild(el('li', (x.title || x.entryId) + ': not received (' + x.status + ')')); });
      docs.appendChild(ul);
    }
    r.documents.filter(function (x) { return x.status === 'saved' && x.text; }).forEach(function (x) {
      var card = el('div', null, 'doc pad');
      card.appendChild(el('p', x.title || x.entryId, 'doc-title'));
      var text = el('p', 'Loading...', 'doc-text');
      card.appendChild(text);
      docs.appendChild(card);
      fetch(base + '/documents/' + encodeURIComponent(x.fileKey), { headers: { 'Authorization': 'Bearer ' + token }, cache: 'no-store' })
        .then(function (resp) { return resp.ok ? resp.text() : Promise.reject(new Error('not available')); })
        .then(function (t) { text.textContent = t; }).catch(function (e) { text.textContent = e.message; });
    });
    var pictures = r.documents.filter(function (x) { return x.status === 'saved' && x.viewable; });
    if (pictures.length) {
      var thumbs = el('div', null, 'thumbs pad');
      docs.appendChild(thumbs);
      addThumbs(thumbs, 'pa', pictures.map(function (x) {
        return { path: base + '/documents/' + encodeURIComponent(x.fileKey), label: x.title || x.entryId, meta: (x.sniffedType || '') + ', ' + x.bytes + ' bytes, sha-256 ' + (x.sha256 || '') };
      }));
    }
    body.appendChild(docs);
    $('pa-detail-card').scrollIntoView();
  }

  // ---------------------------------------------------------------- dental plan: referral notices

  function loadPayer(referralId) {
    say('Loading notices...');
    $('payer-detail-card').hidden = true;
    return api('/ode/payer/notifications?limit=100' + (referralId ? '&referralId=' + encodeURIComponent(referralId) : ''))
      .then(function (r) { return r.json(); }).then(function (list) {
        var host = $('payer-feed');
        clear(host);
        say('');
        if (!list.length) {
          host.appendChild(el('p', referralId ? 'No notice was received for that referral id.' : 'No referral notices have been received.', 'empty pad'));
          return;
        }
        var table = el('table', null, 'grid pick');
        var head = el('tr');
        ['Received', 'Member', 'Referring provider', 'Plan', 'Referral ID', 'Notice', ''].forEach(function (h) { head.appendChild(el('th', h)); });
        table.appendChild(head);
        list.forEach(function (x) {
          var n = x.notification;
          var row = el('tr');
          row.appendChild(el('td', clock(x.receivedAt)));
          row.appendChild(el('td', n.patient || '', 'strong'));
          row.appendChild(el('td', n.sender || ''));
          row.appendChild(el('td', n.recipient || ''));
          row.appendChild(el('td', x.referralId || '(none)', 'mono'));
          row.appendChild(el('td', n.text || '(no text)'));
          var cell = el('td');
          var open = el('button', 'Open', 'link');
          open.type = 'button';
          open.addEventListener('click', function () { showNotice(x); });
          cell.appendChild(open);
          row.appendChild(cell);
          table.appendChild(row);
        });
        host.appendChild(table);
      }).catch(function (e) { say(e.message, true); });
  }

  // One notice, with what the referral it came with says. Later interactions (authorization, claims) will be tied here by referral id.
  function showNotice(x) {
    var n = x.notification;
    var host = $('payer-detail');
    clear(host);
    $('payer-detail-card').hidden = false;
    var cols = el('div', null, 'two-col');
    var left = el('section', null, 'block');
    var lh = el('div', null, 'block-head');
    lh.appendChild(el('h3', 'Notice'));
    lh.appendChild(chip('No action requested', 'calm'));
    left.appendChild(lh);
    var dl = el('dl', null, 'facts pad');
    fact(dl, 'Member', n.patient);
    fact(dl, 'Plan', n.recipient);
    fact(dl, 'From', n.sender);
    fact(dl, 'Sent', day(n.sent));
    fact(dl, 'Received', shortTime(x.receivedAt));
    fact(dl, 'Referral ID', x.referralId);
    fact(dl, 'Says', n.text);
    left.appendChild(dl);
    cols.appendChild(left);
    var right = el('section', null, 'block');
    var rh = el('div', null, 'block-head');
    rh.appendChild(el('h3', 'The referral it is about'));
    right.appendChild(rh);
    var dl2 = el('dl', null, 'facts pad');
    right.appendChild(dl2);
    var actions = el('p', null, 'row pad');
    var open = el('button', 'View the exchange', 'secondary small');
    open.type = 'button';
    open.addEventListener('click', function () { showExchange(x.receiptId); });
    actions.appendChild(open);
    right.appendChild(actions);
    cols.appendChild(right);
    host.appendChild(cols);
    host.appendChild(el('p', 'No prior authorization request or claim has been received under this referral ID. This server does not accept them yet.', 'pane-foot'));
    payloadOf(x.receiptId).then(function (payload) {
      if (!payload) { fact(dl2, 'Referral', 'Not available'); return; }
      var f = referralOf(indexBundle(payload));
      fact(dl2, 'Asked for', f.service);
      fact(dl2, 'Procedures', f.serviceCodes.join('; '));
      fact(dl2, 'Tooth', f.tooth);
      fact(dl2, 'Reason', f.reasons.join('; '));
      fact(dl2, 'Referred to', f.to);
      fact(dl2, 'Member ID', f.memberId);
    }).catch(function (e) { fact(dl2, 'Referral', e.message); });
    $('payer-detail-card').scrollIntoView();
  }

  // ---------------------------------------------------------------- UC03 replay: the story the physician and the family see
  //
  // These two seats are drawn from the published UC03 test data (cumulative Bundles, one per interaction), loaded by
  // the organizer. Nothing here was exchanged with this server; the bar above the view says so.

  var STEPS = [
    { name: 'Referral', providers: 'At the well-child visit the pediatrician finds gum disease in a child with Type 1 diabetes and refers him to a pediatric dentist through the state health information exchange.', family: true },
    { name: 'Records ahead', providers: 'A week before the visit, the pediatrician’s records (diabetes, insulin pump, medications) go to the dental office through the exchange, so the dentist does not start from a blank chart.', family: false },
    { name: 'Dental visit', providers: 'The dentist examines the child, takes two bitewings and orders treatment. The plan is asked to authorize it the same day and approves it on September 2. The treatment itself comes later.', family: false },
    { name: 'Summary back', providers: 'The dentist’s summary goes to the pediatrician and, separately, to the endocrinologist. The referral is closed.', family: true },
    { name: 'Billing', providers: 'The dental office bills the plan for the visit. The treatment is not on this claim.', family: false }
  ];
  var story = { loaded: false, step: 1, steps: 0, idx: null };

  function loadStory() {
    return api('/ode/story/uc03').then(function (r) { return r.json(); }).then(function (st) {
      story.loaded = !!st.loaded;
      story.steps = st.loaded ? Math.min(st.entries.length, STEPS.length) : 0;
      $('story-load').hidden = story.loaded;
      $('story-status').textContent = st.loaded ? 'Data version ' + String(st.ref).slice(0, 7) : 'The UC03 data is not loaded yet.';
      var host = $('story-steps');
      clear(host);
      for (var n = 1; n <= story.steps; n++) { host.appendChild(stepButton(n)); }
      if (!story.loaded) {
        clear($('physician'));
        clear($('family'));
        $('physician').appendChild(el('p', 'Load the UC03 data to see the physician’s chart.', 'blank'));
        $('family').appendChild(el('p', 'Load the UC03 data to see what the family sees.', 'blank'));
        return null;
      }
      if (story.step > story.steps) { story.step = 1; }
      return pickStep(story.step);
    }).catch(function (e) { say(e.message, true); });
  }

  function stepButton(n) {
    var b = el('button', null, 'story-step');
    b.type = 'button';
    b.id = 'story-step-' + n;
    b.appendChild(el('span', String(n), 'story-n'));
    b.appendChild(el('span', STEPS[n - 1].name));
    b.addEventListener('click', function () { pickStep(n); });
    return b;
  }

  function pickStep(n) {
    story.step = n;
    for (var i = 1; i <= story.steps; i++) { $('story-step-' + i).setAttribute('aria-pressed', i === n ? 'true' : 'false'); }
    return fetch('/ode/story/uc03/steps/' + n, { headers: { 'Authorization': 'Bearer ' + token, 'Accept': 'application/fhir+json' }, cache: 'no-store' })
      .then(function (r) { return r.ok ? r.json() : failure(r); })
      .then(function (bundle) {
        story.idx = indexBundle(bundle);
        renderPhysician(story.idx, n);
        renderFamily(story.idx, n);
        say('');
      }).catch(function (e) { say(e.message, true); });
  }

  function seedStory() {
    $('story-load').disabled = true;
    say('Loading the UC03 data from the data repository...');
    return apiPost('/ode/admin/seed-story/uc03').then(function () { return loadStory(); })
      .catch(function (e) { say(e.message, true); }).then(function () { $('story-load').disabled = false; });
  }

  // What the cumulative Bundle says has happened so far, as the referring physician would track it.
  function storyFacts(idx) {
    var f = referralOf(idx);
    var sr = obj(all(idx, 'ServiceRequest').filter(function (s) { return arr(s.category).some(function (c) { return concept(c).toLowerCase().indexOf('referral') >= 0; }); })[0] || all(idx, 'ServiceRequest')[0]);
    var srKey = 'ServiceRequest/' + str(sr.id);
    var task = all(idx, 'Task').filter(function (t) { return refKey(obj(t.focus).reference) === srKey; })[0] || null;
    var appointment = all(idx, 'Appointment')[0] || null;
    var recordsTask = all(idx, 'Task').filter(function (t) { return refKey(obj(t.focus).reference).indexOf('Bundle/') === 0; })[0] || null;
    var summaries = all(idx, 'ClinicalImpression');
    var mine = summaries.filter(function (c) { return concept(c.code).toLowerCase().indexOf('referring') >= 0; })[0] || summaries[0] || null;
    // what was done at the visit, and what was only ordered: a report names both in the same list
    var named = arr(obj(mine).supportingInfo).concat(arr(obj(mine).investigation).reduce(function (a, i) { return a.concat(arr(obj(i).item)); }, []))
      .map(function (x) { return resolve(idx, x); }).filter(Boolean);
    var done = named.filter(function (x) { return x.resourceType === 'Procedure'; });
    var ordered = named.filter(isOpenOrder);
    var visits = all(idx, 'Encounter').filter(function (e) { return str(e.id) !== refKey(obj(sr.encounter).reference).split('/')[1]; });
    var closed = !!task && str(task.status) === 'completed';
    var events = [];
    function ev(when, text, kind) { if (str(when)) { events.push({ when: str(when), text: text, kind: kind || '' }); } }
    ev(sr.authoredOn, 'Referral ordered by ' + (display(idx, sr.requester) || 'the referring provider') + ' and sent to ' + (display(idx, arr(sr.performer)[0]) || 'the dental practice'), 'sent');
    if (appointment) { ev(appointment.created, 'Dental appointment booked for ' + clock(appointment.start), 'ok'); }
    if (recordsTask) { ev(recordsTask.lastModified, 'Medical records delivered to ' + (display(idx, recordsTask.owner) || 'the dental practice'), 'ok'); }
    visits.forEach(function (e) { ev(obj(e.period).start, 'Seen at ' + (display(idx, e.serviceProvider) || 'the dental practice'), 'ok'); });
    if (mine) { ev(mine.date, 'Dental summary received from ' + (display(idx, mine.assessor) || 'the dentist'), 'ok'); }
    if (closed) { ev(task.lastModified, 'Referral closed: ' + (concept(task.businessStatus) || 'completed'), 'done'); }
    events.sort(function (a, b) { return new Date(a.when).getTime() - new Date(b.when).getTime(); });
    return { f: f, sr: sr, task: task, appointment: appointment, recordsTask: recordsTask, summaries: summaries, mine: mine, done: done, ordered: ordered, closed: closed, events: events };
  }

  // A care plan activity is either written out (detail) or points at an order (reference); never both.
  function isOpenOrder(x) { return x.resourceType === 'ServiceRequest' && ['completed', 'revoked', 'entered-in-error'].indexOf(str(x.status)) < 0; }

  function orderedTable(host, orders) {
    return panelTable(host, 'Ordered, not done yet', ['Code', 'Treatment'], orders, function (o) {
      var code = str(obj(arr(obj(o.code).coding)[0]).code);
      return [code ? el('span', code, 'code') : '', concept(o.code)];
    }, 'None.');
  }

  function planItem(idx, activity) {
    var a = obj(activity);
    return str(obj(a.detail).description) || (a.reference ? display(idx, a.reference) : '');
  }

  function planStatus(idx, activity) {
    var a = obj(activity);
    if (!a.reference) { return str(obj(a.detail).status); }
    var order = resolve(idx, a.reference);
    return order && isOpenOrder(order) ? 'ordered' : str(obj(order).status);
  }

  function recordHeader(idx, f, extra) {
    var patient = obj(all(idx, 'Patient')[0]);
    var head = el('div', null, 'patient');
    var id = el('div', null, 'patient-id');
    id.appendChild(el('span', (f.patient || '?').split(/\s+/).map(function (w) { return w.charAt(0); }).join('').slice(0, 2).toUpperCase(), 'avatar'));
    var names = el('div');
    names.appendChild(el('p', f.patient || 'Patient not named', 'patient-name'));
    var yrs = age(f.birthDate);
    names.appendChild(el('p', [f.birthDate ? 'DOB ' + f.birthDate : '', yrs ? yrs + ' yrs' : '', f.gender].filter(Boolean).join('  ·  '), 'patient-sub'));
    names.appendChild(el('p', [str(obj(arr(patient.identifier)[0]).value) ? 'MRN ' + str(obj(arr(patient.identifier)[0]).value) : '', f.phone].filter(Boolean).join('  ·  '), 'patient-contact'));
    id.appendChild(names);
    head.appendChild(id);
    var strip = el('div', null, 'patient-strip');
    extra(strip);
    head.appendChild(strip);
    return head;
  }

  function renderPhysician(idx, step) {
    var host = $('physician');
    clear(host);
    var s = storyFacts(idx);
    var f = s.f;
    var guardian = all(idx, 'RelatedPerson').filter(function (p) { return arr(p.relationship).some(function (r) { return concept(r).toLowerCase().indexOf('guardian') >= 0; }); })[0];
    host.appendChild(recordHeader(idx, f, function (strip) {
      field(strip, 'Primary care', f.from);
      field(strip, 'Insurance', f.plan || f.payer);
      field(strip, 'Member ID', f.memberId);
      if (guardian) { field(strip, 'Guardian', concept(arr(guardian.relationship)[0]) + (str(obj(arr(guardian.telecom)[0]).value) ? ', ' + str(obj(arr(guardian.telecom)[0]).value) : '')); }
    }));

    var problems = all(idx, 'Condition');
    var meds = all(idx, 'MedicationRequest').concat(all(idx, 'MedicationStatement'));
    var devices = all(idx, 'Device');
    var flags = all(idx, 'Flag');
    var requesterOrg = organizationOf(idx, s.sr.requester);
    function fromDental(resource, who) { var name = display(idx, who); return !!name && !!s.mine && name.split(' — ')[0] === display(idx, s.mine.assessor).split(' — ')[0]; }

    var alerts = el('div', null, 'alerts');
    alerts.appendChild(el('span', 'Alerts', 'alerts-label'));
    if (!flags.length) { alerts.appendChild(chip('None', 'plain')); }
    flags.forEach(function (x) {
      var c = chip((fromDental(x, x.author) ? 'New from dental: ' : '') + concept(x.code), 'hot');
      alerts.appendChild(c);
    });
    host.appendChild(alerts);

    var tabs = el('div', null, 'rec-tabs');
    tabs.setAttribute('role', 'tablist');
    var panels = el('div', null, 'rec-panels');
    var keys = [];
    function tab(key, label, count, fresh) {
      var b = el('button', null, 'rec-tab');
      b.type = 'button';
      b.id = 'phys-tab-' + key;
      b.setAttribute('role', 'tab');
      b.appendChild(el('span', label));
      if (count !== undefined) { b.appendChild(el('span', String(count), 'count' + (fresh ? ' fresh' : ''))); }
      var p = el('div', null, 'rec-panel');
      p.id = 'phys-panel-' + key;
      p.setAttribute('role', 'tabpanel');
      keys.push(key);
      b.addEventListener('click', function () { pick(key); });
      tabs.appendChild(b);
      panels.appendChild(p);
      return p;
    }
    function pick(key) {
      keys.forEach(function (k) {
        $('phys-panel-' + k).hidden = k !== key;
        $('phys-tab-' + k).setAttribute('aria-selected', k === key ? 'true' : 'false');
      });
    }
    var pRef = tab('referral', 'Referral tracking');
    var pResult = tab('result', 'Consult result', s.mine ? 1 : 0, !!s.mine);
    var pChart = tab('chart', 'Chart', problems.length + meds.length + devices.length);
    var pTeam = tab('team', 'Care team');
    host.appendChild(tabs);

    var gain = el('p', null, 'provenance');
    if (s.mine) {
      gain.appendChild(el('strong', 'The dentist’s findings came back as data, ' + clock(s.mine.date) + '. '));
      gain.appendChild(el('span', s.done.length + ' procedure(s), ' + arr(s.mine.finding).length + ' new diagnosis, a care plan and ' + flags.filter(function (x) { return fromDental(x, x.author); }).length
        + ' new alert arrived ready to file in this chart. No fax to chase, nothing to scan or retype.'));
    } else {
      gain.appendChild(el('strong', 'Referral sent electronically' + (s.appointment ? ' and booked.' : '.') + ' '));
      gain.appendChild(el('span', 'The dental office received the reason, the diagnoses and the diabetes alert with it. Status updates below arrive without a phone call.'));
    }
    host.appendChild(gain);
    host.appendChild(panels);

    // ---- Referral tracking
    var cols = el('div', null, 'two-col');
    var order = el('section', null, 'block');
    var oh = el('div', null, 'block-head');
    oh.appendChild(el('h3', 'Referral order'));
    oh.appendChild(chip(s.closed ? 'Closed, result received' : s.appointment ? 'Scheduled' : 'Sent', s.closed ? 'good' : 'calm'));
    order.appendChild(oh);
    var dl = el('dl', null, 'facts pad');
    fact(dl, 'Referred to', f.to);
    fact(dl, 'For', f.service);
    dl.appendChild(el('dt', 'Diagnoses'));
    var why = el('dd');
    f.reasons.forEach(function (c) {
      var line = el('div');
      var cut = c.indexOf(': ');
      if (cut > 0) { line.appendChild(el('span', c.slice(0, cut), 'code')); line.appendChild(el('span', ' ' + c.slice(cut + 2))); } else { line.textContent = c; }
      why.appendChild(line);
    });
    dl.appendChild(why);
    if (f.priority) { fact(dl, 'Priority', f.priority); }
    if (f.seenBy) { fact(dl, 'To be seen by', day(f.seenBy)); }
    fact(dl, 'Ordered', day(f.asked));
    if (s.appointment) { fact(dl, 'Appointment', clock(s.appointment.start)); }
    fact(dl, 'Referral ID', str(obj(arr(s.sr.identifier)[0]).value));
    order.appendChild(dl);
    cols.appendChild(order);

    var track = el('section', null, 'block');
    var th = el('div', null, 'block-head');
    th.appendChild(el('h3', 'Tracking'));
    track.appendChild(th);
    var line = el('ol', null, 'timeline');
    s.events.forEach(function (e) {
      var li = el('li', null, e.kind);
      li.appendChild(el('span', clock(e.when), 'when'));
      li.appendChild(el('span', e.text, 'what'));
      line.appendChild(li);
    });
    if (!s.closed) {
      var wait = el('li', null, 'waiting');
      wait.appendChild(el('span', '', 'when'));
      wait.appendChild(el('span', s.appointment ? 'Waiting for the dental visit and its result' : 'Waiting for the dental office to schedule', 'what'));
      line.appendChild(wait);
    }
    track.appendChild(line);
    cols.appendChild(track);
    pRef.appendChild(cols);

    // ---- Consult result
    if (!s.mine) {
      pResult.appendChild(el('p', 'No result yet. The dentist’s summary will appear here when the visit is complete.', 'blank'));
    } else {
      var res = el('section', null, 'block');
      var rh = el('div', null, 'block-head');
      rh.appendChild(el('h3', concept(s.mine.code) || 'Dental summary'));
      rh.appendChild(el('span', [display(idx, s.mine.assessor), clock(s.mine.date)].filter(Boolean).join('  ·  '), 'muted'));
      res.appendChild(rh);
      res.appendChild(el('p', str(s.mine.summary), 'doc-text pad'));
      pResult.appendChild(res);
      panelTable(pResult, 'New diagnoses from this visit', ['Diagnosis', 'Status'], arr(s.mine.finding).map(function (x) { return resolve(idx, obj(x).itemReference) || { code: { text: display(idx, obj(x).itemReference) } }; }),
        function (c) { return [coded(c.code), [concept(c.clinicalStatus), concept(c.verificationStatus)].filter(Boolean).join(', ')]; }, 'None.');
      panelTable(pResult, 'Done at this visit', ['Procedure'], s.done, function (p) { return [coded(p.code)]; }, 'None listed.');
      orderedTable(pResult, s.ordered);
      all(idx, 'CarePlan').forEach(function (cp) {
        panelTable(pResult, str(cp.title) || 'Care plan', ['Plan item', 'Status'], arr(cp.activity), function (a) { return [planItem(idx, a), planStatus(idx, a)]; }, 'No items.');
      });
      var others = s.summaries.filter(function (c) { return c !== s.mine; });
      if (others.length) {
        pResult.appendChild(el('p', 'A separate summary also went to: ' + others.map(function (c) { return concept(c.code); }).join('; ') + '.', 'pane-foot'));
      }
    }

    // ---- Chart
    panelTable(pChart, 'Problem list', ['Problem', 'Status', 'Source'], problems, function (c) {
      var who = display(idx, c.asserter) || display(idx, c.recorder);
      return [coded(c.code), [concept(c.clinicalStatus), concept(c.verificationStatus)].filter(Boolean).join(', '), fromDental(c, c.asserter || c.recorder) ? chip('From dental', 'calm') : (who || requesterOrg)];
    }, 'None.');
    panelTable(pChart, 'Medications', ['Medication', 'Directions', 'Status'], meds, function (m) {
      return [concept(m.medicationCodeableConcept) || display(idx, m.medicationReference), arr(m.dosageInstruction || m.dosage).map(function (d) { return str(obj(d).text); }).filter(Boolean).join('; '), str(m.status)];
    }, 'None.');
    panelTable(pChart, 'Devices', ['Device', 'Status'], devices, function (d) { return [concept(d.type), str(d.status)]; }, 'None.');

    // ---- Care team
    var members = all(idx, 'CareTeam').reduce(function (a, t) { return a.concat(arr(t.participant)); }, []);
    panelTable(pTeam, 'Care team', ['Role', 'Member', 'Organization'], members, function (m) {
      return [concept(arr(obj(m).role)[0]), display(idx, obj(m).member), display(idx, obj(m).onBehalfOf)];
    }, 'None recorded.');
    if (f.to) { pTeam.appendChild(el('p', 'Dental: ' + f.to + (s.closed ? ' (referral completed)' : ' (referral open)') + '.', 'pane-foot')); }

    pick(s.mine ? 'result' : 'referral');
  }

  function renderFamily(idx, step) {
    var host = $('family');
    clear(host);
    var s = storyFacts(idx);
    var f = s.f;
    var first = (f.patient || 'Your child').split(/\s+/)[0];
    var dentist = (f.to || 'the dentist').split(' — ')[0];
    var plans = s.closed ? all(idx, 'CarePlan') : [];

    var phone = el('div', null, 'phone');
    var bar = el('div', null, 'phone-bar');
    bar.appendChild(el('span', first + '’s care', 'phone-title'));
    phone.appendChild(bar);
    var proxy = el('p', null, 'phone-proxy');
    proxy.appendChild(el('strong', 'Parent or guardian access. '));
    proxy.appendChild(el('span', 'You are seeing ' + (f.patient || 'your child') + '’s information' + (age(f.birthDate) ? ' (age ' + age(f.birthDate) + ')' : '') + '.'));
    phone.appendChild(proxy);

    var stages = [
      { label: 'Referred', on: f.present },
      { label: 'Scheduled', on: !!s.appointment },
      { label: 'Visit complete', on: s.closed },
      { label: 'Care plan ready', on: plans.length > 0 }
    ];
    var tracker = el('ol', null, 'tracker');
    stages.forEach(function (st) { tracker.appendChild(el('li', st.label, st.on ? 'on' : '')); });
    var card = el('section', null, 'phone-card');
    card.appendChild(el('h3', 'Dental referral'));
    card.appendChild(el('p', f.service ? f.service.split(' — ')[0] : 'Dental referral', 'phone-strong'));
    card.appendChild(el('p', 'With ' + (f.to || 'the dental practice'), 'muted'));
    card.appendChild(tracker);
    phone.appendChild(card);

    var notes = [];
    if (f.present) { notes.push({ when: f.asked, title: 'Referral created', body: 'Dr. ' + (f.from || '').replace(/^Dr\.\s*/, '').split(',')[0] + ' referred ' + first + ' for a dental evaluation.' }); }
    if (s.appointment) { notes.push({ when: str(s.appointment.created), title: 'Appointment booked', body: clock(s.appointment.start) + ' with ' + dentist + '.' }); }
    if (s.closed) { notes.push({ when: str(s.task.lastModified), title: 'Dental visit complete', body: plans.length ? 'The care plan is available below.' : 'A summary went to ' + first + '’s doctor.' }); }
    notes.sort(function (a, b) { return new Date(b.when).getTime() - new Date(a.when).getTime(); });
    var feed = el('section', null, 'phone-card');
    feed.appendChild(el('h3', 'Updates'));
    var ul = el('ul', null, 'phone-feed');
    notes.forEach(function (n) {
      var li = el('li');
      li.appendChild(el('span', n.title, 'phone-strong'));
      li.appendChild(el('span', n.body));
      li.appendChild(el('span', clock(n.when), 'when'));
      ul.appendChild(li);
    });
    feed.appendChild(ul);
    phone.appendChild(feed);

    if (s.appointment && !s.closed) {
      var appt = el('section', null, 'phone-card');
      appt.appendChild(el('h3', 'Next appointment'));
      appt.appendChild(el('p', clock(s.appointment.start), 'phone-strong'));
      appt.appendChild(el('p', f.to || '', 'muted'));
      phone.appendChild(appt);
    }
    plans.forEach(function (cp) {
      var plan = el('section', null, 'phone-card');
      plan.appendChild(el('h3', 'Care plan'));
      var list = el('ul', null, 'phone-list');
      arr(cp.activity).forEach(function (a) { list.appendChild(el('li', planItem(idx, a))); });
      plan.appendChild(list);
      plan.appendChild(el('p', 'From ' + (display(idx, cp.author) || dentist), 'muted'));
      phone.appendChild(plan);
    });
    var cover = el('section', null, 'phone-card');
    cover.appendChild(el('h3', 'Coverage'));
    cover.appendChild(el('p', f.plan || f.payer || 'Not recorded', 'phone-strong'));
    cover.appendChild(el('p', f.memberId ? 'Member ID ' + f.memberId : '', 'muted'));
    phone.appendChild(cover);
    host.appendChild(phone);

    // beside the phone: what is going on between the providers at this step, and whether the family hears about it
    var side = el('aside', null, 'pane family-side');
    var sh = el('div', null, 'pane-head');
    sh.appendChild(el('h2', 'Step ' + step + ': ' + STEPS[step - 1].name));
    sh.appendChild(chip(STEPS[step - 1].family ? 'The family is notified' : 'Nothing is sent to the family', STEPS[step - 1].family ? 'good' : 'plain'));
    side.appendChild(sh);
    side.appendChild(el('p', STEPS[step - 1].providers, 'pad'));
    side.appendChild(el('p', STEPS[step - 1].family
      ? 'The family sees this without calling either office.'
      : 'This step is between providers and the plan. The use case says the family’s app should stay quiet here, so the phone shows nothing new.', 'pad muted'));
    side.appendChild(el('p', 'The update wording on the phone is this page’s own. The data behind each update (referral, appointment, completed visit, care plan) comes from the UC03 test data.', 'pane-foot'));
    host.appendChild(side);
  }

  // ---------------------------------------------------------------- family: a member's claims, read from the plan (UC07 interaction 6)
  //
  // This phone is LIVE: every value is read from this server's patient-access FHIR base (CARIN Blue Button 2.2.0), the
  // same way a patient app would, and the calls it made are listed beside it.

  var familyWho = 'joe';
  var PA = '/patient-access/fhir';

  function showFamily(who) {
    familyWho = who;
    $('family-joe').setAttribute('aria-pressed', who === 'joe' ? 'true' : 'false');
    $('family-timothy').setAttribute('aria-pressed', who === 'timothy' ? 'true' : 'false');
    $('family-plan').hidden = who !== 'joe';
    $('family').hidden = who !== 'timothy';
    $('story-bar').hidden = who !== 'timothy';
    if (!token) { return; }
    if (who === 'joe') { loadPlanPhone(); } else { loadStory(); }
  }

  function money(amount) {
    var a = obj(amount);
    if (typeof a.value !== 'number') { return '—'; }
    try { return new Intl.NumberFormat(undefined, { style: 'currency', currency: str(a.currency) || 'USD' }).format(a.value); }
    catch (e) { return String(a.value); }
  }

  // The amount an adjudication list gives for one category code (submitted, benefit, memberliability, ...).
  function adjudicated(list, code) {
    var hit = arr(list).filter(function (x) { return arr(obj(obj(x).category).coding).some(function (c) { return str(obj(c).code) === code; }); })[0];
    return hit ? obj(hit).amount : null;
  }

  function loadPlanPhone() {
    var host = $('family-plan');
    var calls = [];
    function read(path) {
      return fetch(PA + path, { headers: { 'Authorization': 'Bearer ' + token, 'Accept': 'application/fhir+json' }, cache: 'no-store' }).then(function (r) {
        calls.push({ path: PA + path, status: r.status });
        if (r.status === 401) { throw new Error('The access token was not accepted.'); }
        return r.ok ? r.json() : null;
      });
    }
    function resources(bundle, type) {
      return arr(obj(bundle).entry).map(function (e) { return obj(obj(e).resource); }).filter(function (r) { return r.resourceType === type; });
    }
    say('Reading from the plan...');
    return read('/Patient').then(function (found) {
      var members = resources(found, 'Patient');
      if (!members.length) { renderPlanEmpty(host, calls); say(''); return null; }
      var member = members[0];
      var id = encodeURIComponent(str(member.id));
      return Promise.all([read('/Coverage?beneficiary=Patient/' + id), read('/ExplanationOfBenefit?patient=' + id)]).then(function (got) {
        var coverage = resources(got[0], 'Coverage');
        var eobs = resources(got[1], 'ExplanationOfBenefit');
        var refs = {};
        eobs.forEach(function (e) {
          arr(e.careTeam).forEach(function (c) { refs[refKey(obj(obj(c).provider).reference)] = true; });
          arr(e.supportingInfo).forEach(function (x) { if (obj(x).valueReference) { refs[refKey(obj(obj(x).valueReference).reference)] = true; } });
        });
        var wanted = Object.keys(refs).filter(function (k) { return /^(Practitioner|Organization)\/[A-Za-z0-9\-.]{1,64}$/.test(k); });
        return Promise.all(wanted.map(function (k) { return read('/' + k).catch(function () { return null; }); })).then(function (people) {
          var names = Object.create(null);
          people.forEach(function (p, i) { if (p) { names[wanted[i]] = personName(p); } });
          renderPlanPhone(host, member, coverage, eobs, names, calls);
          say('');
        });
      });
    }).catch(function (e) { say(e.message, true); });
  }

  function planSide(calls, lines) {
    var side = el('aside', null, 'pane family-side');
    var sh = el('div', null, 'pane-head');
    sh.appendChild(el('h2', 'Read live from the plan'));
    sh.appendChild(chip('Live', 'good'));
    side.appendChild(sh);
    lines.forEach(function (t) { side.appendChild(el('p', t, 'pad')); });
    var box = el('section', null, 'block calls');
    var bh = el('div', null, 'block-head');
    bh.appendChild(el('h3', 'What the app asked the plan'));
    bh.appendChild(el('span', String(calls.length), 'count'));
    box.appendChild(bh);
    var ul = el('ul', null, 'call-list');
    calls.forEach(function (c) {
      var li = el('li');
      li.appendChild(badge(String(c.status), c.status === 200 ? 'ok' : 'bad'));
      li.appendChild(el('span', ' GET ' + c.path, 'mono'));
      ul.appendChild(li);
    });
    box.appendChild(ul);
    side.appendChild(box);
    side.appendChild(el('p', 'Not built yet: the member signing in (the shared access token stands in for it) and a guardian’s own access to a child’s record, which the test data does not model.', 'pane-foot'));
    return side;
  }

  function renderPlanEmpty(host, calls) {
    clear(host);
    var box = el('div', null, 'pane blank');
    box.appendChild(el('p', 'The plan has no member data loaded on this server.'));
    var load = el('button', 'Load the plan’s data', 'small');
    load.type = 'button';
    load.id = 'plan-load';
    load.addEventListener('click', function () {
      load.disabled = true;
      say('Loading the plan’s data from the data repository...');
      apiPost('/ode/admin/seed-patient-access').then(function () { return loadPlanPhone(); }).catch(function (e) { say(e.message, true); load.disabled = false; });
    });
    box.appendChild(el('p', null, 'row')).appendChild(load);
    host.appendChild(box);
    host.appendChild(planSide(calls, ['The app asked the plan for its members and got none back.']));
  }

  function renderPlanPhone(host, member, coverage, eobs, names, calls) {
    clear(host);
    var name = personName(member);
    var first = (name || 'Member').split(/\s+/)[0];
    var online = arr(member.identifier).filter(function (i) { return concept(obj(i).type).toLowerCase().indexOf('online') >= 0; })[0] || arr(member.identifier)[0];
    eobs.sort(function (a, b) { return str(obj(b.billablePeriod).start).localeCompare(str(obj(a.billablePeriod).start)); });

    var phone = el('div', null, 'phone');
    var bar = el('div', null, 'phone-bar');
    bar.appendChild(el('span', first + '’s dental plan', 'phone-title'));
    phone.appendChild(bar);
    var proxy = el('p', null, 'phone-proxy');
    proxy.appendChild(el('strong', 'Parent or guardian access. '));
    proxy.appendChild(el('span', 'You are seeing ' + (name || 'the member') + '’s information' + (age(str(member.birthDate)) ? ' (age ' + age(str(member.birthDate)) + ')' : '') + '.'));
    phone.appendChild(proxy);

    var owed = 0;
    var paid = 0;
    var currency = 'USD';
    eobs.forEach(function (e) {
      var o = obj(adjudicated(e.total, 'memberliability'));
      var p = obj(adjudicated(e.total, 'paidtoprovider') || adjudicated(e.total, 'benefit'));
      if (typeof o.value === 'number') { owed += o.value; currency = str(o.currency) || currency; }
      if (typeof p.value === 'number') { paid += p.value; }
    });
    var sum = el('section', null, 'phone-card owe');
    sum.appendChild(el('h3', 'You owe'));
    sum.appendChild(el('p', money({ value: owed, currency: currency }), 'owe-amount'));
    sum.appendChild(el('p', 'Across ' + eobs.length + ' claim(s). The plan paid ' + money({ value: paid, currency: currency }) + '.', 'muted'));
    phone.appendChild(sum);

    var feed = el('section', null, 'phone-card');
    feed.appendChild(el('h3', 'Claims'));
    if (!eobs.length) { feed.appendChild(el('p', 'No claims yet.', 'muted')); }
    eobs.forEach(function (e, n) {
      var team = arr(e.careTeam);
      var rendering = team.filter(function (c) { return arr(obj(obj(c).role).coding).some(function (x) { return str(obj(x).code) === 'rendering'; }); })[0] || team[0];
      var who = names[refKey(obj(obj(rendering).provider).reference)] || display({ byRef: Object.create(null) }, e.provider) || 'Provider';
      var facility = arr(e.supportingInfo).filter(function (x) { return obj(x).valueReference; }).map(function (x) { return names[refKey(obj(obj(x).valueReference).reference)]; }).filter(Boolean)[0] || '';
      var pa = arr(e.insurance).reduce(function (a, i) { return a.concat(arr(obj(i).preAuthRef).map(str)); }, []).filter(Boolean);
      var status = str(obj(arr(obj(obj(e.payment).type).coding)[0]).code) || str(e.outcome);
      var item = el('details', null, 'claim');
      if (n === 0) { item.setAttribute('open', ''); }
      var head = el('summary');
      var top = el('span', null, 'claim-top');
      top.appendChild(el('span', who, 'phone-strong'));
      top.appendChild(chip(status || 'processed', status === 'paid' ? 'good' : 'calm'));
      head.appendChild(top);
      head.appendChild(el('span', [facility, clock(str(obj(e.billablePeriod).start))].filter(Boolean).join('  ·  '), 'muted'));
      var owe = el('span', null, 'claim-owe');
      owe.appendChild(el('span', 'You owe '));
      owe.appendChild(el('strong', money(adjudicated(e.total, 'memberliability'))));
      head.appendChild(owe);
      item.appendChild(head);

      var lines = el('ul', null, 'claim-lines');
      arr(e.item).forEach(function (it) {
        var svc = obj(arr(obj(it.productOrService).coding)[0]);
        var li = el('li');
        var what = el('span', null, 'claim-what');
        if (str(svc.code)) { what.appendChild(el('span', svc.code, 'code')); }
        what.appendChild(el('span', ' ' + (str(svc.display) || concept(it.productOrService))));
        li.appendChild(what);
        li.appendChild(el('span', [tooth(it.bodySite) ? shortTooth(tooth(it.bodySite)) : '', 'Billed ' + money(adjudicated(it.adjudication, 'submitted')),
          'Plan paid ' + money(adjudicated(it.adjudication, 'benefit')), 'You owe ' + money(adjudicated(it.adjudication, 'memberliability'))].filter(Boolean).join('  ·  '), 'muted'));
        lines.appendChild(li);
      });
      item.appendChild(lines);
      var dl = el('dl', null, 'facts claim-facts');
      fact(dl, 'Billed', money(adjudicated(e.total, 'submitted')));
      if (adjudicated(e.total, 'discount')) { fact(dl, 'Plan discount', money(adjudicated(e.total, 'discount'))); }
      fact(dl, 'Plan paid', money(adjudicated(e.total, 'paidtoprovider') || adjudicated(e.total, 'benefit')));
      fact(dl, 'You owe', money(adjudicated(e.total, 'memberliability')));
      fact(dl, 'Claim number', str(obj(arr(e.identifier)[0]).value));
      if (pa.length) { fact(dl, 'Prior authorization', pa.join(', ')); }
      if (str(obj(e.payment).date)) { fact(dl, 'Paid on', clock(str(obj(e.payment).date))); }
      item.appendChild(dl);
      feed.appendChild(item);
    });
    phone.appendChild(feed);

    var c = obj(coverage[0]);
    var cover = el('section', null, 'phone-card');
    cover.appendChild(el('h3', 'Coverage'));
    cover.appendChild(el('p', concept(c.type) || str(obj(arr(c.payor)[0]).display) || 'Not recorded', 'phone-strong'));
    cover.appendChild(el('p', [str(c.subscriberId) ? 'Member ID ' + c.subscriberId : '', str(c.status) ? str(c.status) + (str(obj(c.period).end) ? ' through ' + clock(str(obj(c.period).end)) : '') : ''].filter(Boolean).join('  ·  '), 'muted'));
    phone.appendChild(cover);
    host.appendChild(phone);

    var pas = eobs.reduce(function (a, e) { return a.concat(arr(e.insurance).reduce(function (x, i) { return x.concat(arr(obj(i).preAuthRef)); }, [])); }, []);
    host.appendChild(planSide(calls, [
      'Everything on the phone was just read from this server playing the dental plan, the way a patient app would: find the member' + (online ? ' (online member ID ' + str(obj(online).value) + ')' : '') + ', then the coverage and the claims.',
      'The family can see what each practice billed, what the plan paid and what they owe' + (pas.length ? ', and that the treatment claim carries the prior authorization number, ' : '') + 'without calling the plan or waiting for a letter.'
    ]));
  }

  // ---------------------------------------------------------------- wiring

  $('auth-form').addEventListener('submit', function (ev) {
    ev.preventDefault();
    token = $('token').value.trim();
    storeToken(token);
    $('detail-card').hidden = true;
    loadList();
    loadSuite();
    loadClients();
    if (currentRole !== 'developer') { showRole(currentRole); }
  });

  // ---------------------------------------------------------------- developer: test suites
  // The server judges each exchange (GET /ode/tests/...). This page only lays the results out: groups in a rail on
  // the left, the tests of a group on the right, a report, and CSV export. Results can quote what the other side
  // sent, so every value is inserted as text.

  var suite = { id: 'receiving', catalog: null, runs: [], run: null, group: '' };
  var RESULT = { pass: ['Pass', '✓'], fail: ['Fail', '✕'], skip: ['Skipped', '–'], wait: ['Waiting', '…'], none: ['Not run', '○'] };

  function resultKey(result) { return RESULT[result] ? result : 'none'; }

  function resultMark(result) {
    var m = el('span', RESULT[resultKey(result)][1], 'mark mark-' + resultKey(result));
    m.setAttribute('aria-hidden', 'true');
    return m;
  }

  // The result of a group is its worst test: a failure outranks waiting, which outranks a pass.
  function groupResult(tests) {
    var order = ['fail', 'wait', 'pass', 'skip'];
    for (var i = 0; i < order.length; i++) {
      for (var k = 0; k < tests.length; k++) { if (tests[k].result === order[i]) { return order[i]; } }
    }
    return 'none';
  }

  function suiteDef() {
    return (suite.catalog || []).filter(function (s) { return s.id === suite.id; })[0] || { title: '', description: '', groups: [] };
  }

  function suiteSay(text, isError) {
    var m = $('suite-status');
    m.textContent = text || '';
    m.className = isError ? 'suite-status error' : 'suite-status';
  }

  function tally(summary) {
    var s = summary || {};
    return ['pass', 'fail', 'wait', 'skip'].filter(function (k) { return s[k]; })
      .map(function (k) { return s[k] + ' ' + RESULT[k][0].toLowerCase(); }).join(', ');
  }

  function loadSuite(pick, ran) {
    if (!token) { return Promise.resolve(); }
    var catalog = suite.catalog ? Promise.resolve(suite.catalog) : api('/ode/tests/catalog').then(function (r) { return r.json(); });
    return Promise.all([catalog, api('/ode/tests/' + suite.id + '?limit=50').then(function (r) { return r.json(); })]).then(function (got) {
      suite.catalog = got[0];
      suite.runs = got[1];
      var want = pick || (suite.run && suite.run.suite === suite.id ? suite.run.subjectId : '');
      suite.run = suite.runs.filter(function (r) { return r.subjectId === want; })[0] || suite.runs[0] || null;
      renderSuite();
      suiteSay(suite.run && ran ? 'Ran at ' + new Date(suite.run.evaluatedAt).toLocaleTimeString() + ': ' + tally(suite.run.summary) + '.' : '');
    }).catch(function (e) { suiteSay(e.message, true); });
  }

  function openSuite(id, subjectId) {
    suite.id = id;
    suite.group = '';
    showRole('developer');
    currentView = 'tests';
    VIEWS.forEach(function (v) {
      $('view-' + v).hidden = v !== 'tests';
      $('tab-' + v).setAttribute('aria-pressed', v === 'tests' ? 'true' : 'false');
    });
    return loadSuite(subjectId);
  }

  function renderSuite() {
    var def = suiteDef();
    var run = suite.run;
    $('suite-receiving').setAttribute('aria-pressed', suite.id === 'receiving' ? 'true' : 'false');
    $('suite-sending').setAttribute('aria-pressed', suite.id === 'sending' ? 'true' : 'false');
    $('suite-what').textContent = def.description;
    $('suite-new').hidden = suite.id !== 'sending';
    $('suite-open').disabled = !run;
    $('suite-csv').disabled = !run;
    $('suite-csv-all').disabled = !suite.runs.length;

    var select = $('suite-run');
    clear(select);
    if (!suite.runs.length) { select.appendChild(el('option', suite.id === 'receiving' ? 'Nothing received yet' : 'Nothing sent yet')); }
    suite.runs.forEach(function (r) {
      var o = el('option', shortTime(r.at) + ' · ' + useCaseLabel(r.useCase) + ' · ' + (r.referralId || '(no referral id)')
        + ' · ' + (r.otherParty || 'sender not known') + ' · ' + tally(r.summary));
      o.value = r.subjectId;
      select.appendChild(o);
    });
    if (run) { select.value = run.subjectId; }
    select.disabled = !suite.runs.length;

    var groups = run ? run.groups : def.groups;
    var rail = $('suite-rail');
    clear(rail);
    function railItem(key, mark, label, count) {
      var b = el('button', null, 'rail-item');
      b.type = 'button';
      b.setAttribute('aria-pressed', suite.group === key ? 'true' : 'false');
      if (mark) { b.appendChild(mark); }
      b.appendChild(el('span', label, 'rail-label'));
      if (count) { b.appendChild(el('span', count, 'rail-count')); }
      b.addEventListener('click', function () { suite.group = key; renderSuite(); });
      rail.appendChild(b);
    }
    var everything = groups.reduce(function (a, g) { return a.concat(g.tests); }, []);
    railItem('', resultMark(groupResult(everything)), def.title, '');
    groups.forEach(function (g) {
      var passed = g.tests.filter(function (t) { return t.result === 'pass'; }).length;
      railItem(g.id, resultMark(groupResult(g.tests)), g.id + ' ' + g.title, run ? passed + '/' + g.tests.length : '');
    });
    railItem('report', null, 'Report', '');

    var main = $('suite-main');
    clear(main);
    if (!run) {
      var none = el('div', null, 'suite-empty');
      none.appendChild(el('strong', suite.id === 'receiving' ? 'No test session yet: nothing has been sent to this server.' : 'No test session yet: this server has not sent anything.'));
      none.appendChild(el('p', suite.id === 'receiving'
        ? 'Post a referral Bundle to /ode/receive/uc07 or /ode/receive/uc04a on this server (or load the server’s own sample from the Receiving practice workspace), then press Run all tests. The tests below are what it will be judged on.'
        : 'Press New send, pick the tester and send a prepared referral. Each send becomes a test session here. The tests below are what it will be judged on.'));
      main.appendChild(none);
    }
    if (suite.group === 'report' && run) { renderReport(main, run); return; }
    groups.filter(function (g) { return !suite.group || suite.group === 'report' || g.id === suite.group; })
      .forEach(function (g) { main.appendChild(renderGroup(g, !!run)); });
  }

  function renderGroup(g, ran) {
    var block = el('section', null, 'tgroup');
    var head = el('div', null, 'tgroup-head');
    head.appendChild(resultMark(groupResult(g.tests)));
    head.appendChild(el('span', g.id, 'test-id'));
    head.appendChild(el('h3', g.title));
    if (ran) {
      var again = el('button', 'Run group', 'secondary small');
      again.type = 'button';
      again.addEventListener('click', function () { loadSuite('', true); });
      head.appendChild(again);
    }
    block.appendChild(head);
    block.appendChild(el('p', g.description, 'tgroup-what'));
    g.tests.forEach(function (t) {
      var key = resultKey(t.result);
      var d = el('details', null, 'test test-' + key);
      if (key === 'fail') { d.open = true; }
      var s = el('summary');
      s.appendChild(resultMark(t.result));
      s.appendChild(el('span', t.id, 'test-id'));
      s.appendChild(el('span', t.title, 'test-title'));
      s.appendChild(el('span', RESULT[key][0], 'test-result result-' + key));
      d.appendChild(s);
      var body = el('div', null, 'test-body');
      if (t.message && t.message.trim()) { body.appendChild(el('p', t.message.trim(), 'test-msg')); }
      body.appendChild(el('p', t.description, 'muted'));
      if (t.reference) { body.appendChild(el('p', 'Requirement reference: ' + t.reference, 'finding-ref')); }
      if (t.evidence && t.evidence.length) {
        body.appendChild(el('div', 'Requests and recorded facts', 'field-label'));
        var list = el('ul', null, 'evidence');
        t.evidence.forEach(function (line) { list.appendChild(el('li', line, 'mono')); });
        body.appendChild(list);
      }
      d.appendChild(body);
      block.appendChild(d);
    });
    return block;
  }

  function renderReport(host, run) {
    var def = suiteDef();
    var block = el('section', null, 'tgroup');
    var head = el('div', null, 'tgroup-head');
    head.appendChild(el('h3', 'Report: ' + def.title));
    block.appendChild(head);
    var dl = el('dl', null, 'facts');
    fact(dl, 'Result', tally(run.summary));
    fact(dl, 'Use case', useCaseLabel(run.useCase));
    fact(dl, 'Referral id', run.referralId);
    fact(dl, 'Other party', run.otherParty);
    fact(dl, 'Exchanged', shortTime(run.at));
    fact(dl, 'Tests run', shortTime(run.evaluatedAt));
    fact(dl, 'Session', run.subjectId);
    block.appendChild(dl);
    var wrap = el('div', null, 'scroll');
    var table = el('table', null, 'report');
    var hr = el('tr');
    ['Test', 'Group', 'What was checked', 'Result', 'Detail'].forEach(function (h) { hr.appendChild(el('th', h)); });
    table.appendChild(hr);
    run.groups.forEach(function (g) {
      g.tests.forEach(function (t) {
        var row = el('tr');
        row.appendChild(el('td', t.id, 'mono'));
        row.appendChild(el('td', g.title));
        row.appendChild(el('td', t.title));
        var cell = el('td');
        cell.appendChild(el('span', RESULT[resultKey(t.result)][0], 'test-result result-' + resultKey(t.result)));
        row.appendChild(cell);
        row.appendChild(el('td', (t.message || '').trim()));
        table.appendChild(row);
      });
    });
    wrap.appendChild(table);
    block.appendChild(wrap);
    if (run.notes && run.notes.length) {
      block.appendChild(el('div', 'Also recorded for this exchange', 'field-label'));
      var notes = el('ul', null, 'evidence');
      run.notes.forEach(function (n) { notes.appendChild(el('li', n)); });
      block.appendChild(notes);
    }
    host.appendChild(block);
  }

  // Fetches a file with the token and hands it to the browser as a download.
  function downloadFile(path, name, method) {
    return fetch(path, { method: method || 'GET', headers: { 'Authorization': 'Bearer ' + token }, cache: 'no-store' })
      .then(function (resp) { return resp.ok ? resp.blob() : failure(resp); })
      .then(function (blob) {
        var url = URL.createObjectURL(blob);
        var link = document.createElement('a');
        link.href = url;
        link.download = name;
        document.body.appendChild(link);
        link.click();
        document.body.removeChild(link);
        setTimeout(function () { URL.revokeObjectURL(url); }, 10000);
      });
  }

  function stamp() { return new Date().toISOString().slice(0, 16).replace(/[-:]/g, '').replace('T', '-'); }

  $('suite-receiving').addEventListener('click', function () { suite.id = 'receiving'; suite.group = ''; suite.run = null; loadSuite(); });
  $('suite-sending').addEventListener('click', function () { suite.id = 'sending'; suite.group = ''; suite.run = null; loadSuite(); });
  $('suite-run').addEventListener('change', function () { loadSuite($('suite-run').value); });
  $('suite-run-all').addEventListener('click', function () {
    if (!token) { say('Enter the access token first.', true); return; }
    loadSuite('', true);
  });
  $('suite-new').addEventListener('click', function () { showView('send'); });
  $('suite-open').addEventListener('click', function () {
    if (!suite.run) { return; }
    if (suite.id === 'receiving') { showExchange(suite.run.subjectId); return; }
    api('/ode/sends/' + encodeURIComponent(suite.run.subjectId)).then(function (r) { return r.json(); })
      .then(function (s) { showView('sent'); showSentImages(s); }).catch(function (e) { suiteSay(e.message, true); });
  });
  $('suite-csv').addEventListener('click', function () {
    if (!suite.run) { return; }
    downloadFile('/ode/tests/' + suite.id + '/' + encodeURIComponent(suite.run.subjectId) + '/results.csv', 'ohia-' + suite.id + '-tests-' + stamp() + '.csv')
      .catch(function (e) { suiteSay(e.message, true); });
  });
  $('suite-csv-all').addEventListener('click', function () {
    downloadFile('/ode/tests/results.csv?suite=' + suite.id, 'ohia-' + suite.id + '-tests-all-' + stamp() + '.csv')
      .catch(function (e) { suiteSay(e.message, true); });
  });

  // ---------------------------------------------------------------- receiving practice: front desk and billing (UC07 interactions 3 and 5)
  // These two tabs show the treating practice's OWN record of the visit: the eligibility re-check, the guardian's
  // consent and the claims. No partner sends this. The server reads it from the prepared synthetic data.

  var practiceRecords = Object.create(null);

  function practiceRecordFor(idx, useCase) {
    var uc = useCase || 'uc07';
    if (!practiceRecords[uc]) {
      practiceRecords[uc] = api('/ode/practice/' + uc + '/record').then(function (r) { return r.json(); }).then(indexBundle);
      practiceRecords[uc].catch(function () { delete practiceRecords[uc]; });
    }
    var here = obj(all(idx, 'Patient')[0]);
    return practiceRecords[uc].then(function (rec) {
      var there = obj(all(rec, 'Patient')[0]);
      return str(here.id) && str(here.id) === str(there.id) ? rec : null;
    });
  }

  function ownRecordNote(host, text) {
    host.appendChild(el('p', text + ' This is the practice’s own record (prepared synthetic data), not something a partner sent.', 'provenance'));
  }

  function benefitText(b, which) {
    var o = obj(b);
    var money = obj(o[which + 'Money']);
    if (money.value !== undefined) { return '$' + Number(money.value).toFixed(2); }
    if (o[which + 'UnsignedInt'] !== undefined) { return String(o[which + 'UnsignedInt']); }
    return str(o[which + 'String']);
  }

  function loadDesk(host, idx) {
    clear(host);
    host.appendChild(el('p', 'Loading the visit record...', 'muted'));
    practiceRecordFor(idx).then(function (rec) {
      clear(host);
      if (!rec) { host.appendChild(el('p', 'This practice has no visit record for this patient yet.', 'empty pad')); return; }
      var answer = obj(all(rec, 'CoverageEligibilityResponse')[0]);
      var ins = obj(arr(answer.insurance)[0]);
      var consent = obj(all(rec, 'Consent')[0]);
      ownRecordNote(host, 'Checked at the consultation on ' + day(str(answer.created)) + '.');

      var elig = el('section', null, 'block');
      elig.id = 'desk-eligibility';
      var eh = el('div', null, 'block-head');
      eh.appendChild(el('h3', 'Eligibility on the day of service'));
      eh.appendChild(chip(ins.inforce ? 'Coverage active' : 'Coverage not active', ins.inforce ? 'good' : 'hot'));
      elig.appendChild(eh);
      var facts = el('div', null, 'pad field-grid');
      field(facts, 'Dental plan', display(rec, answer.insurer));
      field(facts, 'Benefit year', [str(obj(ins.benefitPeriod).start), str(obj(ins.benefitPeriod).end)].filter(Boolean).join(' to '));
      field(facts, 'Date of service', str(answer.servicedDate));
      field(facts, 'Checked', clock(str(answer.created)));
      elig.appendChild(facts);
      if (answer.disposition) { elig.appendChild(el('p', str(answer.disposition), 'pad doc-text')); }
      host.appendChild(elig);

      var rows = [];
      arr(ins.item).forEach(function (item) {
        var c = obj(arr(obj(item.productOrService).coding)[0]);
        var label = c.code ? c.code + ' ' + str(c.display) : str(item.name) || concept(item.category);
        arr(item.benefit).forEach(function (b, n) {
          rows.push({ label: n === 0 ? label : '', kind: concept(b.type), allowed: benefitText(b, 'allowed'), used: benefitText(b, 'used'),
            period: n === 0 ? concept(item.term) : '', auth: n === 0 && item.authorizationRequired ? chip('Authorization on file', 'calm') : '' });
        });
      });
      panelTable(host, 'Benefits and limits', ['Benefit', 'Kind', 'Allowed', 'Used', 'Period', ''], rows,
        function (x) { return [x.label, x.kind, x.allowed, x.used, x.period, x.auth]; }, 'The plan’s answer lists no benefits.');
      host.lastChild.id = 'desk-benefits';

      var cs = el('section', null, 'block');
      cs.id = 'desk-consent';
      var ch = el('div', null, 'block-head');
      ch.appendChild(el('h3', 'Consent to treatment'));
      ch.appendChild(chip(str(consent.status) === 'active' ? 'Consent on file' : 'No active consent', str(consent.status) === 'active' ? 'good' : 'hot'));
      cs.appendChild(ch);
      var by = resolve(rec, arr(consent.performer)[0]);
      var cf = el('div', null, 'pad field-grid');
      field(cf, 'Patient', display(rec, consent.patient));
      field(cf, 'Consent given by', by ? personName(by) + (concept(arr(by.relationship)[0]) ? ' (' + concept(arr(by.relationship)[0]) + ')' : '') : display(rec, arr(consent.performer)[0]));
      field(cf, 'Date', str(consent.dateTime));
      field(cf, 'Treating dentist', arr(obj(consent.provision).actor).map(function (a) { return resolve(rec, obj(a).reference); })
        .filter(function (x) { return x && x.resourceType !== 'RelatedPerson'; }).map(function (x) { return display(rec, { reference: x.resourceType + '/' + x.id }); })[0] || '');
      cs.appendChild(cf);
      var covered = el('ul', null, 'checks pad');
      arr(obj(consent.provision).code).forEach(function (c) {
        var x = obj(arr(obj(c).coding)[0]);
        covered.appendChild(el('li', str(x.code) + ' ' + str(x.display)));
      });
      cs.appendChild(el('p', 'Consent covers', 'pad field-label'));
      cs.appendChild(covered);
      var guardian = !!by && by.resourceType === 'RelatedPerson';
      var why = el('ul', null, 'steps pad');
      why.appendChild(stepLine(guardian ? 'pass' : 'fail', guardian ? 'The consent is from the guardian, not from the patient' : 'The consent does not name a guardian',
        'The patient is a minor, so the record must name the adult who consented.'));
      cs.appendChild(why);
      host.appendChild(cs);
    }).catch(function (e) {
      clear(host);
      host.appendChild(el('p', e.message, 'message error'));
    });
  }

  function loadBilling(host, idx) {
    clear(host);
    host.appendChild(el('p', 'Loading the claims...', 'muted'));
    practiceRecordFor(idx).then(function (rec) {
      clear(host);
      if (!rec) { host.appendChild(el('p', 'This practice has no claims for this patient yet.', 'empty pad')); return; }
      var claims = all(rec, 'ExplanationOfBenefit').slice().sort(function (a, b) { return str(a.created).localeCompare(str(b.created)); });
      var approved = obj(all(rec, 'ClaimResponse')[0]);
      ownRecordNote(host, claims.length + ' claims for this referral, one from each practice.');
      claims.forEach(function (c) {
        var box = el('section', null, 'block claim-block');
        var head = el('div', null, 'block-head');
        head.appendChild(el('h3', display(rec, c.provider) || 'Claim'));
        head.appendChild(chip(str(c.outcome) === 'queued' ? 'Submitted, awaiting the plan' : str(c.outcome), 'calm'));
        box.appendChild(head);
        var pa = arr(obj(arr(c.insurance)[0]).preAuthRef).map(str).join(', ');
        var facts = el('div', null, 'pad field-grid');
        field(facts, 'Claim', str(obj(arr(c.identifier)[0]).value));
        field(facts, 'Submitted', clock(str(c.created)));
        field(facts, 'Billed to', display(rec, c.insurer));
        field(facts, 'Rendering dentist', display(rec, obj(arr(c.careTeam)[0]).provider));
        field(facts, 'Diagnoses', arr(c.diagnosis).map(function (d) { return concept(obj(d).diagnosisCodeableConcept); }).filter(Boolean).join('; ') || 'None on this claim');
        field(facts, 'Prior authorization', pa || 'None on this claim');
        box.appendChild(facts);
        host.appendChild(box);
        panelTable(box, 'Lines', ['Date', 'Code', 'Service', 'Tooth', 'Charge'], arr(c.item), function (i) {
          var x = obj(arr(obj(i.productOrService).coding)[0]);
          return [str(i.servicedDate), el('span', str(x.code), 'code'), str(x.display), shortTooth(tooth([i.bodySite])), money(i.net)];
        }, 'No lines.');
        var total = obj(obj(arr(c.total)[0]).amount);
        box.appendChild(el('p', 'Total charged: ' + money(total), 'pad claim-total'));
        if (pa) {
          var match = str(approved.preAuthRef) === pa;
          var checks = el('ul', null, 'steps pad');
          checks.appendChild(stepLine(match ? 'pass' : 'fail', 'The authorization number on the claim is the one the plan issued',
            match ? pa + ', approved ' + day(str(approved.created)) : 'The plan issued ' + (str(approved.preAuthRef) || 'none')));
          box.appendChild(checks);
        }
      });
      host.appendChild(el('p', 'What the plan paid is in the plan’s own records: see the Family workspace, which reads them from the plan.', 'muted pad'));
    }).catch(function (e) {
      clear(host);
      host.appendChild(el('p', e.message, 'message error'));
    });
  }

  // ---------------------------------------------------------------- the HIE's routing strip (UC03)
  // When this server's HIE seat passed a referral on, the record shows who handed it to whom, and when.

  function loadRouteStrip(host, receiptId) {
    api('/ode/hie/routes?receiptId=' + encodeURIComponent(receiptId)).then(function (r) { return r.json(); }).then(function (routes) {
      var route = routes[0];
      if (!route) { return; }
      clear(host);
      host.hidden = false;
      host.appendChild(el('span', 'Route', 'alerts-label'));
      function stop(name, role, time) {
        var s = el('span', null, 'route-stop');
        s.appendChild(el('strong', name));
        s.appendChild(el('span', role + (time ? ', ' + clock(time) : ''), 'muted'));
        host.appendChild(s);
      }
      function arrow() { var a = el('span', '→', 'route-arrow'); a.setAttribute('aria-hidden', 'true'); host.appendChild(a); }
      stop(route.senderName || route.sender || 'Sender not named', 'sent it', '');
      arrow();
      stop(route.hub, 'health information exchange, received', route.receivedAt);
      arrow();
      stop(route.recipientName || route.recipient, 'delivered', route.forwardedAt);
      var carried = route.kind === 'records' ? 'Medical records sent ahead of the visit' : route.kind === 'summary' ? 'The visit summary for this recipient' : 'The referral';
      host.appendChild(el('span', carried + '. Passed on unchanged: ' + route.entries + ' records.', 'muted route-note'));
    }).catch(function () { /* no strip is shown if the log cannot be read */ });
  }

  $('sample-uc04a').addEventListener('click', function () {
    if (!token) { say('Enter the access token first.', true); return; }
    $('sample-uc04a').disabled = true;
    say('Loading this server\u2019s UC04a sample referral...');
    apiPost('/ode/admin/load-sample?useCase=uc04a').then(function (r) { return r.json(); }).then(function (receipt) {
      return loadInbox().then(function () { openChart(receipt.id); });
    }).catch(function (e) { say(e.message, true); }).then(function () { $('sample-uc04a').disabled = false; });
  });

  $('sample-uc03').addEventListener('click', function () {
    if (!token) { say('Enter the access token first.', true); return; }
    $('sample-uc03').disabled = true;
    say('Sending this server’s UC03 sample referral through the HIE seat...');
    apiPost('/ode/admin/route-sample?useCase=uc03').then(function (r) { return r.json(); }).then(function (route) {
      return loadInbox().then(function () { openChart(route.receiptId); });
    }).catch(function (e) { say(e.message, true); }).then(function () { $('sample-uc03').disabled = false; });
  });

  // ---------------------------------------------------------------- story: UC07 step by step, for someone who does not read FHIR
  // Fixed text, no data: each step says what happens with the exchange (dates and times are the UC07 narrative's own)
  // beside how the step is commonly done without it, and points at the workspace that shows it.
  // The "without" column is a general description. It is not a measurement and gives no figures.

  var STORY7 = [
    { when: 'July 8, 9:30 to 10:30', name: 'The handoff',
      who: ['Referring dentist', 'Treating dentist', 'Dental plan'],
      without: 'The referring office prints or faxes a referral form and mails or emails copies of the X-rays. The treating office types the patient, the insurance and the reason into its own system. The plan hears nothing until a claim or an authorization request arrives.',
      withIt: 'Dr. Parker examines Joe at 9:30. At 10:15 the referral goes straight into Dr. Garcia’s system with the diagnosis, notes, treatment plan, insurance, Joe’s asthma and medications, and a list of where to collect the X-rays. At 10:16 the plan is told a referral is under way. By 10:30 Dr. Garcia is looking at the X-rays.',
      see: [['referring', 'Referring practice', 'open Joe Castle and send, or troubleshoot'], ['practice', 'Receiving practice', 'the referral as it arrives'], ['payer', 'Dental plan', 'the referral notice']] },
    { when: 'July 9 to July 15', name: 'Three procedures, one authorization',
      who: ['Treating practice staff', 'Dental plan'],
      without: 'Staff look up the plan’s rules on a website or by phone, fill in a form on the plan’s portal, and upload or fax the notes and X-rays. If something is missing the request comes back and the wait starts again.',
      withIt: 'On July 9 the practice’s system asks the plan whether the treatment needs approval and what documents it wants, and reads what the plan already holds on Joe. On July 10 it submits one request for all three procedures; the plan collects the X-rays and the note itself. The plan approves on July 15, three business days later, with an authorization number valid for 180 days.',
      see: [['practice', 'Receiving practice', 'Joe Castle, Authorization and Plan’s record tabs'], ['payer', 'Dental plan', 'the request with its documents']] },
    { when: 'July 22, 9:30', name: 'Linda says yes',
      who: ['Front desk', 'Treating dentist', 'Guardian'],
      without: 'The front desk phones the plan or logs in to a portal to check that coverage is still active. The dentist asks about health history and medications again from scratch. Consent is a paper form in a folder.',
      withIt: 'Coverage is re-checked on the day: still active, benefits and limits shown, authorization on file. Dr. Garcia already has Joe’s asthma and medications from the referral and confirms them with his mother. Linda Castle’s consent is recorded as hers, for the three approved procedures.',
      see: [['practice', 'Receiving practice', 'Joe Castle, Eligibility & consent tab']] },
    { when: 'July 22, 10:00 to 1:35', name: 'Closing the loop',
      who: ['Treating dentist', 'Referring dentist'],
      without: 'The referring dentist often does not hear what happened unless someone sends a letter or the family mentions it at the next visit. A thank-you note and the clinical report can arrive as one scanned page.',
      withIt: 'Treatment is finished at 10:00. At 1:30 the summary, the procedures performed, the follow-up plan and the post-treatment X-ray arrive in Dr. Parker’s system, and the referral is marked complete at 1:35. The thank-you note arrives too, kept apart from the clinical record.',
      see: [['referring', 'Referring practice', 'Results returned']] },
    { when: 'July 23, 8:00 and 8:30', name: 'Billing two practices',
      who: ['Billers at both practices', 'Dental plan'],
      without: 'A biller retypes the authorization number from an email or a portal screen onto the claim. A wrong or missing number means a denied claim and a phone call.',
      withIt: 'Each practice bills the plan the next morning. The authorization number is already on Dr. Garcia’s claim because it came from the plan’s approval, and the plan can connect both claims to the referral it was told about on July 8.',
      see: [['practice', 'Receiving practice', 'Joe Castle, Billing tab']] },
    { when: 'July 28', name: 'What the family sees',
      who: ['Guardian', 'Dental plan'],
      without: 'A paper statement arrives in the mail some weeks later, or the family logs in to the plan’s own website.',
      withIt: 'Linda opens an app of her choice and reads both claims straight from the plan: what each dentist billed, what the plan paid, and that the family owes nothing.',
      see: [['family', 'Family', 'Joe’s claims, read from the plan']] }
  ];

  function renderStory7() {
    var host = $('story7');
    clear(host);
    var head = el('div', null, 'story7-head');
    head.appendChild(el('p', 'UC07: a root canal, a build-up and a crown for a 16-year-old on Texas Medicaid', 'patient-name'));
    head.appendChild(el('p', 'Joe Castle is referred by his dentist, Dr. Mary Parker, to Dr. Max Garcia. His plan, DentaQuest, must approve the treatment. Six steps, twenty days. All people and data are synthetic.', 'story7-sub'));
    host.appendChild(head);
    var cols = el('div', null, 'story7-row story7-cols');
    cols.appendChild(el('span', 'Step', 'field-label'));
    cols.appendChild(el('span', 'Without the exchange', 'field-label'));
    cols.appendChild(el('span', 'With the exchange', 'field-label'));
    host.appendChild(cols);
    STORY7.forEach(function (s, n) {
      var row = el('section', null, 'story7-row');
      var step = el('div', null, 'story7-step');
      step.appendChild(el('span', String(n + 1), 'story-n'));
      var words = el('div');
      words.appendChild(el('h3', s.name));
      words.appendChild(el('p', s.when, 'muted'));
      var who = el('p', null, 'story7-who');
      s.who.forEach(function (w) { who.appendChild(chip(w, 'plain')); });
      words.appendChild(who);
      step.appendChild(words);
      row.appendChild(step);
      row.appendChild(el('p', s.without, 'story7-before'));
      var after = el('div', null, 'story7-after');
      after.appendChild(el('p', s.withIt));
      s.see.forEach(function (x) {
        var see = el('p', null, 'row');
        var b = el('button', 'See it: ' + x[1], 'secondary small');
        b.type = 'button';
        b.title = x[2];
        b.addEventListener('click', function () { showRole(x[0]); });
        see.appendChild(b);
        see.appendChild(el('span', x[2], 'muted story7-where'));
        after.appendChild(see);
      });
      row.appendChild(after);
      host.appendChild(row);
    });
    host.appendChild(el('p', 'Dates and times in the right-hand column are the UC07 narrative’s. The left-hand column describes how these steps are commonly done by fax, phone, mail and web portal; it is a general description, not a measurement, and gives no figures. The narrative’s own statement is that no paper forms, portal logins or fax transmissions are used at any point.', 'provenance'));
  }

  // ---------------------------------------------------------------- referring practice: review a prepared referral and send it
  // A business user's side of sending. The referrals are this server's prepared synthetic ones; nothing is typed in.
  // The send panel has two modes: send to a recipient, or troubleshoot (build and check the referral, send nothing).

  var OUTBOX = [
    { useCase: 'uc07', what: 'Root-canal referral with radiographs' },
    { useCase: 'uc04a', what: 'Teledentistry referral with photos' },
    { useCase: 'uc03', what: 'Medical-to-dental referral through the HIE' }
  ];
  var outgoing = { open: '', mode: 'send', sent: Object.create(null) };

  function packageOf(useCase) {
    if (useCase === 'uc03') {
      // UC03 is not a seeded package: the server sends the published referral as it is, through the HIE
      return api('/ode/hie/sample').then(function (r) { return r.json(); }).then(function (bundle) {
        var idx3 = indexBundle(bundle);
        return { pkg: { seeded: true, ref: '', payloads: [], viaHie: true }, idx: idx3, f: referralOf(idx3) };
      }).catch(function () { return { pkg: { seeded: false, viaHie: true }, idx: null, f: null }; });
    }
    return api('/ode/package?useCase=' + encodeURIComponent(useCase)).then(function (r) { return r.json(); }).then(function (pkg) {
      if (!pkg.seeded) { return { pkg: pkg, idx: null, f: null }; }
      return api('/ode/package/bundle?useCase=' + encodeURIComponent(useCase)).then(function (r) { return r.json(); }).then(function (bundle) {
        var idx = indexBundle(bundle);
        return { pkg: pkg, idx: idx, f: referralOf(idx) };
      });
    });
  }

  function loadOutbox() {
    say('Loading the prepared referrals...');
    return Promise.all(OUTBOX.map(function (o) { return packageOf(o.useCase).then(function (p) { return { o: o, p: p }; }); })).then(function (items) {
      var host = $('outbox');
      clear(host);
      say('');
      host.appendChild(el('p', items.length + ' prepared referrals', 'work-count'));
      var list = el('ul', null, 'work');
      items.forEach(function (x) {
        var f = x.p.f;
        var li = el('li');
        var open = el('button', null, 'work-row');
        open.type = 'button';
        open.setAttribute('data-out', x.o.useCase);
        if (outgoing.open === x.o.useCase) { open.setAttribute('aria-current', 'true'); }
        var top = el('span', null, 'work-top');
        top.appendChild(el('span', f && f.patient ? f.patient : useCaseLabel(x.o.useCase) + ' referral', 'work-who'));
        top.appendChild(el('span', useCaseLabel(x.o.useCase), 'work-when'));
        open.appendChild(top);
        open.appendChild(el('span', f && f.service ? f.service : x.o.what, 'work-what'));
        var foot = el('span', null, 'work-foot');
        var done = outgoing.sent[x.o.useCase];
        foot.appendChild(done ? chip('Sent ' + clock(done.at), 'good') : chip(f ? 'Ready to send' : 'Not loaded yet', f ? 'calm' : ''));
        if (f && f.to) { foot.appendChild(el('span', 'To ' + f.to, 'work-from')); }
        open.appendChild(foot);
        open.addEventListener('click', function () { openOutgoing(x.o.useCase); });
        li.appendChild(open);
        list.appendChild(li);
      });
      host.appendChild(list);
      return loadReturned(host);
    }).catch(function (e) { say(e.message, true); });
  }

  // Results the treating practice sent back (interaction 4 of UC07 and UC04a): received Bundles whose referral Task is completed.
  function loadReturned(host) {
    return api('/ode/receipts?limit=30').then(function (r) { return r.json(); }).then(function (receipts) {
      return Promise.all(receipts.map(function (r) {
        return payloadOf(r.id).catch(function () { return null; }).then(function (p) { return { receipt: r, referral: p ? referralOf(indexBundle(p)) : null }; });
      }));
    }).then(function (rows) {
      return api('/ode/hie/routes?limit=200').then(function (r) { return r.json(); }).catch(function () { return []; }).then(function (routes) {
        var by = Object.create(null);
        routes.forEach(function (x) { if (x.receiptId) { by[x.receiptId] = x; } });
        rows.forEach(function (x) { x.route = by[x.receipt.id] || null; });
        return rows;
      });
    }).then(function (all) {
      var back = all.filter(function (x) { return x.referral && x.referral.closed; });
      var head = el('div', null, 'pane-head sub-head');
      head.appendChild(el('h2', 'Results returned'));
      var samples = el('span', null, 'toolbar');
      samples.setAttribute('role', 'group');
      samples.setAttribute('aria-label', 'Load a sample result');
      samples.appendChild(el('span', 'Load a sample', 'field-label'));
      [['uc07', 'out-sample-result', 'Joe Castle, root canal finished'], ['uc04a', 'out-sample-result-uc04a', 'Sarah Okonkwo, root canal finished']].forEach(function (x) {
        var sample = el('button', useCaseLabel(x[0]), 'secondary small');
        sample.type = 'button';
        sample.id = x[1];
        sample.title = 'This server\u2019s ' + useCaseLabel(x[0]) + ' result sample: ' + x[2];
        sample.addEventListener('click', function () {
          sample.disabled = true;
          say('Loading this server\u2019s sample of a closed referral...');
          apiPost('/ode/admin/load-sample?useCase=' + x[0] + '&interaction=4').then(function (r) { return r.json(); }).then(function (receipt) {
            outgoing.open = receipt.id;
            return loadOutbox().then(function () { return openReturned(receipt.id); });
          }).catch(function (e) { say(e.message, true); sample.disabled = false; });
        });
        samples.appendChild(sample);
      });
      head.appendChild(samples);
      host.appendChild(head);
      if (!back.length) { host.appendChild(el('p', 'No treating practice has reported back yet.', 'empty pad')); return; }
      host.appendChild(el('p', back.length + ' returned, newest first', 'work-count'));
      var list = el('ul', null, 'work');
      back.forEach(function (x) {
        var f = x.referral;
        var li = el('li');
        var open = el('button', null, 'work-row');
        open.type = 'button';
        open.setAttribute('data-returned', x.receipt.id);
        if (outgoing.open === x.receipt.id) { open.setAttribute('aria-current', 'true'); }
        var top = el('span', null, 'work-top');
        top.appendChild(el('span', f.patient || 'Referral ' + (x.receipt.referralId || ''), 'work-who'));
        top.appendChild(el('span', clock(x.receipt.receivedAt), 'work-when'));
        open.appendChild(top);
        open.appendChild(el('span', f.service || 'No service named', 'work-what'));
        var foot = el('span', null, 'work-foot');
        foot.appendChild(chip('Completed', 'good'));
        foot.appendChild(el('span', 'From ' + (f.to || 'the treating practice'), 'work-from'));
        if (x.route && x.route.recipientName) { foot.appendChild(el('span', 'To ' + x.route.recipientName, 'work-from')); }
        open.appendChild(foot);
        open.addEventListener('click', function () { openReturned(x.receipt.id); });
        li.appendChild(open);
        list.appendChild(li);
      });
      host.appendChild(list);
    });
  }

  function openReturned(receiptId) {
    outgoing.open = receiptId;
    say('Opening the result...');
    return Promise.all([api('/ode/receipts/' + encodeURIComponent(receiptId)).then(function (r) { return r.json(); }), payloadOf(receiptId),
      api('/ode/hie/routes?receiptId=' + encodeURIComponent(receiptId)).then(function (r) { return r.json(); }).catch(function () { return []; })]).then(function (got) {
      say('');
      renderReturned(got[0], got[1], got[2][0] || null);
      Array.prototype.forEach.call(document.querySelectorAll('#outbox .work-row'), function (b) {
        if (b.getAttribute('data-returned') === receiptId) { b.setAttribute('aria-current', 'true'); } else { b.removeAttribute('aria-current'); }
      });
    }).catch(function (e) { say(e.message, true); });
  }

  function textBlock(host, title, lines, cls) {
    var box = el('section', null, 'block' + (cls ? ' ' + cls : ''));
    var head = el('div', null, 'block-head');
    head.appendChild(el('h3', title));
    box.appendChild(head);
    lines.forEach(function (l) { if (l) { box.appendChild(l.nodeType ? l : el('p', l, 'pad doc-text')); } });
    host.appendChild(box);
    return box;
  }

  // The referring dentist's view of a referral that came back: what was done, the summary, the follow-up plan, the
  // post-treatment images, and, kept apart from all of that, any courtesy note.
  function renderReturned(r, payload, route) {
    releaseBlobs('out');
    var host = $('out');
    clear(host);
    $('out-empty').hidden = true;
    $('out-card').hidden = false;
    var idx = indexBundle(payload);
    var f = referralOf(idx);
    var sr = referralRequest(idx);
    var srKey = 'ServiceRequest/' + str(sr.id);
    var task = all(idx, 'Task').filter(function (t) { return refKey(obj(t.focus).reference) === srKey; })[0] || {};
    // one visit can produce a different summary for each recipient: show the one this delivery carried
    var mine = route && route.what ? idx.byRef[route.what] : null;
    var summary = obj(mine && mine.resourceType === 'ClinicalImpression' ? mine : all(idx, 'ClinicalImpression')[0]);
    var delivery = all(idx, 'Task').filter(function (t) { return summary.id && refKey(obj(t.focus).reference) === 'ClinicalImpression/' + str(summary.id); })[0] || {};
    var raised = arr(delivery.output).map(function (o) { return resolve(idx, obj(o).valueReference); }).filter(function (x) { return x && x.resourceType === 'Flag'; });
    var plan = obj(all(idx, 'CarePlan')[0]);
    var done = all(idx, 'Procedure').filter(function (p) { return arr(p.basedOn).some(function (b) { return refKey(obj(b).reference) === srKey; }); });
    if (!done.length && summary.encounter) {
      done = all(idx, 'Procedure').filter(function (p) { return refKey(obj(p.encounter).reference) === refKey(obj(summary.encounter).reference); });
    }
    // a summary can also name what was done and what is only ordered
    var named = arr(summary.supportingInfo).map(function (x) { return resolve(idx, x); }).filter(Boolean);
    named.forEach(function (x) { if (x.resourceType === 'Procedure' && done.indexOf(x) < 0) { done.push(x); } });
    var ordered = named.filter(isOpenOrder);
    var isPerson = function (ref) { var t = refKey(obj(ref).reference).split('/')[0]; return t === 'Practitioner' || t === 'PractitionerRole'; };
    var notes = all(idx, 'Communication').filter(function (c) { return arr(c.recipient).some(isPerson); });

    host.appendChild(recordHeader(idx, f, function (strip) {
      var st = field(strip, 'Referral', '');
      clear(st.lastChild);
      st.lastChild.appendChild(chip('Completed', 'good'));
      field(strip, 'Treated by', f.to);
      field(strip, 'Reported back', day(str(task.lastModified) || str(summary.date)));
      field(strip, 'Referral id', r.referralId);
    }));
    var prov = el('p', 'Received from ' + (f.to || 'the treating practice') + ' on ' + clock(r.receivedAt) + '. Read-only. ', 'provenance');
    prov.appendChild(exchangeButton(r.id));
    host.appendChild(prov);
    var strip = el('div', null, 'route-strip');
    strip.hidden = true;
    host.appendChild(strip);
    loadRouteStrip(strip, r.id);
    var panels = el('div', null, 'rec-panels');
    var panel = el('div', null, 'rec-panel');
    panels.appendChild(panel);
    host.appendChild(panels);

    if (raised.length) {
      var warn = el('div', null, 'alerts');
      warn.id = 'ret-flags';
      warn.appendChild(el('span', 'Sent with this summary', 'alerts-label'));
      raised.forEach(function (x) { warn.appendChild(chip(concept(x.code) || 'Flag', 'hot')); });
      panel.appendChild(warn);
    }
    textBlock(panel, (route && route.recipientName ? 'Summary for ' + route.recipientName : 'Treatment summary'), [
      str(summary.summary) || 'No summary was sent.',
      summary.id ? el('p', [display(idx, summary.assessor), day(str(summary.date))].filter(Boolean).join(', '), 'pad muted') : null
    ]).id = 'ret-summary';

    panelTable(panel, 'Treatment performed', ['Date', 'Code', 'Procedure', 'Tooth', 'Performed by'], done, function (p) {
      var c = obj(arr(obj(p.code).coding)[0]);
      return [day(str(p.performedDateTime) || str(obj(p.performedPeriod).start)), str(c.code), str(c.display) || concept(p.code),
        shortTooth(tooth(p.bodySite)), display(idx, obj(arr(p.performer)[0]).actor)];
    }, 'No completed procedure was sent for this referral.');
    if (ordered.length) { orderedTable(panel, ordered); }

    panelTable(panel, 'Follow-up plan', ['Recommendation', 'Status'], arr(plan.activity), function (a) {
      return [planItem(idx, a) || concept(obj(obj(a).detail).code), planStatus(idx, a)];
    }, 'No follow-up plan was sent.');

    // images, grouped by the image list they came in, newest list first
    var lists = all(idx, 'List').slice().sort(function (a, b) { return str(b.date).localeCompare(str(a.date)); });
    var pictures = r.objects.filter(function (o) { return o.viewable && o.fileKey; });
    var img = el('section', null, 'block');
    var imgHead = el('div', null, 'block-head');
    imgHead.appendChild(el('h3', 'Images'));
    imgHead.appendChild(el('span', String(pictures.length), 'count'));
    img.appendChild(imgHead);
    if (!pictures.length) { img.appendChild(el('p', 'No images arrived with this result.', 'empty pad')); }
    lists.forEach(function (l) {
      var mine = pictures.filter(function (o) { return o.manifestId === str(l.id); });
      if (!mine.length) { return; }
      img.appendChild(el('p', (str(l.title) || 'Image list ' + str(l.id)) + (l.date ? ' (' + day(str(l.date)) + ')' : ''), 'pad field-label'));
      var thumbs = el('div', null, 'thumbs pad');
      img.appendChild(thumbs);
      addThumbs(thumbs, 'out', mine.map(function (o) {
        var entry = idx.byRef['DocumentReference/' + o.entryId];
        return { path: '/ode/receipts/' + encodeURIComponent(r.id) + '/images/' + encodeURIComponent(o.fileKey),
          label: str(obj(obj(arr(obj(entry).content)[0]).attachment).title) || o.entryId, meta: o.declaredContentType + ', ' + o.bytes + ' bytes' };
      }));
    });
    panel.appendChild(img);

    var supporting = arr(summary.supportingInfo).concat(arr(summary.investigation).reduce(function (a, i) { return a.concat(arr(obj(i).item)); }, []))
      .map(function (ref) { return resolve(idx, ref); }).filter(function (d) { return d && d.resourceType === 'DocumentReference' && !isImageEntry(d); });
    var seen = Object.create(null);
    supporting.filter(function (d) { if (seen[d.id]) { return false; } seen[d.id] = true; return true; }).forEach(function (d) {
      var a = obj(obj(arr(d.content)[0]).attachment);
      textBlock(panel, str(a.title) || concept(d.type) || 'Clinical note', [inlineText(a) || 'This document was sent in a form this page does not show.']);
    });

    panelTable(panel, 'Referral trail', ['Step', 'Record'], arr(task.output), function (o) {
      var target = resolve(idx, obj(o).valueReference);
      return [str(obj(obj(o).type).text) || concept(obj(o).type), target ? target.resourceType : refKey(obj(obj(o).valueReference).reference)];
    }, 'The Task lists no results.');

    if (notes.length) {
      var apart = el('section', null, 'block apart');
      apart.id = 'ret-notes';
      var ah = el('div', null, 'block-head');
      ah.appendChild(el('h3', 'Messages'));
      ah.appendChild(chip('Not part of the clinical record', ''));
      apart.appendChild(ah);
      notes.forEach(function (c) {
        var m = el('div', null, 'pad note-msg');
        m.appendChild(el('p', arr(c.payload).map(function (p) { return str(obj(p).contentString); }).filter(Boolean).join(' '), 'doc-text'));
        m.appendChild(el('p', [display(idx, c.sender), clock(str(c.sent))].filter(Boolean).join(', '), 'muted'));
        apart.appendChild(m);
      });
      panel.appendChild(apart);
    }
  }

  function openOutgoing(useCase) {
    outgoing.open = useCase;
    say('Opening the referral...');
    return packageOf(useCase).then(function (p) {
      if (p.idx) { return p; }
      say('Loading this server’s prepared data for ' + useCaseLabel(useCase) + '...');
      return apiPost('/ode/admin/seed?useCase=' + encodeURIComponent(useCase)).then(function () { return packageOf(useCase); });
    }).then(function (p) {
      say('');
      renderOutgoing(useCase, p);
      return loadOutbox();
    }).catch(function (e) { say(e.message, true); });
  }

  function renderOutgoing(useCase, p) {
    releaseBlobs('out');
    var host = $('out');
    clear(host);
    $('out-empty').hidden = true;
    $('out-card').hidden = false;
    var idx = p.idx;
    var f = p.f;
    host.appendChild(recordHeader(idx, f, function (strip) {
      field(strip, 'Referral for', f.service);
      if (f.priority) { field(strip, 'Priority', f.priority); }
      if (f.seenBy) { field(strip, 'To be seen by', day(f.seenBy)); }
      field(strip, 'Tooth', f.tooth ? shortTooth(f.tooth) : '');
      field(strip, 'Use case', useCaseLabel(useCase));
    }));
    host.appendChild(el('p', p.pkg.viaHie
      ? 'Outgoing referral from a pediatric practice to a dental health center, prepared synthetic data. The two are not connected to each other: it travels through a health information exchange. Read-only.'
      : 'Outgoing referral, prepared synthetic data (version ' + String(p.pkg.ref || '').slice(0, 7) + '). Read-only: review it, then send it or troubleshoot it below.', 'provenance'));
    var panels = el('div', null, 'rec-panels');
    var panel = el('div', null, 'rec-panel');
    panels.appendChild(panel);
    host.appendChild(panels);

    var cols = el('div', null, 'two-col');
    var who = el('section', null, 'block');
    var whoHead = el('div', null, 'block-head');
    whoHead.appendChild(el('h3', 'Referral'));
    who.appendChild(whoHead);
    var whoBody = el('div', null, 'pad field-grid');
    field(whoBody, 'Referring provider', [f.from, f.fromPractice].filter(Boolean).join(', '));
    field(whoBody, 'Referred to', f.to);
    field(whoBody, 'Reason', f.reasons.map(function (r) { return typeof r === 'string' ? r : [r.code, r.text].filter(Boolean).join(' '); }).join('; '));
    field(whoBody, 'Requested', f.requested.map(function (r) { return [r.code, r.text].filter(Boolean).join(' '); }).join('; ') || f.service);
    field(whoBody, 'Date written', day(f.asked));
    who.appendChild(whoBody);
    cols.appendChild(who);
    var ins = el('section', null, 'block');
    var insHead = el('div', null, 'block-head');
    insHead.appendChild(el('h3', 'Insurance on file'));
    ins.appendChild(insHead);
    var insBody = el('div', null, 'pad field-grid');
    field(insBody, 'Dental plan', f.payer);
    field(insBody, 'Plan', f.plan);
    field(insBody, 'Member id', f.memberId);
    field(insBody, 'Subscriber', [f.subscriber, f.relationship].filter(Boolean).join(', '));
    ins.appendChild(insBody);
    cols.appendChild(ins);
    panel.appendChild(cols);

    var att = el('section', null, 'block');
    var attHead = el('div', null, 'block-head');
    attHead.appendChild(el('h3', 'Images attached'));
    attHead.appendChild(el('span', String((p.pkg.payloads || []).length), 'count'));
    att.appendChild(attHead);
    att.appendChild(el('p', 'The images are not put inside the referral. The referral carries a list, and the recipient collects each image from this server.', 'muted pad'));
    var thumbs = el('div', null, 'thumbs pad');
    att.appendChild(thumbs);
    addThumbs(thumbs, 'out', (p.pkg.payloads || []).map(function (x) {
      return { path: '/ode/package/images/' + encodeURIComponent(useCase) + '/' + encodeURIComponent(x.entryId), label: x.entryId, meta: x.contentType + ', ' + x.size + ' bytes' };
    }));
    if (!p.pkg.viaHie) { panel.appendChild(att); }

    var send = el('section', null, 'block');
    var sendHead = el('div', null, 'block-head');
    sendHead.appendChild(el('h3', 'Send this referral'));
    var pick = el('span', null, 'suite-pick');
    pick.setAttribute('role', 'group');
    pick.setAttribute('aria-label', 'Where it goes');
    [['send', 'Send to a recipient'], ['check', 'Troubleshoot (nothing is sent)']].forEach(function (m) {
      var b = el('button', m[1], 'seg');
      b.type = 'button';
      b.id = 'out-mode-' + m[0];
      b.setAttribute('aria-pressed', outgoing.mode === m[0] ? 'true' : 'false');
      b.addEventListener('click', function () { outgoing.mode = m[0]; renderOutgoing(useCase, p); });
      pick.appendChild(b);
    });
    sendHead.appendChild(pick);
    send.appendChild(sendHead);
    var body = el('div', null, 'pad out-send');
    body.id = 'out-send';
    send.appendChild(body);
    panel.appendChild(send);
    if (outgoing.mode !== 'send') { renderCheckMode(body, useCase); }
    else if (p.pkg.viaHie) { renderHieSendMode(body, f); }
    else { renderSendMode(body, useCase, f); }
  }

  function stepLine(result, text, detail) {
    var li = el('li', null, 'step');
    li.appendChild(resultMark(result));
    var words = el('span', null, 'step-words');
    words.appendChild(el('span', text, 'check-name'));
    if (detail) { words.appendChild(el('span', detail, 'muted step-detail')); }
    li.appendChild(words);
    return li;
  }

  function renderSendMode(body, useCase, f) {
    body.appendChild(el('p', 'The referral goes to the recipient’s system now. They receive the referral and then collect its images from this server.', 'muted'));
    var form = el('form', null, 'out-form');
    form.autocomplete = 'off';
    var row = el('p', null, 'field');
    var label = el('label', 'Recipient');
    label.htmlFor = 'out-recipient';
    row.appendChild(label);
    var select = el('select');
    select.id = 'out-recipient';
    var self = el('option', 'This server’s receiving practice (stays inside this server)');
    self.value = '';
    select.appendChild(self);
    clients.forEach(function (c) {
      var o = el('option', c.clientId + ' (a registered partner system)');
      o.value = c.clientId;
      select.appendChild(o);
    });
    row.appendChild(select);
    form.appendChild(row);

    var more = el('details', null, 'out-more');
    more.appendChild(el('summary', 'Connection details'));
    var t = el('p', null, 'field');
    var tl = el('label', 'Their FHIR address');
    tl.htmlFor = 'out-target';
    t.appendChild(tl);
    var target = el('input');
    target.id = 'out-target';
    target.type = 'text';
    target.spellcheck = false;
    t.appendChild(target);
    more.appendChild(t);
    var k = el('p', null, 'field');
    var kl = el('label', 'Their access token (optional, used for this one send, never stored)');
    kl.htmlFor = 'out-bearer';
    k.appendChild(kl);
    var bearer = el('input');
    bearer.id = 'out-bearer';
    bearer.type = 'password';
    bearer.autocomplete = 'off';
    k.appendChild(bearer);
    more.appendChild(k);
    form.appendChild(more);
    function sync() {
      var c = clients.filter(function (x) { return x.clientId === select.value; })[0];
      more.hidden = !c;
      target.value = c && c.allowedTargetPrefixes && c.allowedTargetPrefixes.length ? c.allowedTargetPrefixes[0] : '';
      more.open = !!c && !target.value;
    }
    select.addEventListener('change', sync);
    sync();

    var go = el('button', 'Send referral');
    go.type = 'submit';
    go.id = 'out-go';
    var act = el('p');
    act.appendChild(go);
    form.appendChild(act);
    body.appendChild(form);
    var result = el('div', null, 'out-result');
    result.id = 'out-result';
    body.appendChild(result);
    if (outgoing.sent[useCase]) { renderSent(result, useCase); }

    form.addEventListener('submit', function (ev) {
      ev.preventDefault();
      var who = select.value;
      if (who && !target.value.trim()) { more.open = true; say('Enter the recipient’s FHIR address.', true); return; }
      if (who && !window.confirm('Send ' + (f.patient || 'this') + '’s referral to ' + who + ' at ' + target.value.trim() + '?')) { return; }
      go.disabled = true;
      clear(result);
      result.appendChild(el('p', 'Sending...', 'muted'));
      var sending = who
        ? apiPost('/ode/send', (function () {
          var b = { clientId: who, targetBaseUrl: target.value.trim(), useCase: useCase };
          if (bearer.value) { b.targetBearerToken = bearer.value; }
          return b;
        }())).then(function (r) { return r.json(); }).then(function (s) { return { at: s.at, to: who, sendId: s.sendId }; })
        : apiPost('/ode/admin/load-sample?useCase=' + encodeURIComponent(useCase)).then(function (r) { return r.json(); })
          .then(function (receipt) { return { at: receipt.receivedAt, to: '', receipt: receipt }; });
      sending.then(function (sent) {
        outgoing.sent[useCase] = sent;
        say('');
        renderSent(result, useCase);
        loadOutbox();
      }).catch(function (e) {
        clear(result);
        result.appendChild(el('p', e.message, 'message error'));
      }).then(function () { bearer.value = ''; go.disabled = false; });
    });
  }

  // UC03 goes through a health information exchange. The sender chooses which exchange carries it (this server's own
  // HIE seat or a partner's) and, with this server's seat, who receives it (this server's dental receiver or a partner's).
  function renderHieSendMode(body, f) {
    body.appendChild(el('p', 'The referral goes to a health information exchange, and the exchange delivers it to the dental practice. This server can play the exchange, the receiver, or both, so a partner can bring either one.', 'muted'));
    var form = el('form', null, 'out-form');
    form.autocomplete = 'off';
    function chooser(id, labelText, first) {
      var row = el('p', null, 'field');
      var label = el('label', labelText);
      label.htmlFor = id;
      row.appendChild(label);
      var select = el('select');
      select.id = id;
      var own = el('option', first);
      own.value = '';
      select.appendChild(own);
      clients.forEach(function (c) {
        var o = el('option', c.clientId + ' (a registered partner system)');
        o.value = c.clientId;
        select.appendChild(o);
      });
      row.appendChild(select);
      form.appendChild(row);
      return { row: row, select: select };
    }
    var stepRow = el('p', null, 'field');
    var stepLabel = el('label', 'Message');
    stepLabel.htmlFor = 'out-step';
    stepRow.appendChild(stepLabel);
    var stepSelect = el('select');
    stepSelect.id = 'out-step';
    [['1', 'The referral (pediatrician to dentist)'], ['2', 'Medical records ahead of the visit (pediatrician to dentist)'],
      ['4', 'The dentist’s two summaries (to the pediatrician and to the endocrinologist)']].forEach(function (o) {
      var opt = el('option', o[1]);
      opt.value = o[0];
      stepSelect.appendChild(opt);
    });
    stepRow.appendChild(stepSelect);
    form.appendChild(stepRow);
    var via = chooser('out-via', 'Send through', 'This server’s HIE seat (Connie)');
    var to = chooser('out-to', 'Deliver to', 'This server’s dental receiver');
    var more = el('details', null, 'out-more');
    more.appendChild(el('summary', 'Partner’s access token'));
    var k = el('p', null, 'field');
    var kl = el('label', 'Their access token (optional, used for this one send, never stored)');
    kl.htmlFor = 'out-hie-bearer';
    k.appendChild(kl);
    var bearer = el('input');
    bearer.id = 'out-hie-bearer';
    bearer.type = 'password';
    bearer.autocomplete = 'off';
    k.appendChild(bearer);
    more.appendChild(k);
    form.appendChild(more);
    var note = el('p', null, 'muted');
    form.appendChild(note);
    function sync() {
      to.row.hidden = !!via.select.value || stepSelect.value === '4';
      if (to.row.hidden) { to.select.value = ''; }
      more.hidden = !via.select.value && !to.select.value;
      note.textContent = via.select.value ? 'A partner’s exchange decides where the referral goes next. If it delivers to this server, the referral appears in the Receiving practice workspace.' : '';
    }
    via.select.addEventListener('change', sync);
    to.select.addEventListener('change', sync);
    stepSelect.addEventListener('change', sync);
    sync();
    var go = el('button', 'Send');
    go.type = 'submit';
    go.id = 'out-go';
    var act = el('p');
    act.appendChild(go);
    form.appendChild(act);
    body.appendChild(form);
    var result = el('div', null, 'out-result');
    result.id = 'out-result';
    body.appendChild(result);
    if (outgoing.sent.uc03) { renderHieSent(result); }

    form.addEventListener('submit', function (ev) {
      ev.preventDefault();
      var partner = via.select.value || to.select.value;
      if (partner && !window.confirm('Send ' + (f.patient || 'this') + '’s referral ' + (via.select.value ? 'to ' + partner + '’s exchange' : 'through Connie to ' + partner) + '?')) { return; }
      var req = { step: Number(stepSelect.value) };
      if (via.select.value) { req.via = via.select.value; } else if (to.select.value) { req.to = to.select.value; }
      if (partner && bearer.value) { req.targetBearerToken = bearer.value; }
      go.disabled = true;
      clear(result);
      result.appendChild(el('p', 'Sending...', 'muted'));
      apiPost('/ode/send/uc03', req).then(function (r) { return r.json(); }).then(function (sent) {
        sent.at = sent.route ? sent.route.receivedAt : sent.send.at;
        outgoing.sent.uc03 = sent;
        say('');
        renderHieSent(result);
        loadOutbox();
      }).catch(function (e) {
        clear(result);
        result.appendChild(el('p', e.message, 'message error'));
      }).then(function () { bearer.value = ''; go.disabled = false; });
    });
  }

  function renderHieSent(host) {
    var sent = outgoing.sent.uc03;
    clear(host);
    var box = el('div', null, 'out-status');
    var steps = el('ul', null, 'steps');
    var acts = el('p', null, 'row');
    function button(text, id, fn) {
      var b = el('button', text, 'secondary small');
      b.type = 'button';
      b.id = id;
      b.addEventListener('click', fn);
      acts.appendChild(b);
    }
    if (sent.routes && sent.routes.length > 1) {
      var allOk = sent.routes.every(function (x) { return x.outcome === 'delivered'; });
      box.appendChild(el('p', allOk ? 'Delivered through ' + sent.routes[0].hub + ' to ' + sent.routes.length + ' recipients' : 'Not every recipient was reached', 'out-headline' + (allOk ? '' : ' bad')));
      sent.routes.forEach(function (x) {
        steps.appendChild(stepLine(x.outcome === 'delivered' ? 'pass' : 'fail', (x.recipientName || x.recipient) + ': ' + x.outcome,
          (x.what || '') + ', delivered to ' + (x.deliveredTo === 'this server' ? 'this server’s stand-in for that practice' : x.deliveredTo) + '.'));
      });
      box.appendChild(steps);
    } else if (sent.route) {
      var r = sent.route;
      var ok = r.outcome === 'delivered';
      var who = r.deliveredTo === 'this server' ? 'this server’s dental receiver' : r.deliveredTo;
      box.appendChild(el('p', ok ? 'Delivered through ' + r.hub + ' to ' + who + ' at ' + clock(r.forwardedAt) : 'Not delivered: ' + r.outcome, 'out-headline' + (ok ? '' : ' bad')));
      steps.appendChild(stepLine('pass', r.hub + ' received ' + (r.kind === 'records' ? 'the medical records' : r.kind === 'summary' ? 'the summary' : 'the referral'), 'From ' + (r.senderName || r.sender || 'the sender') + ', ' + r.entries + ' records, ' + clock(r.receivedAt)));
      steps.appendChild(stepLine(ok ? 'pass' : 'fail', ok ? 'Passed on unchanged to ' + (r.recipientName || r.recipient) : 'Could not be passed on to ' + (r.recipientName || r.recipient),
        ok ? 'Delivered to ' + who + '.' : (r.detail || '')));
      box.appendChild(steps);
      if (r.receiptId) {
        button('Open it at the receiving practice', 'out-open-practice', function () { showRole('practice'); openChart(r.receiptId); });
        button('See the developer’s test results', 'out-open-tests', function () { openSuite('receiving', r.receiptId); });
      }
    } else {
      var s = sent.send;
      var delivered = s.outcome === 'delivered';
      box.appendChild(el('p', delivered ? 'Handed to ' + s.clientId + '’s exchange at ' + clock(s.at) : 'Not accepted by ' + s.clientId + '’s exchange: ' + s.outcome, 'out-headline' + (delivered ? '' : ' bad')));
      steps.appendChild(stepLine(delivered ? 'pass' : 'fail', delivered ? 'Their exchange accepted the referral' : 'Their exchange did not accept the referral',
        'Referral ' + (s.referralId || '') + '. ' + (delivered ? '' : (s.error || s.targetResponseExcerpt || ''))));
      if (delivered) { steps.appendChild(stepLine('wait', 'Delivery to the dental practice is their exchange’s to do', 'If it delivers to this server, the referral appears in the Receiving practice workspace.')); }
      box.appendChild(steps);
      button('See the developer’s test results', 'out-open-tests', function () { openSuite('sending', s.sendId); });
    }
    box.appendChild(acts);
    host.appendChild(box);
  }

  // What happened to the last send of this referral, in a business user's words. For a partner it reads the sending
  // tests, so it can be asked again while the partner collects the images.
  function renderSent(host, useCase) {
    var sent = outgoing.sent[useCase];
    clear(host);
    var box = el('div', null, 'out-status');
    host.appendChild(box);
    var steps = el('ul', null, 'steps');
    var acts = el('p', null, 'row');
    function button(text, id, fn) {
      var b = el('button', text, 'secondary small');
      b.type = 'button';
      b.id = id;
      b.addEventListener('click', fn);
      acts.appendChild(b);
    }
    if (sent.receipt) {
      var r = sent.receipt;
      var saved = r.objects.filter(function (o) { return o.status === 'saved'; }).length;
      box.appendChild(el('p', 'Delivered to this server’s receiving practice at ' + clock(sent.at), 'out-headline'));
      steps.appendChild(stepLine(r.accepted ? 'pass' : 'fail', 'Referral received', 'Referral ' + (r.referralId || '') + ', ' + r.hapiEntries + ' records stored'));
      steps.appendChild(stepLine(saved === r.objects.length ? 'pass' : 'fail', 'Images at the receiving practice', saved + ' of ' + r.objects.length
        + '. Copied inside this server: no partner system was called.'));
      box.appendChild(steps);
      button('Open it at the receiving practice', 'out-open-practice', function () { showRole('practice'); openChart(r.id); });
      button('See the developer’s test results', 'out-open-tests', function () { openSuite('receiving', r.id); });
      box.appendChild(acts);
      return;
    }
    box.appendChild(el('p', 'Checking what happened...', 'muted'));
    api('/ode/tests/sending/' + encodeURIComponent(sent.sendId)).then(function (x) { return x.json(); }).then(function (run) {
      var by = Object.create(null);
      run.groups.forEach(function (g) { g.tests.forEach(function (t) { by[t.id] = t; }); });
      var reached = by['SND-1.2'];
      var accepted = by['SND-1.3'];
      var token = by['SND-2.1'];
      var images = by['SND-2.3'];
      var delivered = accepted.result === 'pass';
      clear(box);
      box.appendChild(el('p', delivered ? 'Delivered to ' + sent.to + ' at ' + clock(sent.at)
        : reached.result === 'fail' ? 'Not delivered: ' + sent.to + '’s system could not be reached' : 'Not delivered: ' + sent.to + '’s system refused the referral',
        'out-headline' + (delivered ? '' : ' bad')));
      steps.appendChild(stepLine(delivered ? 'pass' : 'fail', 'Referral ' + (delivered ? 'accepted by their system' : 'not accepted'),
        'Referral ' + (run.referralId || '') + '. ' + (delivered ? '' : (reached.result === 'fail' ? reached.message : accepted.message))));
      if (delivered) {
        steps.appendChild(stepLine(token.result, token.result === 'pass' ? 'They signed in to collect the attachments' : token.result === 'wait' ? 'They have not signed in to collect the attachments yet' : 'Their sign-in to collect the attachments was refused', token.message));
        steps.appendChild(stepLine(images.result, images.result === 'pass' ? 'They collected every attachment' : 'Attachments collected by their system', images.message));
      }
      box.appendChild(steps);
      if (delivered && images.result === 'wait') { button('Check again', 'out-recheck', function () { renderSent(host, useCase); }); }
      button('See the developer’s test results', 'out-open-tests', function () { openSuite('sending', sent.sendId); });
      box.appendChild(acts);
    }).catch(function (e) {
      clear(box);
      box.appendChild(el('p', e.message, 'message error'));
    });
  }

  function renderCheckMode(body, useCase) {
    body.appendChild(el('p', 'Nothing leaves this server. It builds the referral exactly as it would be sent and checks that every piece is there, so a problem can be found before a partner sees it.', 'muted'));
    var act = el('p', null, 'row');
    var go = el('button', 'Check this referral');
    go.type = 'button';
    go.id = 'out-check';
    act.appendChild(go);
    body.appendChild(act);
    var result = el('div', null, 'out-result');
    result.id = 'out-result';
    body.appendChild(result);
    go.addEventListener('click', function () {
      go.disabled = true;
      clear(result);
      result.appendChild(el('p', 'Building and checking...', 'muted'));
      apiPost('/ode/send/preview?useCase=' + encodeURIComponent(useCase)).then(function (r) { return r.json(); }).then(function (pre) {
        clear(result);
        var run = pre.run;
        var failed = run.summary.fail || 0;
        var total = run.groups.reduce(function (n, g) { return n + g.tests.length; }, 0);
        var box = el('div', null, 'out-status');
        var skipped = run.summary.skip || 0;
        box.appendChild(el('p', failed ? failed + ' of ' + total + ' checks found a problem. Nothing was sent.'
          : skipped ? (total - skipped) + ' checks passed and ' + skipped + ' do not apply. Nothing was sent.' : 'All ' + total + ' checks passed. Nothing was sent.',
          'out-headline' + (failed ? ' bad' : '')));
        box.appendChild(el('p', 'These checks are structural: the pieces are present and point at each other. They do not validate against FHIR profiles.', 'muted'));
        var acts = el('p', null, 'row');
        var csv = el('button', 'Export the checks (CSV)', 'secondary small');
        csv.type = 'button';
        csv.id = 'out-csv';
        csv.addEventListener('click', function () {
          downloadFile('/ode/send/preview/results.csv?useCase=' + encodeURIComponent(useCase), 'ohia-outgoing-' + useCase + '-checks-' + stamp() + '.csv', 'POST')
            .catch(function (e) { say(e.message, true); });
        });
        acts.appendChild(csv);
        var raw = JSON.stringify(pre.bundle, null, 2);
        var json = el('button', 'Download the referral (FHIR JSON)', 'secondary small');
        json.type = 'button';
        json.id = 'out-json';
        json.addEventListener('click', function () {
          var url = URL.createObjectURL(new Blob([raw], { type: 'application/fhir+json' }));
          var link = document.createElement('a');
          link.href = url;
          link.download = 'ohia-outgoing-' + useCase + '-referral.json';
          document.body.appendChild(link);
          link.click();
          document.body.removeChild(link);
          setTimeout(function () { URL.revokeObjectURL(url); }, 10000);
        });
        acts.appendChild(json);
        box.appendChild(acts);
        result.appendChild(box);
        run.groups.forEach(function (g) { result.appendChild(renderGroup(g, false)); });

        var counts = Object.create(null);
        arr(pre.bundle.entry).forEach(function (e) { var t = str(obj(obj(e).resource).resourceType) || '(none)'; counts[t] = (counts[t] || 0) + 1; });
        panelTable(result, 'What would be sent', ['Kind of record', 'How many'],
          Object.keys(counts).sort().map(function (t) { return { t: t, n: counts[t] }; }), function (x) { return [x.t, x.n]; }, 'Nothing.');
        var source = el('details', null, 'out-more');
        source.appendChild(el('summary', 'The referral as FHIR JSON (' + raw.length + ' characters)'));
        source.appendChild(el('pre', raw, 'raw'));
        result.appendChild(source);
      }).catch(function (e) {
        clear(result);
        result.appendChild(el('p', e.message, 'message error'));
      }).then(function () { go.disabled = false; });
    });
  }

  $('out-refresh').addEventListener('click', function () {
    if (!token) { say('Enter the access token first.', true); return; }
    loadOutbox();
  });

  $('forget').addEventListener('click', function () {
    token = '';
    storeToken('');
    $('token').value = '';
    practiceRecords = Object.create(null);
    planRules = null;
    outgoing = { open: '', mode: 'send', sent: Object.create(null) };
    clear($('outbox'));
    clear($('out'));
    $('out-card').hidden = true;
    $('out-empty').hidden = false;
    releaseBlobs('out');
    suite.runs = [];
    suite.run = null;
    clear($('suite-rail'));
    clear($('suite-main'));
    clear($('suite-run'));
    suiteSay('');
    clear($('list'));
    clear($('detail'));
    $('detail-card').hidden = true;
    clear($('sent-list'));
    clear($('sent-detail'));
    $('sent-detail-card').hidden = true;
    clear($('send-preview'));
    ['received', 'send', 'sent', 'practice', 'pa'].forEach(releaseBlobs);
    clear($('pa-list'));
    clear($('pa-detail'));
    $('pa-detail-card').hidden = true;
    clear($('log-list'));
    clear($('inbox'));
    clearEhr();
    clear($('chart'));
    $('chart-card').hidden = true;
    $('chart-empty').hidden = false;
    openReceipt = '';
    clear($('bridge-inbox'));
    clear($('payer-feed'));
    clear($('payer-detail'));
    $('payer-detail-card').hidden = true;
    clear($('physician'));
    clear($('family'));
    clear($('family-plan'));
    clear($('story-steps'));
    $('story-status').textContent = '';
    story = { loaded: false, step: 1, steps: 0, idx: null };
    $('payer-referral').value = '';
    if (lightboxOpen()) { closeLightbox(); }
    clear($('send-result'));
    clear($('send-client'));
    clients = [];
    $('send-bearer').value = '';
    $('seed-status').textContent = '';
    sendSay('');
    say('Token forgotten.');
  });

  $('refresh').addEventListener('click', loadList);
  $('filter-usecase').addEventListener('change', loadList);
  $('refresh-sent').addEventListener('click', loadSent);
  $('seed-button').addEventListener('click', seedData);
  $('send-form').addEventListener('submit', sendReferral);
  $('send-client').addEventListener('change', fillTargetFromClient);
  $('send-usecase').addEventListener('change', function () { loadClients(); refreshSeedStatus(); });
  VIEWS.forEach(function (v) { $('tab-' + v).addEventListener('click', function () { showView(v); }); });
  ROLES.forEach(function (r) { $('role-' + r).addEventListener('click', function () { showRole(r); }); });
  $('story-load').addEventListener('click', seedStory);
  $('family-joe').addEventListener('click', function () { showFamily('joe'); });
  $('family-timothy').addEventListener('click', function () { showFamily('timothy'); });
  $('refresh-log').addEventListener('click', loadLog);
  $('refresh-inbox').addEventListener('click', loadInbox);
  $('ehr-refresh').addEventListener('click', loadEhr);
  $('sample-uc07').addEventListener('click', function () {
    if (!token) { say('Enter the access token first.', true); return; }
    $('sample-uc07').disabled = true;
    say('Loading this server\u2019s UC07 sample referral...');
    apiPost('/ode/admin/load-sample?useCase=uc07').then(function (r) { return r.json(); }).then(function (receipt) {
      return loadInbox().then(function () { openChart(receipt.id); });
    }).catch(function (e) { say(e.message, true); }).then(function () { $('sample-uc07').disabled = false; });
  });
  $('pa-refresh').addEventListener('click', loadPaList);
  $('pa-sample-ct').addEventListener('click', function () {
    if (!token) { say('Enter the access token first.', true); return; }
    $('pa-sample-ct').disabled = true;
    say('Loading this server\u2019s Connecticut sample prior authorization request...');
    apiPost('/ode/admin/load-sample-pa?plan=ctdhp').then(function (r) { return r.json(); }).then(function (record) {
      return loadPaList().then(function () { showPa(record.id); });
    }).catch(function (e) { say(e.message, true); }).then(function () { $('pa-sample-ct').disabled = false; });
  });
  $('pa-sample').addEventListener('click', function () {
    if (!token) { say('Enter the access token first.', true); return; }
    $('pa-sample').disabled = true;
    say('Loading this server\u2019s sample prior authorization request...');
    apiPost('/ode/admin/load-sample-pa').then(function (r) { return r.json(); }).then(function (record) {
      return loadPaList().then(function () { showPa(record.id); });
    }).catch(function (e) { say(e.message, true); }).then(function () { $('pa-sample').disabled = false; });
  });
  $('payer-find').addEventListener('click', function () { loadPayer($('payer-referral').value.trim()); });
  $('payer-all').addEventListener('click', function () { $('payer-referral').value = ''; loadPayer(''); });

  token = readStoredToken();
  if (token) { loadSuite(); loadClients(); }
}());
