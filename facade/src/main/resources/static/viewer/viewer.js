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
  var blobGroups = { received: [], send: [], sent: [], practice: [] };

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

  function useCaseLabel(id) { return id === 'uc07' ? 'UC07' : 'UC04a'; }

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

    host.appendChild(el('h3', 'Images'));
    if (!r.objects.length) {
      host.appendChild(el('p', 'No content objects.', 'empty'));
    } else {
      var wrap = el('div', null, 'scroll');
      var table = el('table');
      var head = el('tr');
      var manifests = {};
      r.objects.forEach(function (o) { if (o.manifestId) { manifests[o.manifestId] = true; } });
      var several = Object.keys(manifests).length > 1;
      (several ? ['Entry', 'Manifest', 'Result', 'Bytes', 'SHA-256 (computed)'] : ['Entry', 'Result', 'Bytes', 'SHA-256 (computed)']).forEach(function (h) { head.appendChild(el('th', h)); });
      table.appendChild(head);
      r.objects.forEach(function (o) {
        var row = el('tr');
        row.appendChild(el('td', o.entryId, 'mono'));
        if (several) { row.appendChild(el('td', o.manifestId || '', 'mono')); }
        var s = el('td');
        s.appendChild(statusBadge(o.status));
        row.appendChild(s);
        row.appendChild(el('td', o.bytes));
        row.appendChild(el('td', o.sha256 || '', 'mono'));
        table.appendChild(row);
      });
      wrap.appendChild(table);
      host.appendChild(wrap);

      var files = r.objects.filter(function (o) { return o.status === 'saved' && !o.viewable && o.fileKey; });
      if (files.length) {
        host.appendChild(el('h3', 'Other files'));
        host.appendChild(el('p', 'These are not images, so they are not shown here. Download one to open it on your own computer.', 'note'));
        var list = el('p', null, 'row');
        files.forEach(function (o) { list.appendChild(downloadButton(r.id, o)); });
        host.appendChild(list);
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

  var VIEWS = ['received', 'send', 'sent', 'log'];

  function showView(name) {
    VIEWS.forEach(function (v) {
      $('view-' + v).hidden = v !== name;
      $('tab-' + v).setAttribute('aria-pressed', v === name ? 'true' : 'false');
    });
    if (!token) { return; }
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

  function personName(r) {
    var n = obj(r).name;
    if (typeof n === 'string') { return n; }
    var first = obj(arr(n)[0]);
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
    return v.length <= 10 ? v : shortTime(v);
  }

  function noteText(r) { return arr(obj(r).note).map(function (n) { return str(obj(n).text); }).filter(Boolean).join(' '); }

  // The referral request itself, as the receiving practice needs it.
  function referralOf(idx) {
    var sr = obj(all(idx, 'ServiceRequest')[0]);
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
      asked: str(sr.authoredOn) || str(obj(task).authoredOn),
      service: concept(sr.code),
      serviceCodes: codings(sr.code).concat(arr(sr.orderDetail).reduce(function (a, d) { return a.concat(codings(d)); }, [])),
      reasons: arr(sr.reasonCode).reduce(function (a, c) { return a.concat(codings(c).length ? codings(c) : [concept(c)]); }, []).filter(Boolean),
      tooth: tooth(sr.bodySite) || tooth(firstProblem.bodySite),
      taskPresent: !!task,
      taskPoints: !!task && refKey(obj(task.focus).reference) === 'ServiceRequest/' + str(sr.id),
      status: task ? str(task.status) : str(sr.status),
      step: task ? concept(task.businessStatus) : '',
      payer: coverage.payor ? display(idx, arr(coverage.payor)[0]) : '',
      plan: concept(coverage.type) || str(obj(arr(coverage['class'])[0]).name),
      memberId: str(coverage.subscriberId) || str(obj(arr(coverage.identifier)[0]).value),
      coverageStatus: str(coverage.status),
      coverageEnd: str(obj(coverage.period).end)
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

  var ROLES = ['developer', 'practice', 'payer'];
  var currentRole = 'developer';

  function showRole(name) {
    currentRole = name;
    ROLES.forEach(function (r) {
      $('role-view-' + r).hidden = r !== name;
      $('role-' + r).setAttribute('aria-pressed', r === name ? 'true' : 'false');
    });
    if (!token) { say('Enter the access token first.', true); return; }
    if (name === 'practice') { loadInbox(); }
    if (name === 'payer') { loadPayer(''); }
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
      host.appendChild(checkLine(r.manifestId ? 'pass' : 'fail', 'It carries an image list (ARex manifest)', r.manifestId || ''));
      host.appendChild(checkLine(pending ? 'wait' : (r.state === 'complete' && !r.stoppedBecause && r.steps.length ? 'pass' : 'fail'),
        'The images could be asked for from the sender', pending ? 'still running' : (r.stoppedBecause || '')));
      host.appendChild(checkLine(pending ? 'wait' : (r.objects.length && saved === r.objects.length ? 'pass' : 'fail'),
        'Every image arrived and matches its checksum', saved + ' of ' + r.objects.length));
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
          result.appendChild(el('span', ' ' + r.hapiEntries + ' entries, ' + saved + ' of ' + r.objects.length + ' images, ' + r.findings.length + ' finding(s)'));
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

  // ---------------------------------------------------------------- receiving practice: referral requests

  function loadInbox() {
    say('Loading referral requests...');
    return api('/ode/receipts?limit=30').then(function (r) { return r.json(); }).then(function (receipts) {
      return Promise.all(receipts.map(function (r) {
        return payloadOf(r.id).catch(function () { return null; }).then(function (p) { return { receipt: r, referral: p ? referralOf(indexBundle(p)) : null }; });
      }));
    }).then(function (items) {
      var host = $('inbox');
      clear(host);
      say('');
      if (!items.length) { host.appendChild(el('p', 'No referrals have been received.', 'empty')); return; }
      host.appendChild(el('p', items.length + ' referral request(s), newest first.', 'muted'));
      var list = el('ul', null, 'inbox');
      items.forEach(function (x) {
        var r = x.receipt;
        var f = x.referral;
        var li = el('li');
        var open = el('button', null, 'inbox-item');
        open.type = 'button';
        var top = el('span', null, 'inbox-top');
        top.appendChild(el('span', f && f.patient ? f.patient : 'Referral ' + (r.referralId || ''), 'inbox-who'));
        if (f && f.priority) { top.appendChild(badge(f.priority, f.priority === 'routine' ? 'ok' : 'warn')); }
        open.appendChild(top);
        if (f) {
          open.appendChild(el('span', (f.service || 'No service named') + (f.tooth && (f.service || '').toLowerCase().indexOf(f.tooth.toLowerCase()) < 0 ? '  ·  ' + f.tooth : ''), 'inbox-what'));
          open.appendChild(el('span', 'From ' + (f.from || 'an unnamed sender') + (f.fromPractice ? ', ' + f.fromPractice : ''), 'inbox-from'));
        } else {
          open.appendChild(el('span', 'Received before the server kept referral contents; only the exchange record is available.', 'inbox-from'));
        }
        open.appendChild(el('span', 'Received ' + shortTime(r.receivedAt) + '  ·  ' + useCaseLabel(r.useCase), 'inbox-when'));
        open.addEventListener('click', function () { openChart(r.id); });
        li.appendChild(open);
        list.appendChild(li);
      });
      host.appendChild(list);
    }).catch(function (e) { say(e.message, true); });
  }

  // ---------------------------------------------------------------- receiving practice: the referral and the chart

  function section(host, title, count) {
    var s = el('section', null, 'chart-section');
    s.appendChild(el('h3', count === undefined ? title : title + ' (' + count + ')'));
    host.appendChild(s);
    return s;
  }

  function rows(host, headers, items, cells, none) {
    if (!items.length) { host.appendChild(el('p', none, 'empty')); return; }
    var wrap = el('div', null, 'scroll');
    var table = el('table');
    var head = el('tr');
    headers.forEach(function (h) { head.appendChild(el('th', h)); });
    table.appendChild(head);
    items.forEach(function (item) {
      var row = el('tr');
      cells(item).forEach(function (c) { row.appendChild(el('td', c)); });
      table.appendChild(row);
    });
    wrap.appendChild(table);
    host.appendChild(wrap);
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
    say('Loading the referral...');
    Promise.all([
      api('/ode/receipts/' + encodeURIComponent(receiptId)).then(function (r) { return r.json(); }),
      payloadOf(receiptId)
    ]).then(function (got) { renderChart(got[0], got[1]); say(''); }).catch(function (e) { say(e.message, true); });
  }

  function renderChart(r, payload) {
    releaseBlobs('practice');
    $('chart-card').hidden = false;
    var host = $('chart');
    clear(host);

    var back = el('button', 'Show the exchange behind this', 'secondary');
    back.type = 'button';
    back.id = 'chart-to-exchange';
    back.addEventListener('click', function () { showExchange(r.id); });
    host.appendChild(el('p', null, 'row')).appendChild(back);

    if (!payload) {
      host.appendChild(el('p', 'This referral was received before the server kept referral contents, so there is nothing to show here. The exchange record is still available.', 'empty'));
      $('chart-card').scrollIntoView();
      return;
    }
    var idx = indexBundle(payload);
    var f = referralOf(idx);
    var source = f.fromPractice || f.from || 'the sender';

    var banner = el('div', null, 'patient');
    banner.appendChild(el('p', f.patient || 'Patient not named', 'patient-name'));
    var who = el('dl', null, 'facts');
    fact(who, 'Date of birth', f.birthDate);
    fact(who, 'Sex', f.gender);
    if (f.guardian) { fact(who, 'Parent or guardian', f.guardian); }
    fact(who, 'Dental plan', [f.payer, f.plan].filter(Boolean).join(' · '));
    fact(who, 'Member id', f.memberId);
    fact(who, 'Coverage', f.coverageStatus ? f.coverageStatus + (f.coverageEnd ? ' until ' + f.coverageEnd : '') + ' (as the sender recorded it; not re-checked with the plan)' : '');
    banner.appendChild(who);
    host.appendChild(banner);

    // --- 1. the request
    var req = section(host, 'The referral request');
    var dl = el('dl', null, 'facts');
    fact(dl, 'Asked for', f.service);
    fact(dl, 'Procedure codes', f.serviceCodes.join('; '));
    fact(dl, 'Tooth', f.tooth);
    fact(dl, 'Reason', f.reasons.join('; '));
    fact(dl, 'Urgency', f.priority);
    fact(dl, 'From', [f.from, f.fromPractice].filter(Boolean).join(', '));
    fact(dl, 'To', f.to);
    fact(dl, 'Written', day(f.asked));
    fact(dl, 'Referral id', r.referralId);
    fact(dl, 'Status the sender gave', [f.status, f.step].filter(Boolean).join(' · '));
    req.appendChild(dl);

    // --- 2. what came with it, as it would be filed in the chart
    host.appendChild(el('h3', 'Clinical information that came with it', 'chart-divider'));
    host.appendChild(el('p', 'Recorded by ' + source + ' and received ' + shortTime(r.receivedAt) + '. It is shown as it was sent; nothing here was entered at this practice.', 'note'));

    var problems = all(idx, 'Condition');
    rows(section(host, 'Diagnoses', problems.length), ['Diagnosis', 'Tooth', 'Status', 'Recorded', 'Recorded by'], problems, function (c) {
      return [codings(c.code).join('; ') || concept(c.code), tooth(c.bodySite),
        [concept(c.clinicalStatus), concept(c.verificationStatus)].filter(Boolean).join(', '), day(c.recordedDate), display(idx, c.asserter) || source];
    }, 'None sent with this referral.');

    var findings = all(idx, 'Observation');
    rows(section(host, 'Findings', findings.length), ['Finding', 'Tooth', 'Result', 'When', 'Recorded by'], findings, function (o) {
      var parts = arr(o.component).map(function (c) { return concept(obj(c).code) + ': ' + (str(obj(c).valueString) || concept(obj(c).valueCodeableConcept)); });
      var value = concept(o.valueCodeableConcept) || str(o.valueString);
      return [concept(o.code), tooth(o.bodySite), [value].concat(parts).filter(Boolean).join(' | '), day(o.effectiveDateTime), display(idx, arr(o.performer)[0]) || source];
    }, 'None sent with this referral.');

    var done = all(idx, 'Procedure');
    rows(section(host, 'Already done at the referring practice', done.length), ['Procedure', 'Tooth', 'Status', 'When', 'By'], done, function (p) {
      return [codings(p.code).join('; ') || concept(p.code), tooth(p.bodySite), str(p.status), day(p.performedDateTime), display(idx, obj(arr(p.performer)[0]).actor) || source];
    }, 'None sent with this referral.');

    var reports = all(idx, 'DiagnosticReport');
    rows(section(host, 'Imaging reports', reports.length), ['Report', 'Conclusion', 'When', 'By'], reports, function (d) {
      return [codings(d.code).join('; ') || concept(d.code), str(d.conclusion), day(d.effectiveDateTime), display(idx, arr(d.performer)[0]) || source];
    }, 'None sent with this referral.');

    var meds = all(idx, 'MedicationStatement').concat(all(idx, 'MedicationRequest'));
    rows(section(host, 'Medications', meds.length), ['Medication', 'How taken', 'Status', 'Reported by'], meds, function (m) {
      return [concept(m.medicationCodeableConcept) || display(idx, m.medicationReference), arr(m.dosage || m.dosageInstruction).map(function (d) { return str(obj(d).text); }).filter(Boolean).join('; '),
        str(m.status), display(idx, m.informationSource) || source];
    }, 'None sent with this referral. That is not the same as the patient taking none.');

    var allergies = all(idx, 'AllergyIntolerance');
    rows(section(host, 'Allergies', allergies.length), ['Allergy', 'Status', 'Note'], allergies, function (a) {
      return [concept(a.code), concept(a.clinicalStatus), noteText(a)];
    }, 'None sent with this referral. That is not the same as the patient having none.');

    var flags = all(idx, 'Flag');
    if (flags.length) {
      rows(section(host, 'Alerts', flags.length), ['Alert', 'Status', 'Raised by'], flags, function (x) {
        return [concept(x.code), str(x.status), display(idx, x.author) || source];
      }, '');
    }

    var docs = all(idx, 'DocumentReference').filter(function (d) { return !isImageEntry(d); });
    var notes = section(host, 'Notes and documents', docs.length);
    if (!docs.length) { notes.appendChild(el('p', 'None sent with this referral.', 'empty')); }
    docs.forEach(function (d) {
      var a = obj(obj(arr(d.content)[0]).attachment);
      var card = el('div', null, 'doc');
      card.appendChild(el('p', str(a.title) || concept(d.type) || 'Document', 'doc-title'));
      card.appendChild(el('p', [concept(d.type), display(idx, arr(d.author)[0]), day(d.date)].filter(Boolean).join('  ·  '), 'muted'));
      var text = inlineText(a);
      if (text) { card.appendChild(el('p', text, 'doc-text')); }
      else if (str(d.description)) { card.appendChild(el('p', d.description, 'doc-text')); }
      else { card.appendChild(el('p', 'The content was not sent inline' + (str(a.contentType) ? ' (' + a.contentType + ')' : '') + '.', 'empty')); }
      notes.appendChild(card);
    });

    var pictures = r.objects.filter(function (o) { return o.viewable && o.fileKey; });
    var images = section(host, 'Images', r.objects.length);
    if (r.state === 'pending') { images.appendChild(el('p', 'The images are still being fetched from the sender. Refresh in a moment.', 'empty')); }
    else if (!r.objects.length) { images.appendChild(el('p', 'None sent with this referral.', 'empty')); }
    else {
      images.appendChild(el('p', pictures.length + ' of ' + r.objects.length + ' fetched from ' + source + ' and checked against the checksum the sender published. Click one to enlarge it.', 'note'));
      var thumbs = el('div', null, 'thumbs');
      images.appendChild(thumbs);
      addThumbs(thumbs, 'practice', pictures.map(function (o) {
        return {
          path: '/ode/receipts/' + encodeURIComponent(r.id) + '/images/' + encodeURIComponent(o.fileKey),
          label: o.entryId,
          meta: (o.sniffedType || '') + ', ' + o.bytes + ' bytes, sha-256 ' + (o.sha256 || '')
        };
      }));
    }
    $('chart-card').scrollIntoView();
  }

  // ---------------------------------------------------------------- dental plan: referral notices

  function loadPayer(referralId) {
    say('Loading notices...');
    return api('/ode/payer/notifications?limit=100' + (referralId ? '&referralId=' + encodeURIComponent(referralId) : ''))
      .then(function (r) { return r.json(); }).then(function (list) {
        var host = $('payer-feed');
        clear(host);
        say('');
        if (!list.length) {
          host.appendChild(el('p', referralId ? 'No notice was received for that referral id.' : 'No referral notices have been received.', 'empty'));
          return;
        }
        var table = el('table');
        var head = el('tr');
        ['Received', 'Member', 'What it says', 'From', 'To', 'Referral id', ''].forEach(function (h) { head.appendChild(el('th', h)); });
        table.appendChild(head);
        list.forEach(function (x) {
          var n = x.notification;
          var row = el('tr');
          row.appendChild(el('td', shortTime(x.receivedAt)));
          row.appendChild(el('td', n.patient || ''));
          row.appendChild(el('td', (n.text || '(no text)') + (n.sent ? ' (sent ' + day(n.sent) + ')' : '')));
          row.appendChild(el('td', n.sender || ''));
          row.appendChild(el('td', n.recipient || ''));
          row.appendChild(el('td', x.referralId || '(none)', 'mono'));
          var cell = el('td');
          var open = el('button', 'Show the exchange', 'link');
          open.type = 'button';
          open.addEventListener('click', function () { showExchange(x.receiptId); });
          cell.appendChild(open);
          row.appendChild(cell);
          table.appendChild(row);
        });
        host.appendChild(table);
      }).catch(function (e) { say(e.message, true); });
  }

  // ---------------------------------------------------------------- wiring

  $('auth-form').addEventListener('submit', function (ev) {
    ev.preventDefault();
    token = $('token').value.trim();
    storeToken(token);
    $('detail-card').hidden = true;
    loadList();
    loadClients();
    if (currentRole !== 'developer') { showRole(currentRole); }
  });

  $('forget').addEventListener('click', function () {
    token = '';
    storeToken('');
    $('token').value = '';
    clear($('list'));
    clear($('detail'));
    $('detail-card').hidden = true;
    clear($('sent-list'));
    clear($('sent-detail'));
    $('sent-detail-card').hidden = true;
    clear($('send-preview'));
    ['received', 'send', 'sent', 'practice'].forEach(releaseBlobs);
    clear($('log-list'));
    clear($('inbox'));
    clear($('chart'));
    $('chart-card').hidden = true;
    clear($('payer-feed'));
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
  $('refresh-log').addEventListener('click', loadLog);
  $('refresh-inbox').addEventListener('click', loadInbox);
  $('payer-find').addEventListener('click', function () { loadPayer($('payer-referral').value.trim()); });
  $('payer-all').addEventListener('click', function () { $('payer-referral').value = ''; loadPayer(''); });

  token = readStoredToken();
  if (token) { loadList(); loadClients(); }
}());
