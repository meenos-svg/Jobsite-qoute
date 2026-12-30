// JobSite Quote — office web app (phase 1: view everything, print proposals & invoices).
import { initializeApp } from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-app.js';
import {
  getAuth, GoogleAuthProvider, onAuthStateChanged, signInWithPopup, signOut,
} from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-auth.js';
import {
  getFirestore, doc, getDoc, collection, getDocs, onSnapshot,
} from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-firestore.js';
import { firebaseConfig, FIRESTORE_DB_ID } from './config.js';
import { makeWriter, WEB_STATUSES, joinCompanyWithInvite } from './edit.js';
import {
  calculateEstimate, summarizeChangeOrders, paymentSchedule, calculatePnl, materialBalance, settingsFromCompany, ratesFor, lockRates, sentAtMs, hasOwnRates, expiresAtMs, oldPriceLines, calendarItems, dayKey, changeOrderHours, withClockedLabor, folderFor, FOLDERS,
  D, estimateStatus, STATUS_LABELS, daysUntilExpiry, laborHours, formatMoney, toNum, isCoApproved, EXPIRY_DAYS, clientItemNumber, missingPrice, itemNumberToSave,
} from './calc.js';
import { weekStart, dayStart, dayStarts, dayHours, dayWindow, weekHours, hoursCsv, workerIdForName, typedSpan, hoursTyped, punchNotes, lunchSince, isTimeAndMaterial, ADDED_NOTE, OFF_JOB, OFFICE_SINCE } from './hours.js';

const app = initializeApp(firebaseConfig);
const auth = getAuth(app);
const db = getFirestore(app, FIRESTORE_DB_ID);
const $app = document.getElementById('app');
const writer = makeWriter(db, {
  get companyId() { return S.companyId; },
  uid: () => S.user?.uid || '',
  displayName: () => S.user?.displayName || S.user?.email || 'Office',
});
// Sent and won quotes are locked like in the app; an admin can unlock one for editing during this visit
const unlockedSent = new Set();

const S = {
  user: null, profile: null, companyId: '', company: null, settings: settingsFromCompany({}), isAdmin: false,
  members: [], clients: [], estimates: [], lineItems: {}, receipts: [], changeOrders: [], labor: [], punches: [], invoices: [], events: [],
  billing: {}, crewCostPerHour: 0, loaded: false, loadError: '', warnings: [],
};

// ---------------- helpers ----------------
const esc = (v) => String(v ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
// The walk-through typed on the phone can have hours and costs in it, so it's left out of what the client sees
const forClient = (e) => e && { ...e, scopeNotes: String(e.scopeNotes || '').replace(/--- Walk-through ---[\s\S]*?--- End of walk-through ---/, '').trim() };
const fmtDate = (ms) => (ms ? new Date(ms).toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' }) : '—');
const tsMs = (t) => (t && typeof t.toMillis === 'function' ? t.toMillis() : 0);
const updatedMs = (e) => e.clientUpdatedAtMs || tsMs(e.updatedAt) || tsMs(e.createdAt);
const expiresMs = (e) => expiresAtMs(S.billing[e.localId], updatedMs(e));
const createdMs = (e) => tsMs(e.createdAt) || e.clientUpdatedAtMs || 0;
const byEst = (list) => list.reduce((m, x) => { (m[x.estimateLocalId] = m[x.estimateLocalId] || []).push(x); return m; }, {});
const title = (e) => e.projectTitle || e.jobAddress || `Estimate #${e.localId}`;

function statusBadge(e) {
  const st = estimateStatus(e.status);
  if (e.archived && st === 'PROPOSAL_SENT') return '<span class="badge b-expired">Expired</span>';
  const cls = { DRAFT: 'b-draft', PROPOSAL_SENT: 'b-sent', WON_IN_PROGRESS: 'b-won', COMPLETED: 'b-done', DENIED: 'b-denied' }[st];
  return `<span class="badge ${cls}">${STATUS_LABELS[st]}</span>${e.archived ? '<span class="badge">Archived</span>' : ''}`;
}
function flagBadges(e) {
  const b = S.billing[e.localId] || {};
  return (b.timeAndMaterials ? '<span class="badge b-tm">T&amp;M</span>' : '') + (b.closedOut ? '<span class="badge b-lock">Closed out</span>' : '');
}

async function safeList(path, label, adminOnly = false) {
  try {
    const snap = await getDocs(collection(db, ...path));
    return snap.docs.map((d) => ({ _id: d.id, ...d.data() }));
  } catch (err) {
    if (!adminOnly) S.warnings.push(`${label}: ${friendlyError(err)}`);
    return [];
  }
}

// ---------------- live hours ----------------
let liveStops = [];
let liveRun = 0;
function stopLive() { liveRun += 1; liveStops.forEach((stop) => stop()); liveStops = []; }
const onHoursPage = () => S.loaded && !!S.companyId && location.hash.startsWith('#/hours');

/** Like safeList, but it keeps S[key] current: clock-ins and fixes show up without a refresh. */
function liveList(key, name, label, adminOnly = false) {
  const run = liveRun;
  return new Promise((done) => {
    liveStops.push(onSnapshot(collection(db, 'companies', S.companyId, name), async (snap) => {
      if (run !== liveRun) return;
      S[key] = snap.docs.map((d) => ({ _id: d.id, ...d.data() }));
      done();
      if (!S.loaded) return;
      if (key === 'labor') await loadNewJobs(run);
      if (run === liveRun && onHoursPage()) render();
    }, (err) => {
      if (run !== liveRun) return;
      const text = `${label}: ${friendlyError(err)}`;
      if (!adminOnly && !S.warnings.includes(text)) S.warnings.push(text);
      done();
      if (onHoursPage()) render();
    }));
  });
}

/** The crew can start a job from the clock page. Get it when their punch shows up, so it has a name here. */
const askedJobs = new Set();
async function loadNewJobs(run) {
  const ids = [...new Set(S.labor.map((l) => l.estimateLocalId))].filter((id) => !OFF_JOB[id] && !askedJobs.has(id) && !S.estimates.some((e) => e.localId === id));
  await Promise.all(ids.map(async (id) => {
    askedJobs.add(id);
    try {
      const snap = await getDoc(doc(db, 'companies', S.companyId, 'estimates', `est_${id}`));
      if (run !== liveRun || !snap.exists() || S.estimates.some((e) => e.localId === id)) return;
      S.lineItems[id] = S.lineItems[id] || [];
      S.estimates = [...S.estimates, { _id: snap.id, ...snap.data() }];
    } catch (err) { askedJobs.delete(id); console.warn(err); }
  }));
}

function friendlyError(err) {
  const code = err?.code || '';
  if (code.includes('permission-denied')) {
    return 'Permission denied. Make sure you signed in with the same Google account as the app and that the latest Firestore rules are published.';
  }
  if (code.includes('unavailable')) return 'Can\'t reach Firebase right now. Check your internet connection.';
  return err?.message || String(err);
}

// ---------------- data ----------------
async function loadAll() {
  S.loaded = false; S.loadError = ''; S.warnings = []; S.needsJoin = false;
  stopLive(); askedJobs.clear(); S.labor = []; S.punches = [];
  render();
  try {
    const profSnap = await getDoc(doc(db, 'users', S.user.uid));
    S.profile = profSnap.exists() ? profSnap.data() : null;
    S.companyId = S.profile?.companyId || '';
    if (!S.companyId) {
      S.needsJoin = true;
      S.loaded = true; render(); return;
    }
    S.isAdmin = S.profile.role === 'admin';
    const cid = S.companyId;
    const compSnap = await getDoc(doc(db, 'companies', cid));
    S.company = compSnap.exists() ? compSnap.data() : {};
    S.settings = settingsFromCompany(S.company);

    const [members, clients, estimates, receipts, changeOrders, invoices, billing, events] = await Promise.all([
      safeList(['companies', cid, 'members'], 'Team'),
      safeList(['companies', cid, 'clients'], 'Clients'),
      safeList(['companies', cid, 'estimates'], 'Estimates'),
      safeList(['companies', cid, 'receipts'], 'Receipts'),
      safeList(['companies', cid, 'changeOrders'], 'Change orders'),
      S.isAdmin ? safeList(['companies', cid, 'invoices'], 'Invoices', true) : [],
      S.isAdmin ? safeList(['companies', cid, 'billing'], 'Billing', true) : [],
      safeList(['companies', cid, 'calendarEvents'], 'Calendar'),
      liveList('labor', 'laborEntries', 'Labor hours'),
      S.isAdmin ? liveList('punches', 'clockPunches', 'Clock-in locations') : null,
    ]);
    S.members = members;
    S.clients = clients.filter((c) => c.localId >= 1);
    // Office and yard time have hours but nothing to quote or bill, so they're only on the hours page
    S.estimates = estimates.filter((e) => e.localId >= 1 && !OFF_JOB[e.localId]);
    S.receipts = receipts; S.changeOrders = changeOrders; S.invoices = invoices; S.events = events;
    S.billing = {}; S.crewCostPerHour = 0;
    billing.forEach((b) => {
      if (b._id === 'settings') S.crewCostPerHour = Number(b.crewCostPerHour) || 0;
      else if (b.estimateLocalId >= 1) S.billing[b.estimateLocalId] = b;
    });
    // Every estimate's line items, all at once
    const lists = await Promise.all(S.estimates.map((e) =>
      safeList(['companies', cid, 'estimates', e._id, 'lineItems'], `Line items (${title(e)})`)));
    S.lineItems = {};
    S.estimates.forEach((e, i) => { S.lineItems[e.localId] = lists[i].sort((a, b) => (a.sortOrder || 0) - (b.sortOrder || 0)); });
  } catch (err) {
    S.loadError = friendlyError(err);
  }
  S.loaded = true;
  render();
}

function jobBundle(e) {
  const r = byEst(S.receipts)[e.localId] || [];
  return {
    est: e,
    createdMs: createdMs(e),
    lineItems: S.lineItems[e.localId] || [],
    receipts: r,
    changeOrders: (byEst(S.changeOrders)[e.localId] || []),
    invoices: (byEst(S.invoices)[e.localId] || []),
    labor: (byEst(S.labor)[e.localId] || []),
    isTimeAndMaterials: !!S.billing[e.localId]?.timeAndMaterials,
    closedOut: !!S.billing[e.localId]?.closedOut,
    rates: ratesFor(S.billing[e.localId], S.settings, e.status),
  };
}

function estimateTotals(e) {
  const rates = ratesFor(S.billing[e.localId], S.settings, e.status);
  const calc = calculateEstimate(S.lineItems[e.localId] || [], rates);
  const co = summarizeChangeOrders(calc, byEst(S.changeOrders)[e.localId] || [], rates);
  return { calc, co };
}

// ---------------- views ----------------
function renderJobs(params) {
  const folder = FOLDERS.includes(params.get('folder')) ? params.get('folder') : 'Sent';
  const q = (params.get('q') || '').toLowerCase();
  const counts = Object.fromEntries(FOLDERS.map((f) => [f, 0]));
  S.estimates.forEach((e) => { counts[folderFor(e)] += 1; });
  const list = S.estimates
    .filter((e) => folderFor(e) === folder)
    .filter((e) => !q || [e.projectTitle, e.clientName, e.jobAddress].join(' ').toLowerCase().includes(q))
    .sort((a, b) => updatedMs(b) - updatedMs(a));

  const rows = list.map((e) => {
    const { co } = estimateTotals(e);
    const days = daysUntilExpiry(e, expiresMs(e));
    const outdated = folder === 'Expired' || (folder === 'Sent' && expiresMs(e) <= Date.now());
    return `<tr class="click${outdated ? ' outdated' : ''}" data-href="#/job/${e.localId}">
      <td>${outdated ? '<span class="stamp">Outdated</span>' : ''}<strong>${esc(title(e))}</strong>${flagBadges(e)}<div class="muted small">${esc(e.clientName || '')}${e.jobAddress ? ' · ' + esc(e.jobAddress) : ''}</div></td>
      <td>${statusBadge(e)}${days != null ? `<div class="muted small">${days} day${days === 1 ? '' : 's'} left</div>` : ''}</td>
      ${S.isAdmin ? `<td class="num">${formatMoney(co.revisedContractTotal)}</td>` : ''}
      <td class="num muted">${fmtDate(updatedMs(e))}</td></tr>`;
  }).join('');

  return `
    ${warningsHtml()}
    <div class="row" style="margin-bottom:12px">
      <h1 class="grow" style="margin:0;font-size:22px">Jobs &amp; estimates</h1>
      <input type="search" id="jobSearch" placeholder="Search title, client or address" value="${esc(params.get('q') || '')}">
    </div>
    <div class="tabs">${FOLDERS.map((f) => `<span class="tab ${f === folder ? 'active' : ''}" data-folder="${f}">${f}<span class="count">${counts[f]}</span></span>`).join('')}</div>
    ${folder === 'Expired' ? `<div class="notice small">Sent quotes move here after ${EXPIRY_DAYS} days without an answer. Restore one to put it back in Drafts with today's prices, then send it again.</div>` : ''}
    <div class="card" style="padding:4px 8px">
      ${list.length ? `<table><thead><tr><th>Job</th><th>Status</th>${S.isAdmin ? '<th class="num">Total</th>' : ''}<th class="num">Updated</th></tr></thead><tbody>${rows}</tbody></table>`
        : `<div class="center muted">Nothing in ${folder}${q ? ' matching your search' : ''}.</div>`}
    </div>`;
}

function renderJob(id) {
  const e = S.estimates.find((x) => String(x.localId) === String(id));
  if (!e) return `<a class="back" href="#/jobs">← Jobs</a><div class="card center muted">That estimate wasn't found. It may have been deleted.</div>`;
  const job = jobBundle(e);
  const { calc, co } = estimateTotals(e);
  const days = daysUntilExpiry(e, expiresMs(e));
  const hoursByWorker = {};
  const hoursByTask = {};
  job.labor.forEach((l) => {
    const n = l.workerName || 'Crew';
    hoursByWorker[n] = (hoursByWorker[n] || 0) + laborHours(l);
    const note = String(l.note || '').trim();
    const task = !note || /^added manually$/i.test(note) ? 'Not specified' : note.split(' — ')[0].trim();
    hoursByTask[task] = (hoursByTask[task] || 0) + laborHours(l);
  });
  const totalHours = Object.values(hoursByWorker).reduce((a, b) => a + b, 0);
  const admin = S.isAdmin;
  const mat = materialBalance(calc, co, job.receipts, job.isTimeAndMaterials);
  const showLeft = admin && mat.hasBudget;
  const closedOut = !!S.billing[e.localId]?.closedOut;
  const st = estimateStatus(e.status);
  const sentLocked = st === 'PROPOSAL_SENT' && !unlockedSent.has(e.localId);
  const wonLocked = (st === 'WON_IN_PROGRESS' || st === 'COMPLETED') && !unlockedSent.has(e.localId) && !job.isTimeAndMaterials;
  const canEdit = admin && !closedOut;
  const canEditItems = canEdit && !sentLocked && !wonLocked && !e.archived;

  const noPrice = calc.lines.filter((l) => missingPrice(l.item));
  // Labor is lumped per section, not next to each item (the office's ask). Click a line to see or change its own hours.
  const sectionRows = calc.sections.map((s) => `<tr class="section"><td colspan="${admin ? 4 : 3}">${esc(s.category)}</td>
      ${admin ? `<td class="num">${formatMoney(s.clientTotal)}</td>` : ''}</tr>
    ${s.lines.map((l) => `<tr ${canEditItems ? `class="click" data-action="edit-item" data-id="${esc(l.item._id)}"` : ''}>
      <td>${esc(l.item.itemName || 'Line item')}${l.item.hiddenInClientProposal ? '<span class="badge">hidden on proposal</span>' : ''}
        ${l.item.needsVerification ? `<div class="small" style="color:#b45309">Verify: ${esc(l.item.verificationNote || 'on site')}</div>` : ''}</td>
      <td class="muted">${esc(l.item.matchedSkuCode || '')}</td>
      <td class="num">${l.billedQty} ${esc(l.item.unit || '')}</td>
      ${admin ? `<td class="num">${missingPrice(l.item) ? '<strong class="neg">No price</strong>' : formatMoney(l.lineMaterialCost)}</td><td></td>` : ''}
    </tr>`).join('')}
    ${s.laborHours > 0 ? `<tr><td colspan="2"><strong>${esc(s.category)} labor</strong></td><td class="num">${s.laborHours.toFixed(2)} hrs</td>
      ${admin ? `<td class="num">${formatMoney(s.laborCost)}</td><td></td>` : ''}</tr>` : ''}`).join('');

  const coRows = co.all.map((c) => `<tr><td><strong>${esc(c.co.co_number)}</strong> ${esc(c.co.title || '')}
      <div class="muted small">${esc(c.co.reason_note || '')}</div>
      ${changeOrderHours(c.co, job.labor) > 0 ? `<div class="small"><strong>${changeOrderHours(c.co, job.labor).toFixed(2)} h clocked on it</strong></div>` : ''}</td>
      <td>${c.approved ? '<span class="badge b-won">Approved</span>' : c.declined ? '<span class="badge b-denied">Declined</span>' : '<span class="badge b-sent">Pending</span>'}</td>
      <td class="num">${(c.co.items || []).length} item(s)</td>
      ${admin ? `<td class="num">${formatMoney(c.calc.grandTotal)}</td>` : ''}
      ${canEdit ? `<td class="num">${(c.approved || c.declined ? [['pending_approval', 'Set pending']] : [['approved', 'Approve'], ['declined', 'Decline']]).map(([to, label]) => `<button class="ghost" data-action="co-status" data-id="${esc(c.co._id)}" data-to="${to}">${label}</button>`).join(' ')}
        <button class="ghost" data-action="co-edit" data-id="${esc(c.co._id)}">Edit</button></td>` : ''}</tr>`).join('');

  const invRows = job.invoices.sort((a, b) => (b.issuedAtMs || 0) - (a.issuedAtMs || 0)).map((i) => {
    const paid = Math.min(i.amountPaid || 0, i.total || 0);
    return `<tr class="click" data-href="#/job/${e.localId}/invoice/${esc(i._id)}"><td><strong>${esc(i.invoiceNumber)}</strong><div class="muted small">${fmtDate(i.issuedAtMs)}</div></td>
      <td class="num">${formatMoney(i.total)}</td><td class="num">${formatMoney(paid)}</td>
      <td class="num ${i.total - paid > 0.005 ? 'neg' : 'pos'}">${i.total - paid > 0.005 ? formatMoney(i.total - paid) : 'Paid'}</td>
      <td class="num">${i.total - paid > 0.005
        ? `<button class="ghost" data-action="inv-pay" data-id="${esc(i._id)}">Payment</button> <button class="ghost" data-action="inv-paid" data-id="${esc(i._id)}">Mark paid</button>`
        : `<button class="ghost" data-action="inv-unpaid" data-id="${esc(i._id)}">Mark unpaid</button>`}</td></tr>`;
  }).join('');

  return `
    <a class="back" href="#/jobs?folder=${encodeURIComponent(folderFor(e))}">← ${folderFor(e)}</a>
    ${warningsHtml()}
    <div class="row" style="margin-bottom:6px">
      <h1 class="grow" style="margin:0;font-size:24px">${esc(title(e))} ${statusBadge(e)}${flagBadges(e)}</h1>
      ${admin ? `<a class="btn" href="#/job/${e.localId}/proposal">Print proposal</a>` : ''}
    </div>
    ${admin ? jobActionsHtml(e, { closedOut, st, locked: sentLocked || wonLocked, canEdit }) : ''}
    <div class="muted" style="margin-bottom:16px">${esc(e.clientName || 'No client')}${e.jobAddress ? ' · ' + esc(e.jobAddress) : ''}
      · Updated ${fmtDate(updatedMs(e))}${e.updatedByName ? ' by ' + esc(e.updatedByName) : ''}${days != null ? ` · <strong>${days} day${days === 1 ? '' : 's'} until it expires</strong>` : ''}</div>
    <div class="grid2">
      <div>
        ${e.scopeNotes ? `<div class="card"><h2>Scope notes</h2><div class="pre">${esc(e.scopeNotes)}</div></div>` : ''}
        <div class="card"><div class="row" style="margin-bottom:6px"><h2 class="grow" style="margin:0">Line items (${calc.lines.length})</h2>
          ${canEditItems ? '<button data-action="add-item">+ Add item</button>' : ''}</div>
          ${admin && !canEditItems && calc.lines.length ? `<div class="muted small" style="margin-bottom:6px">${closedOut ? 'Closed out — reopen to edit.' : sentLocked ? 'Sent quotes are locked — use “Unlock to edit” above.' : wonLocked ? 'Won jobs are locked. Put extra work on a change order, or use “Unlock to edit” above.' : e.archived ? 'Restore this estimate to edit it.' : ''}</div>` : ''}
          ${canEditItems && calc.lines.length ? '<div class="muted small" style="margin-bottom:6px">Click a line to edit it.</div>' : ''}
          ${calc.lines.length ? `<table><thead><tr><th>Item</th><th>Item #</th><th class="num">Qty</th>
            ${admin ? '<th class="num">Our cost</th><th class="num">Client price</th>' : ''}</tr></thead><tbody>${sectionRows}</tbody></table>`
            : '<div class="muted">No line items yet.</div>'}
        </div>
        ${co.all.length ? `<div class="card"><h2>Change orders</h2><table><thead><tr><th>Change order</th><th>Status</th><th class="num">Items</th>${admin ? '<th class="num">Total</th>' : ''}${canEdit ? '<th></th>' : ''}</tr></thead><tbody>${coRows}</tbody></table></div>` : ''}
        <div class="card"><h2>Receipts (${job.receipts.length})</h2>
          ${showLeft ? `<div style="margin-bottom:8px">Materials left: <strong class="${mat.isOver ? 'neg' : 'pos'}">${formatMoney(mat.left)}</strong>
            <span class="muted small">of ${formatMoney(mat.budget)} on the estimate and approved change orders, before your ${formatMoney(mat.markup)} markup</span>
            ${mat.isOver ? `<div class="small neg"><strong>Over by ${formatMoney(-mat.left)}. ${-mat.left <= mat.markup ? 'That comes out of your markup.' : 'That is more than your whole markup.'}</strong></div>` : ''}</div>` : ''}
          ${admin && job.isTimeAndMaterials ? '<div class="muted small" style="margin-bottom:8px">Time &amp; Materials job: no estimate to subtract from, so this just adds up.</div>' : ''}
          ${job.receipts.length ? `<table><thead><tr><th>Vendor</th><th>Date</th><th>Items</th><th class="num">Total</th>${showLeft ? '<th class="num">Left after</th>' : ''}</tr></thead><tbody>
            ${mat.rows.map(({ receipt: r, left }) => `<tr><td>${esc(r.vendorName || 'Receipt')}<div class="muted small">${esc(r.loggedByName || '')}</div></td><td>${esc(r.receiptDate || '')}</td>
              <td class="small pre">${esc(r.itemsSummary || r.notes || '')}</td><td class="num">${formatMoney(r.totalAmount)}</td>
              ${showLeft ? `<td class="num ${left < 0n ? 'neg' : ''}">${formatMoney(left)}</td>` : ''}</tr>`).join('')}
            <tr><td colspan="3"><strong>Total spent</strong></td><td class="num"><strong>${formatMoney(mat.used)}</strong></td>${showLeft ? '<td></td>' : ''}</tr></tbody></table>`
            : '<div class="muted">No receipts logged on this job.</div>'}
        </div>
      </div>
      <div>
        ${admin ? `<div class="card"><h2>Totals</h2><table class="totals">
          <tr><td>Materials</td><td class="num">${formatMoney(calc.materialSubtotal)}</td></tr>
          <tr><td>Labor (${calc.plumbingHours > 0 ? `${(calc.totalLaborHours - calc.plumbingHours).toFixed(2)} h @ ${formatMoney(calc.effectiveHourlyRate)}, plumbing ${calc.plumbingHours.toFixed(2)} h @ ${formatMoney(calc.plumbingHourlyRate)}` : `${calc.totalLaborHours.toFixed(2)} h @ ${formatMoney(calc.effectiveHourlyRate)}`})</td><td class="num">${formatMoney(calc.laborSubtotal)}</td></tr>
          <tr><td>Markup</td><td class="num">${formatMoney(calc.totalMarkup)}</td></tr>
          <tr><td>Tax</td><td class="num">${formatMoney(calc.taxAmount)}</td></tr>
          <tr class="grand"><td>${co.approved.length ? 'Original total' : 'Total'}</td><td class="num">${formatMoney(calc.grandTotal)}</td></tr>
          ${co.approved.length ? `<tr><td>+ ${co.approved.length} approved change order(s)</td><td class="num">${formatMoney(co.approvedGrandTotalDelta)}</td></tr>
            <tr class="grand"><td>Revised total</td><td class="num">${formatMoney(co.revisedContractTotal)}</td></tr>` : ''}
          ${noPrice.length ? `<tr><td colspan="2" class="small neg">No price yet: ${noPrice.map((l) => esc(l.item.itemName || 'Line item')).join(', ')}</td></tr>` : ''}
        </table></div>` : ''}
        <div class="card"><h2>Hours on site</h2>
          ${totalHours ? `<table>${Object.entries(hoursByWorker).map(([n, h]) => `<tr><td>${esc(n)}</td><td class="num">${h.toFixed(2)} h</td></tr>`).join('')}
            <tr><td><strong>Total</strong></td><td class="num"><strong>${totalHours.toFixed(2)} h</strong></td></tr></table>
            <div class="muted small">Estimated: ${(calc.baseLaborHours + co.approvedLaborHoursDelta).toFixed(2)} h${admin && calc.totalLaborHours - calc.baseLaborHours >= 0.005 ? `, plus ${(calc.totalLaborHours - calc.baseLaborHours).toFixed(2)} h of cushion in the bid` : ''}</div>
            ${job.labor.some((l) => String(l.note || '').includes(' — ')) ? `<h2 style="margin-top:14px">Work log</h2>
              ${[...job.labor].filter((l) => String(l.note || '').includes(' — ')).sort((a, b) => (b.startedAtMs || 0) - (a.startedAtMs || 0)).slice(0, 15)
                .map((l) => `<div class="small" style="margin-bottom:8px"><strong>${fmtDate(l.startedAtMs)} · ${esc(l.workerName || 'Crew')} · ${laborHours(l).toFixed(2)} h</strong>
                  <div class="pre">${esc(String(l.note).split(' — ').slice(1).join(' — '))}</div></div>`).join('')}` : ''}
            <h2 style="margin-top:14px">By task</h2><table>${Object.entries(hoursByTask).sort((a, b) => b[1] - a[1])
              .map(([t, h]) => `<tr><td>${esc(t)}</td><td class="num">${h.toFixed(2)} h</td></tr>`).join('')}</table>` : '<div class="muted">No time clocked yet.</div>'}
        </div>
        ${admin ? `<div class="card"><h2>Invoices</h2>
          ${job.invoices.length ? `<table><thead><tr><th>Invoice</th><th class="num">Total</th><th class="num">Paid</th><th class="num">Owed</th><th></th></tr></thead><tbody>${invRows}</tbody></table>
            <div class="muted small">Tap an invoice to print it.</div>` : '<div class="muted small">No saved invoices. Make T&amp;M invoices on the Invoice tab in the phone app.</div>'}
        </div>` : ''}
      </div>
    </div>`;
}

function jobActionsHtml(e, { closedOut, st, locked, canEdit }) {
  const statusSel = st === 'WON_IN_PROGRESS'
    ? '<span class="muted small">Won / In Progress (change it from the phone app)</span>'
    : `<label class="small muted">Status <select data-action="status" ${canEdit ? '' : 'disabled'}>
        ${WEB_STATUSES.map(([v, l]) => `<option value="${v}" ${estimateStatus(v) === st ? 'selected' : ''}>${l}</option>`).join('')}
        <option value="__won" disabled>Won / In Progress — mark from the phone app</option></select></label>`;
  return `<div class="card row small" style="padding:10px 14px">
    ${statusSel}
    ${canEdit && !locked ? '<button class="ghost" data-action="edit-details">Edit details</button>' : ''}
    ${canEdit && !e.archived && locked ? '<button class="ghost" data-action="unlock-sent">Unlock to edit</button>' : ''}
    ${canEdit && !e.archived && unlockedSent.has(e.localId) ? `<button class="ghost" data-action="lock-sent">Lock again</button><span class="neg">${
      st === 'PROPOSAL_SENT' ? 'Editing a sent quote — re-send it when done.' : 'Editing a quote the client already agreed to.'}</span>` : ''}
    <span class="grow"></span>
    ${e.archived
      ? `<button class="ghost" data-action="archive" data-value="0" ${canEdit ? '' : 'disabled'}>${folderFor(e) === 'Expired' ? 'Restore (re-send)' : 'Restore'}</button>`
      : `<button class="ghost" data-action="archive" data-value="1" ${canEdit ? '' : 'disabled'}>Archive</button>`}
    ${closedOut
      ? '<button class="ghost" data-action="closeout" data-value="0">🔓 Reopen</button>'
      : '<button class="ghost" data-action="closeout" data-value="1">🔒 Close out</button>'}
  </div>`;
}

// ---------------- clients ----------------
const norm = (v) => String(v || '').trim().toLowerCase();

/** Jobs for a client: linked by id, or (older jobs) by the same client name. */
function clientJobs(c) {
  return S.estimates
    .filter((e) => (e.clientLocalId && e.clientLocalId === c.localId) || (!e.clientLocalId && norm(e.clientName) && norm(e.clientName) === norm(c.name)))
    .sort((a, b) => updatedMs(b) - updatedMs(a));
}

function wonRevenue(jobs) {
  return jobs
    .filter((e) => ['WON_IN_PROGRESS', 'COMPLETED'].includes(estimateStatus(e.status)))
    .reduce((a, e) => a + (S.billing[e.localId]?.timeAndMaterials
      ? (byEst(S.invoices)[e.localId] || []).reduce((t, i) => t + D(i.total || 0), 0n)
      : estimateTotals(e).co.revisedContractTotal), 0n);
}

function renderClients(params) {
  const q = norm(params.get('q'));
  const list = S.clients
    .filter((c) => !q || [c.name, c.companyName, c.phone, c.email, c.address].some((v) => norm(v).includes(q)))
    .sort((a, b) => norm(a.name).localeCompare(norm(b.name)));
  const rows = list.map((c) => {
    const jobs = clientJobs(c);
    const open = jobs.filter((e) => !e.archived && ['DRAFT', 'PROPOSAL_SENT', 'WON_IN_PROGRESS'].includes(estimateStatus(e.status))).length;
    return `<tr class="click" data-href="#/client/${c.localId}">
      <td><strong>${esc(c.name)}</strong>${c.companyName ? `<div class="muted small">${esc(c.companyName)}</div>` : ''}</td>
      <td class="small">${esc(c.phone || '')}${c.email ? `<div class="muted">${esc(c.email)}</div>` : ''}</td>
      <td class="small muted">${esc(c.address || '')}</td>
      <td class="num">${jobs.length}${open ? ` <span class="muted small">(${open} open)</span>` : ''}</td>
      ${S.isAdmin ? `<td class="num">${formatMoney(wonRevenue(jobs))}</td>` : ''}</tr>`;
  }).join('');
  return `
    ${warningsHtml()}
    <div class="row" style="margin-bottom:12px">
      <h1 class="grow" style="margin:0;font-size:22px">Clients <span class="muted" style="font-size:15px">(${S.clients.length})</span></h1>
      <input type="search" id="clientSearch" placeholder="Search name, phone, email or address" value="${esc(params.get('q') || '')}">
      ${S.isAdmin ? '<button data-client-action="add">+ Add client</button>' : ''}
    </div>
    <div class="card" style="padding:4px 8px">
      ${list.length ? `<table><thead><tr><th>Client</th><th>Contact</th><th>Address</th><th class="num">Jobs</th>${S.isAdmin ? '<th class="num">Won</th>' : ''}</tr></thead><tbody>${rows}</tbody></table>`
        : `<div class="center muted">${q ? 'No clients match your search.' : 'No clients yet.'}</div>`}
    </div>`;
}

function renderClient(id) {
  const c = S.clients.find((x) => String(x.localId) === String(id));
  if (!c) return '<a class="back" href="#/clients">← Clients</a><div class="card center muted">That client wasn\'t found. It may have been deleted.</div>';
  const jobs = clientJobs(c);
  const tel = (c.phone || '').replace(/[^0-9+]/g, '');
  const mapUrl = c.address ? `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(c.address)}` : '';
  return `
    <a class="back" href="#/clients">← Clients</a>
    <div class="row" style="margin-bottom:12px">
      <h1 class="grow" style="margin:0;font-size:24px">${esc(c.name)}${c.companyName ? ` <span class="muted" style="font-size:16px">${esc(c.companyName)}</span>` : ''}</h1>
      ${S.isAdmin ? '<button class="ghost" data-client-action="edit">Edit</button>' : ''}
    </div>
    <div class="grid2">
      <div class="card"><h2>Jobs (${jobs.length})</h2>
        ${jobs.length ? `<table><thead><tr><th>Job</th><th>Status</th>${S.isAdmin ? '<th class="num">Total</th>' : ''}<th class="num">Updated</th></tr></thead><tbody>
          ${jobs.map((e) => `<tr class="click" data-href="#/job/${e.localId}"><td><strong>${esc(title(e))}</strong>${flagBadges(e)}<div class="muted small">${esc(e.jobAddress || '')}</div></td>
            <td>${statusBadge(e)}</td>${S.isAdmin ? `<td class="num">${formatMoney(estimateTotals(e).co.revisedContractTotal)}</td>` : ''}<td class="num muted">${fmtDate(updatedMs(e))}</td></tr>`).join('')}
          </tbody></table>${S.isAdmin ? `<div class="small muted" style="margin-top:8px">Won &amp; completed: <strong>${formatMoney(wonRevenue(jobs))}</strong></div>` : ''}`
          : '<div class="muted">No jobs for this client yet. Start one in the phone app and pick this client.</div>'}
      </div>
      <div class="card"><h2>Contact</h2>
        <table class="totals">
          <tr><td class="muted">Phone</td><td>${c.phone ? `<a href="tel:${esc(tel)}">${esc(c.phone)}</a>` : '—'}</td></tr>
          <tr><td class="muted">Email</td><td>${c.email ? `<a href="mailto:${esc(c.email)}">${esc(c.email)}</a>` : '—'}</td></tr>
          <tr><td class="muted">Address</td><td>${c.address ? `<a href="${mapUrl}" target="_blank" rel="noopener">${esc(c.address)}</a>` : '—'}</td></tr>
        </table>
        ${c.notes ? `<h2 style="margin-top:14px">Notes</h2><div class="pre small">${esc(c.notes)}</div>` : ''}
      </div>
    </div>`;
}

function companyHeader() {
  const c = S.company || {};
  const lines = [
    [c.contractorAddress, [c.contractorCity, c.contractorState].filter(Boolean).join(', '), c.contractorZip].filter(Boolean).join(' '),
    [c.contractorPhone, c.contractorEmail].filter(Boolean).join(' · '),
    (c.contractorLicenses || []).filter(Boolean).join(' · '),
  ].filter(Boolean);
  const logo = (c.contractorLogoDataUrl || '').startsWith('data:image') ? `<img class="logo-img" src="${esc(c.contractorLogoDataUrl)}" alt="">` : '';
  return `<div class="row" style="align-items:flex-start">${logo}<div><h1>${esc(c.name || 'Your Company')}</h1>${lines.map((l) => `<div class="small">${esc(l)}</div>`).join('')}</div></div>`;
}

function renderProposal(id) {
  const e = forClient(S.estimates.find((x) => String(x.localId) === String(id)));
  if (!e || !S.isAdmin) return '<div class="card center muted">Not available.</div>';
  const { calc, co } = estimateTotals(e);
  const noPrice = calc.lines.filter((l) => missingPrice(l.item));
  const total = co.approved.length ? co.revisedContractTotal : calc.grandTotal;
  const sectionCosts = calc.sections.map((s) => `<tr><td>${esc(s.category)}</td><td class="num">${formatMoney(s.clientMaterialTotal)}</td>
      <td class="num">${formatMoney(s.clientLaborTotal)}</td><td class="num"><strong>${formatMoney(s.clientTotal)}</strong></td></tr>`).join('');
  const rows = calc.sections.map((s) => `<tr class="section"><td colspan="3">${esc(s.category)}</td><td class="num">${formatMoney(s.clientTotal)}</td></tr>
    ${s.visibleLines.map((l) => `<tr><td>${esc(l.item.itemName)}</td><td>${esc(clientItemNumber(l.item) || '—')}</td><td class="num">${l.billedQty} ${esc(l.item.unit || '')}</td><td></td></tr>`).join('')}
    ${s.hiddenCount ? `<tr><td colspan="3">${esc(s.category)} <span class="muted small">(${s.hiddenCount} item${s.hiddenCount === 1 ? '' : 's'})</span></td><td></td></tr>` : ''}
    ${s.clientMaterialTotal > 0n ? `<tr><td colspan="3"><strong>Materials for this section</strong></td><td class="num">${formatMoney(s.clientMaterialTotal)}</td></tr>` : ''}
    ${s.laborHours > 0 ? `<tr><td colspan="2"><strong>Labor for this section</strong></td><td class="num">${s.laborHours.toFixed(2)} hrs</td><td class="num">${formatMoney(s.clientLaborTotal)}</td></tr>` : ''}`).join('');
  const coRows = co.approved.map((c) => `<tr><td colspan="3">${esc(c.co.co_number)} — ${esc(c.co.title || 'Change order')}</td><td class="num">${formatMoney(c.calc.grandTotal)}</td></tr>`).join('');
  return `
    <div class="row no-print" style="margin-bottom:12px"><a class="back grow" href="#/job/${e.localId}">← Back to job</a>
      <button onclick="window.print()">Print / Save as PDF</button></div>
    ${noPrice.length ? `<div class="error no-print" style="margin-bottom:12px"><strong>${noPrice.length === 1 ? '1 item is' : `${noPrice.length} items are`} missing a price.</strong>
      Look ${noPrice.length === 1 ? 'it' : 'them'} over before this goes out: ${noPrice.map((l) => esc(l.item.itemName || 'Line item')).join(', ')}.</div>` : ''}
    <div class="doc">
      <div class="doc-head">${companyHeader()}<div><div class="big">PROPOSAL</div><div class="small" style="text-align:right">${fmtDate(Date.now())}</div></div></div>
      <div class="row" style="align-items:flex-start;margin-bottom:18px">
        <div class="grow"><div class="muted small">PREPARED FOR</div><strong>${esc(e.clientName || 'Client')}</strong><div>${esc(e.jobAddress || '')}</div></div>
        <div class="grow"><div class="muted small">PROJECT</div><strong>${esc(e.projectTitle || 'Project')}</strong></div>
      </div>
      ${calc.lines.length ? `<h3>Cost by section</h3>
      <table><thead><tr><th>Section</th><th class="num">Materials</th><th class="num">Labor</th><th class="num">Total</th></tr></thead><tbody>${sectionCosts}
        <tr><td colspan="3"><strong>Subtotal before tax</strong></td><td class="num"><strong>${formatMoney(calc.subtotalBeforeTax)}</strong></td></tr></tbody></table>` : ''}
      ${e.proposalScopeNarrative || e.scopeNotes ? `<h3>Scope of work</h3><div class="pre">${esc(e.proposalScopeNarrative || e.scopeNotes)}</div>` : ''}
      <h3>Pricing</h3>
      <table><thead><tr><th>Description</th><th>Item #</th><th class="num">Qty</th><th class="num">Price</th></tr></thead><tbody>${rows}
        <tr><td colspan="3">Sales tax</td><td class="num">${formatMoney(calc.taxAmount)}</td></tr>
        ${coRows ? `<tr><td colspan="4"><strong>Approved change orders</strong></td></tr>${coRows}` : ''}
        <tr><td colspan="3"><strong>Total</strong></td><td class="num"><strong>${formatMoney(total)}</strong></td></tr></tbody></table>
      <h3>Payment schedule</h3>
      <table>${paymentSchedule(total).map((p) => `<tr><td><strong>${p.title} (${p.pct})</strong><div class="muted small">${p.detail}</div></td><td class="num">${formatMoney(p.amount)}</td></tr>`).join('')}</table>
      <p class="small muted">Proposal valid for ${EXPIRY_DAYS} days from date above. By signing below, the client approves the scope of work, total contract pricing, payment schedule, and any listed site verification items.</p>
      <div class="sig"><div>Client signature &amp; date</div><div>${esc(S.company?.name || 'Contractor')} &amp; date</div></div>
    </div>`;
}

function renderInvoice(id, invId) {
  const e = S.estimates.find((x) => String(x.localId) === String(id));
  const i = S.invoices.find((x) => x._id === invId);
  if (!e || !i || !S.isAdmin) return '<div class="card center muted">Invoice not found.</div>';
  const paid = Math.min(i.amountPaid || 0, i.total || 0);
  return `
    <div class="row no-print" style="margin-bottom:12px"><a class="back grow" href="#/job/${e.localId}">← Back to job</a>
      <button onclick="window.print()">Print / Save as PDF</button></div>
    <div class="doc">
      <div class="doc-head">${companyHeader()}<div><div class="big">INVOICE</div><div class="small" style="text-align:right"># ${esc(i.invoiceNumber)}<br>${fmtDate(i.issuedAtMs)}</div></div></div>
      <div class="row" style="align-items:flex-start;margin-bottom:18px">
        <div class="grow"><div class="muted small">BILL TO</div><strong>${esc(e.clientName || 'Client')}</strong><div>${esc(e.jobAddress || '')}</div></div>
        <div class="grow"><div class="muted small">JOB</div><strong>${esc(e.projectTitle || 'Time & Materials work')}</strong>
          ${i.periodStartMs ? `<div class="small muted">Work since ${fmtDate(i.periodStartMs)}</div>` : ''}</div>
      </div>
      <table class="totals" style="max-width:420px;margin-left:auto">
        <tr><td>Labor (${(i.laborHours || 0).toFixed(2)} h)</td><td class="num">${formatMoney(i.laborTotal)}</td></tr>
        <tr><td>Materials</td><td class="num">${formatMoney(i.materialTotal)}</td></tr>
        ${i.taxTotal > 0 ? `<tr><td>Sales tax</td><td class="num">${formatMoney(i.taxTotal)}</td></tr>` : ''}
        <tr class="grand"><td>Invoice total</td><td class="num">${formatMoney(i.total)}</td></tr>
        ${paid > 0 ? `<tr><td>Payments received</td><td class="num">−${formatMoney(paid)}</td></tr>` : ''}
        <tr class="grand"><td>Balance due</td><td class="num">${formatMoney(Math.max(0, i.total - paid))}</td></tr>
      </table>
      ${i.notes ? `<h3>Notes</h3><div class="pre">${esc(i.notes)}</div>` : ''}
      <p class="small muted" style="margin-top:30px">This summary shows the saved invoice totals. The detailed line-by-line PDF is made from the phone app's Invoice tab.</p>
      <p><strong>Thank you for your business!</strong></p>
    </div>`;
}

function barChart(monthly) {
  const data = monthly.slice(-12);
  if (!data.length) return '<div class="muted">No jobs in this range.</div>';
  const W = 760, H = 220, pad = 34;
  const maxV = Math.max(1, ...data.map((m) => Math.max(toNum(m.revenue), toNum(m.actualCost))));
  const bw = (W - pad * 2) / data.length;
  const y = (v) => H - pad - (v / maxV) * (H - pad * 2);
  const bars = data.map((m, i) => {
    const x = pad + i * bw;
    const r = toNum(m.revenue), c = toNum(m.actualCost);
    return `<rect x="${x + bw * 0.12}" y="${y(r)}" width="${bw * 0.36}" height="${H - pad - y(r)}" fill="#1e293b" rx="3"><title>${m.label} revenue ${formatMoney(r)}</title></rect>
      <rect x="${x + bw * 0.52}" y="${y(c)}" width="${bw * 0.36}" height="${H - pad - y(c)}" fill="#d97706" rx="3"><title>${m.label} cost ${formatMoney(c)}</title></rect>
      <text x="${x + bw / 2}" y="${H - 12}" font-size="11" text-anchor="middle" fill="#64748b">${m.label}</text>`;
  }).join('');
  return `<svg class="chart" viewBox="0 0 ${W} ${H}" preserveAspectRatio="none"><line x1="${pad}" y1="${H - pad}" x2="${W - pad}" y2="${H - pad}" stroke="#e2e8f0"/>${bars}</svg>
    <div class="small muted"><span style="color:#1e293b">■</span> Revenue &nbsp; <span style="color:#d97706">■</span> Cost (actual)</div>`;
}

function renderPnl(params) {
  if (!S.isAdmin) return '<div class="card center muted">The P&amp;L is for admins only.</div>';
  const statusFilter = params.get('status') || 'APPROVED_WON';
  const timeframe = params.get('time') || 'ALL_TIME';
  const pnl = calculatePnl(S.estimates.map(jobBundle), S.settings, { statusFilter, timeframe, crewCostPerHour: S.crewCostPerHour });
  const sel = (name, opts, val) => `<select data-filter="${name}">${opts.map(([v, l]) => `<option value="${v}" ${v === val ? 'selected' : ''}>${l}</option>`).join('')}</select>`;
  const cls = (v) => (v < 0n ? 'neg' : 'pos');
  const rows = [...pnl.rows].sort((a, b) => toNum(b.revenue) - toNum(a.revenue)).map((r) => `<tr class="click" data-href="#/job/${r.job.est.localId}">
      <td><strong>${esc(title(r.job.est))}</strong>${r.isTimeAndMaterials ? '<span class="badge b-tm">T&amp;M</span>' : ''}<div class="muted small">${esc(r.job.est.clientName || '')}</div></td>
      <td>${statusBadge(r.job.est)}</td>
      <td class="num">${formatMoney(r.revenue)}</td><td class="num">${formatMoney(r.actualJobCost)}</td>
      <td class="num ${cls(r.actualNetProfit)}">${formatMoney(r.actualNetProfit)}</td><td class="num">${r.actualMarginPct.toFixed(1)}%</td></tr>`).join('');
  return `
    ${warningsHtml()}
    <div class="row" style="margin-bottom:14px">
      <h1 class="grow" style="margin:0;font-size:22px">Profit &amp; Loss</h1>
      ${sel('status', [['ALL', 'All jobs'], ['APPROVED_WON', 'Won & completed'], ['PENDING', 'Open quotes']], statusFilter)}
      ${sel('time', [['ALL_TIME', 'All time'], ['YEAR_TO_DATE', 'Year to date'], ['LAST_90_DAYS', 'Last 90 days'], ['THIS_MONTH', 'This month']], timeframe)}
    </div>
    ${pnl.missingCrewCost ? '<div class="card neg">These margins aren\'t right yet: labor is counted at the rate you charge, so it shows no profit on labor. Save what a worker costs you on the P&amp;L tab in the phone app.</div>' : ''}
    <div class="kpis">
      <div class="kpi"><div class="label">Revenue (pre-tax)</div><div class="value">${formatMoney(pnl.totalRevenue)}</div></div>
      <div class="kpi"><div class="label">Costs (actual)</div><div class="value">${formatMoney(pnl.totalActualCosts)}</div><div class="small muted">Quoted ${formatMoney(pnl.totalCosts)}</div></div>
      <div class="kpi"><div class="label">Net profit</div><div class="value ${cls(pnl.actualNetProfit)}">${formatMoney(pnl.actualNetProfit)}</div></div>
      <div class="kpi"><div class="label">Margin</div><div class="value">${pnl.actualProfitMarginPct.toFixed(1)}%</div><div class="small muted">Quoted ${pnl.profitMarginPct.toFixed(1)}%</div></div>
    </div>
    ${pnl.tmJobCount ? `<div class="card"><h2>Time &amp; Materials billing (${pnl.tmJobCount} job${pnl.tmJobCount === 1 ? '' : 's'})</h2>
      <div class="kpis" style="margin:0"><div class="kpi"><div class="label">Invoiced</div><div class="value">${formatMoney(pnl.totalInvoiced)}</div></div>
      <div class="kpi"><div class="label">Collected</div><div class="value">${formatMoney(pnl.totalCollected)}</div></div>
      <div class="kpi"><div class="label">Owed</div><div class="value ${pnl.totalOutstanding > 0n ? 'neg' : ''}">${formatMoney(pnl.totalOutstanding)}</div></div></div></div>` : ''}
    <div class="card"><h2>By month</h2>${barChart(pnl.monthly)}</div>
    <div class="card" style="padding:4px 8px"><table><thead><tr><th>Job</th><th>Status</th><th class="num">Revenue</th><th class="num">Cost</th><th class="num">Profit</th><th class="num">Margin</th></tr></thead>
      <tbody>${rows || '<tr><td colspan="6" class="center muted">No jobs match these filters.</td></tr>'}</tbody></table>
      <div class="small muted" style="padding:8px 10px">Open jobs start at the quoted cost, and receipts and clocked hours come out of it. Finished jobs count what was really spent. T&amp;M jobs count invoiced amounts plus approved change orders, less receipts and clocked hours × crew cost. Labor counts at what a worker costs you, not the rate you charge. Overhead isn't taken out of the margin. A job counts in the month it was won.</div></div>`;
}

// ---------------- calendar ----------------
function renderCalendar(params) {
  const now = new Date();
  const [y, m] = /^\d{4}-\d{1,2}$/.test(params.get('month') || '') ? params.get('month').split('-').map(Number) : [now.getFullYear(), now.getMonth() + 1];
  const first = new Date(y, m - 1, 1);
  const monthKey = (d) => `${d.getFullYear()}-${d.getMonth() + 1}`;
  const items = calendarItems(S.estimates, S.events, expiresMs);
  const time = (ms) => (ms ? `${new Date(ms).toLocaleTimeString('en-US', { hour: 'numeric', minute: '2-digit' })} ` : '');
  const itemHtml = (i) => {
    if (i.kind === 'meeting') {
      const where = i.event.location ? ` · ${i.event.location}` : '';
      return `<div class="cal-item cal-meeting" title="${esc((i.event.title || '') + where)}">${time(i.timeMs)}${esc(i.event.title || 'Meeting')}</div>`;
    }
    return `<a class="cal-item cal-${i.kind}" href="#/job/${i.est.localId}" title="${esc(title(i.est))}">${i.kind === 'stale' ? 'Quote stale: ' : time(i.timeMs)}${esc(title(i.est))}</a>`;
  };
  const cells = [];
  const start = new Date(y, m - 1, 1 - first.getDay());
  const last = new Date(y, m, 0);
  for (let d = start; d <= last || d.getDay() !== 0; d = new Date(d.getFullYear(), d.getMonth(), d.getDate() + 1)) {
    const key = dayKey(d.getTime());
    cells.push(`<div class="cal-day ${d.getMonth() === m - 1 ? '' : 'cal-other'} ${key === dayKey(now.getTime()) ? 'cal-today' : ''}">
      <div class="cal-num"><span class="cal-dow">${d.toLocaleDateString('en-US', { weekday: 'short' })} </span>${d.getDate()}</div>${(items[key] || []).map(itemHtml).join('')}</div>`);
  }
  return `
    ${warningsHtml()}
    <div class="row" style="margin-bottom:12px">
      <h1 class="grow" style="margin:0;font-size:22px">${first.toLocaleDateString('en-US', { month: 'long', year: 'numeric' })}</h1>
      <a class="btn" href="#/calendar?month=${monthKey(new Date(y, m - 2, 1))}" aria-label="Previous month">‹</a>
      <a class="btn" href="#/calendar">Today</a>
      <a class="btn" href="#/calendar?month=${monthKey(new Date(y, m, 1))}" aria-label="Next month">›</a>
    </div>
    <div class="cal-head">${['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'].map((d) => `<div>${d}</div>`).join('')}</div>
    <div class="cal-grid">${cells.join('')}</div>
    <div class="small muted" style="margin-top:10px"><span class="cal-key cal-job"></span> Job starts <span class="cal-key cal-meeting"></span> Meetings
      <span class="cal-key cal-stale"></span> Sent quote goes stale. Add or move things in the phone app.</div>`;
}

// ---------------- worker hours ----------------
const jobName = (id) => { if (OFF_JOB[id]) return OFF_JOB[id].title; const e = S.estimates.find((x) => x.localId === id); return e ? title(e) : 'Deleted job'; };
const hoursWeek = (params) => {
  const picked = Date.parse(`${params.get('week') || ''}T12:00`);
  return weekStart(Number.isFinite(picked) ? picked : Date.now());
};
/** Crew see their own hours; admins see everyone's. */
const visibleLabor = () => (S.isAdmin ? S.labor : S.labor.filter((l) => l.workerUid === S.user.uid));
const shortDay = (ms) => new Date(ms).toLocaleDateString('en-US', { month: 'short', day: 'numeric' });
const clockTime = (ms) => new Date(ms).toLocaleTimeString('en-US', { hour: 'numeric', minute: '2-digit' });

function punchNotesHtml(l) {
  if (!S.punches.length) return '';
  return punchNotes(l, S.punches).map((n) => `<div class="small ${n.warn ? 'neg' : 'muted'}">${n.warn ? '⚠ ' : ''}${esc(n.text)}${
    n.point ? ` <a href="https://www.google.com/maps/search/?api=1&query=${n.point.lat},${n.point.lng}" target="_blank" rel="noopener">Map</a>` : ''}</div>`).join('');
}

/** Office and yard time have no job page to open. */
const jobLink = (id) => (OFF_JOB[id] ? '' : `class="click" data-href="#/job/${id}"`);

/** Every finished hour on the job next to the hours in its quote (approved change orders included). */
function jobHoursRow(id, thisWeek) {
  const e = S.estimates.find((x) => x.localId === id);
  const soFar = S.labor.filter((l) => l.estimateLocalId === id && l.endedAtMs > 0).reduce((a, l) => a + laborHours(l), 0);
  const { calc, co } = e ? estimateTotals(e) : {};
  const hourly = isTimeAndMaterial(e, S.billing[id]);
  const quoted = e && !hourly ? calc.totalLaborHours + co.approvedLaborHoursDelta : 0;
  const left = quoted - soFar;
  const noQuote = OFF_JOB[id] ? 'Never billed' : hourly ? 'Time and material' : 'none';
  return `<tr ${jobLink(id)}><td>${esc(jobName(id))}</td><td class="num">${thisWeek.toFixed(2)}</td><td class="num">${soFar.toFixed(2)}</td>
    <td class="num">${quoted > 0 ? quoted.toFixed(2) : `<span class="muted">${noQuote}</span>`}</td>
    <td class="num ${quoted > 0 && left < 0 ? 'neg' : ''}">${quoted > 0 ? (left < 0 ? `${(-left).toFixed(2)} over` : left.toFixed(2)) : ''}</td></tr>`;
}

/** The day in the address, or today on this week's page. Null on another week until a day is picked. */
function hoursDay(params, weekMs) {
  const picked = Date.parse(`${params.get('day') || ''}T12:00`);
  if (Number.isFinite(picked)) return dayStart(picked);
  return weekStart(Date.now()) === weekMs ? dayStart(Date.now()) : null;
}
const dayLink = (ms) => `#/hours?week=${dayKey(weekStart(ms))}&day=${dayKey(ms)}`;

/** Everybody's punches across one day, as bars. A running one ends at now. */
function dayChartHtml(start) {
  const now = Date.now();
  const today = dayStart(now);
  const day = dayHours(visibleLabor(), start, now);
  const { from, to } = dayWindow(day, start, now);
  const at = (ms) => Math.min(100, Math.max(0, ((ms - from) / (to - from)) * 100));
  const step = to - from > 15 * 3600000 ? 6 : 3;
  const marks = [];
  for (let ms = from; ms <= to; ms += step * 3600000) marks.push(ms);
  const fix = (l) => (S.isAdmin ? `data-hours-action="edit" data-id="${esc(l._id)}"` : 'disabled');
  const span = (l) => `${l.startedAtMs < start ? `${shortDay(l.startedAtMs)}, ` : ''}${clockTime(l.startedAtMs)} to ${l.endedAtMs > 0 ? clockTime(l.endedAtMs) : 'now'}`;
  const onNow = day.filter((w) => w.running).length;
  const lunch = (w) => (start === today ? lunchSince(w, S.punches) : 0);
  const eating = day.filter(lunch).length;
  return `<div class="card no-print" id="dayChart">
    <div class="row"><h2 class="grow" style="margin:0">${start === today ? 'Today, ' : ''}${new Date(start).toLocaleDateString('en-US', { weekday: 'long', month: 'short', day: 'numeric' })}</h2>
      <a class="btn ghost" href="${dayLink(dayStart(start, -1))}" aria-label="Day before">‹</a>
      ${start < today ? `<a class="btn ghost" href="${dayLink(dayStart(start, 1))}" aria-label="Day after">›</a>` : ''}</div>
    <p class="small muted" style="margin:4px 0 12px">${start === today ? `<strong>${onNow ? `${onNow} on the clock now.` : 'Nobody is on the clock.'}${eating ? ` ${eating} at lunch.` : ''}</strong> ${navigator.onLine ? 'Clock-ins show up here on their own.' : 'No internet. This is what the page had last.'}` : ''}
      ${S.isAdmin && day.length ? 'Click any time to fix it.' : ''}</p>
    ${day.length ? `<div class="day-row"><span></span><div class="day-marks">${marks.map((ms) => `<span ${ms === to ? 'class="end"' : ''} style="left:${at(ms)}%">${new Date(ms).toLocaleTimeString('en-US', { hour: 'numeric' })}</span>`).join('')}</div><span></span></div>
    ${day.map((w) => `<div class="day-row"><strong>${esc(w.name)}</strong>
      <div class="day-track">${w.entries.map((l) => `<button class="day-bar ${l.endedAtMs > 0 ? '' : 'on'}" ${fix(l)} title="${esc(`${jobName(l.estimateLocalId)}, ${span(l)}`)}" aria-label="${esc(`${w.name}, ${jobName(l.estimateLocalId)}, ${span(l)}`)}"
        style="left:${at(l.startedAtMs)}%;width:calc(${at(l.endedAtMs > 0 ? l.endedAtMs : now) - at(l.startedAtMs)}% - 2px)"></button>`).join('')}</div>
      <span class="num"><strong>${w.total.toFixed(2)} h</strong></span>
      <div class="day-list">${lunch(w) ? `<strong class="small">At lunch since ${clockTime(lunch(w))}</strong>` : ''}${w.entries.map((l) => `<button class="day-punch" ${fix(l)}><span class="day-dot ${l.endedAtMs > 0 ? '' : 'on'}"></span>${span(l)}${l.breakMinutes ? `, ${l.breakMinutes} min lunch` : ''} <span class="muted">${esc(jobName(l.estimateLocalId))}</span>${
        l.startedAtMs < start ? '<span class="neg">⚠ Still on from before today. Did they forget to clock out?</span>' : ''}</button>`).join('')}</div></div>`).join('')}`
    : `<div class="muted">${start === today ? 'No hours yet today.' : 'No hours this day.'}</div>`}</div>`;
}

function renderHours(params) {
  const start = hoursWeek(params);
  const dayShown = hoursDay(params, start);
  const days = dayStarts(start);
  const week = weekHours(visibleLabor(), start, jobName);
  const h = (v) => (v > 0 ? v.toFixed(2) : '<span class="muted">0</span>');
  const thisWeek = weekStart(Date.now());
  const rows = week.map((w) => `<tr class="section"><td>${esc(w.name)}${w.running ? `<div class="small muted">On the clock since ${shortDay(w.running.startedAtMs)}, ${clockTime(w.running.startedAtMs)} at ${esc(jobName(w.running.estimateLocalId))}</div>` : ''}</td>
      ${days.slice(0, 7).map((_, i) => `<td class="num">${h(w.jobs.reduce((a, j) => a + j.days[i], 0))}</td>`).join('')}<td class="num">${w.total.toFixed(2)}</td></tr>
    ${w.jobs.map((j) => `<tr ${jobLink(j.jobId)}><td>${esc(j.title)}</td>${j.days.map((d) => `<td class="num">${h(d)}</td>`).join('')}<td class="num"><strong>${j.total.toFixed(2)}</strong></td></tr>`).join('')}`).join('');
  const jobs = {};
  week.forEach((w) => w.jobs.forEach((j) => { jobs[j.jobId] = (jobs[j.jobId] || 0) + j.total; }));
  const total = week.reduce((a, w) => a + w.total, 0);
  const punches = visibleLabor().filter((l) => l.startedAtMs >= days[0] && l.startedAtMs < days[7]).sort((a, b) => b.startedAtMs - a.startedAtMs);
  return `
    ${warningsHtml()}
    <div class="row" style="margin-bottom:12px">
      <h1 class="grow" style="margin:0;font-size:22px">${S.isAdmin ? 'Worker hours' : 'My hours'}: ${shortDay(days[0])} to ${shortDay(days[6])}</h1>
      <a class="btn no-print" href="#/hours?week=${dayKey(weekStart(start, -1))}" aria-label="Week before">‹</a>
      <a class="btn no-print" href="#/hours">This week</a>
      ${start < thisWeek ? `<a class="btn no-print" href="#/hours?week=${dayKey(weekStart(start, 1))}" aria-label="Week after">›</a>` : ''}
    </div>
    <div class="row no-print" style="margin-bottom:12px">
      ${S.isAdmin ? '<button data-hours-action="add">+ Add hours for a worker</button>' : ''}
      ${total ? '<button class="ghost" data-hours-action="csv">Download spreadsheet</button><button class="ghost" data-hours-action="print">Print</button>' : ''}
      ${S.isAdmin ? '<button class="ghost" data-hours-action="link">Copy the crew\'s clock-in link</button>' : ''}
    </div>
    ${dayShown == null ? '' : dayChartHtml(dayShown)}
    <div class="card" style="padding:4px 8px;overflow-x:auto">
      ${week.length ? `<table><thead><tr><th>Worker and job</th>${days.slice(0, 7).map((d) => `<th class="num"><a href="${dayLink(d)}">${new Date(d).toLocaleDateString('en-US', { weekday: 'short' })} ${new Date(d).getDate()}</a></th>`).join('')}<th class="num">Total</th></tr></thead>
        <tbody>${rows}<tr><td><strong>All hours</strong></td><td colspan="7"></td><td class="num"><strong>${total.toFixed(2)}</strong></td></tr></tbody></table>`
        : '<div class="center muted">No hours this week.</div>'}
    </div>
    ${S.isAdmin && total ? `<div class="card" style="overflow-x:auto"><h2>Hours against the quote</h2><table><thead><tr><th>Job</th><th class="num">This week</th><th class="num">So far</th><th class="num">Quoted</th><th class="num">Left</th></tr></thead>
      <tbody>${Object.entries(jobs).sort((a, b) => b[1] - a[1]).map(([id, v]) => jobHoursRow(Number(id), v)).join('')}</tbody></table></div>` : ''}
    ${punches.length ? `<div class="card no-print"><h2>Every punch</h2>${S.isAdmin ? '<div class="muted small" style="margin-bottom:6px">Click one to fix it.</div>' : ''}
      <table>${punches.map((l) => `<tr ${S.isAdmin ? `class="click" data-hours-action="edit" data-id="${esc(l._id)}"` : ''}>
        <td><strong>${esc(l.workerName || 'Crew')}</strong><div class="small">${shortDay(l.startedAtMs)}, ${clockTime(l.startedAtMs)} to ${l.endedAtMs > 0 ? clockTime(l.endedAtMs) : 'now'}${l.breakMinutes ? `, ${l.breakMinutes} min lunch` : ''}</div></td>
        <td>${esc(jobName(l.estimateLocalId))}${l.note ? `<div class="small muted">${esc(l.note)}</div>` : ''}</td>
        <td>${S.isAdmin ? punchNotesHtml(l) : ''}</td>
        <td class="num">${l.endedAtMs > 0 ? `${laborHours(l).toFixed(2)} h` : 'On the clock'}</td></tr>`).join('')}</table></div>` : ''}`;
}

const jobOptions = (keepId) => [...Object.entries(OFF_JOB).reverse().map(([id, o]) => [Number(id), `${o.title} (${o.what}, never billed)`]), ...S.estimates
  .filter((e) => e.localId === keepId || estimateStatus(e.status) !== 'DENIED')
  .sort((a, b) => (estimateStatus(b.status) === 'WON_IN_PROGRESS') - (estimateStatus(a.status) === 'WON_IN_PROGRESS') || updatedMs(b) - updatedMs(a))
  .map((e) => [e.localId, `${title(e)} (${STATUS_LABELS[estimateStatus(e.status)]})`])];

/** Name to worker id: teammates first, then names typed in before. */
function knownWorkers() {
  const known = new Map();
  S.labor.filter((l) => l.workerUid.startsWith('name:')).forEach((l) => known.set(l.workerName.trim().toLowerCase(), { uid: l.workerUid, name: l.workerName }));
  S.members.forEach((m) => { const n = m.displayName || m.email; if (n) known.set(n.trim().toLowerCase(), { uid: m.userId, name: n }); });
  return known;
}

function addHoursForm() {
  const known = knownWorkers();
  openForm({
    title: 'Add hours for a worker',
    fields: [
      { name: 'who', label: 'Worker (pick or type a name)', value: '', suggest: [...known.values()].map((w) => w.name) },
      { name: 'job', label: 'Job', type: 'select', options: [['', 'Pick a job'], ...jobOptions()] },
      { name: 'day', label: 'Day', type: 'date', value: dayKey(Date.now()) },
      { name: 'hours', label: 'Hours, or 0:35 for 35 minutes', value: '' },
      { name: 'note', label: 'What they did (optional)', value: '' },
    ],
    submitLabel: 'Add hours',
    onSubmit: async (v) => {
      const typed = v.who.trim();
      if (!typed) throw new Error('Enter the worker\'s name.');
      if (!v.job) throw new Error('Pick a job.');
      const span = typedSpan(new Date(`${v.day}T00:00`).getTime(), hoursTyped(v.hours), Date.now());
      if (!span) throw new Error('Check the day and hours. The day has to have had that many hours already.');
      const w = known.get(typed.toLowerCase()) || { uid: workerIdForName(typed), name: typed };
      if (OFF_JOB[v.job]) await writer.ensureOffJob(Number(v.job), OFF_JOB[v.job].title, OFFICE_SINCE);
      const added = await writer.addLabor({
        workerUid: w.uid, workerName: w.name, estimateLocalId: Number(v.job), startedAtMs: span.start, endedAtMs: span.end, note: v.note.trim() || ADDED_NOTE,
      });
      // It has usually shown up on its own by now
      if (!S.labor.some((l) => l._id === added._id)) S.labor = [...S.labor, added];
      render(); toast(`Hours added for ${w.name}.`);
    },
  });
}

function editPunchForm(l) {
  const local = (ms) => { const d = new Date(ms); return new Date(ms - d.getTimezoneOffset() * 60000).toISOString().slice(0, 16); };
  const opened = l.endedAtMs || 0;
  const done = opened > 0;
  openForm({
    title: `Fix hours for ${l.workerName || 'Crew'}`,
    intro: done ? '' : 'Still on the clock. Leave the end empty to keep it running, or put one in if they forgot to clock out.',
    fields: [
      { name: 'job', label: 'Job', type: 'select', options: jobOptions(l.estimateLocalId), value: l.estimateLocalId },
      { name: 'start', label: 'Start', type: 'datetime-local', value: local(l.startedAtMs) },
      { name: 'end', label: 'End', type: 'datetime-local', value: done ? local(l.endedAtMs) : '' },
      { name: 'lunch', label: 'Unpaid lunch (minutes)', type: 'number', step: '1', value: l.breakMinutes || 0 },
      { name: 'note', label: 'Note', type: 'textarea', value: l.note || '' },
    ],
    extra: [{
      label: 'Delete', danger: true,
      onClick: async () => {
        if (!confirm('Delete these hours? They\'re removed for the whole team.')) throw new Error('Not deleted.');
        await writer.deleteLabor(l);
        S.labor = S.labor.filter((x) => x._id !== l._id);
        render(); toast('Hours deleted.');
      },
    }],
    onSubmit: async (v) => {
      // The boxes only hold minutes, so a time that wasn't touched keeps its seconds
      const ms = (typed, before) => (typed === (before > 0 ? local(before) : '') ? before : new Date(typed).getTime());
      const startedAtMs = ms(v.start, l.startedAtMs);
      const latest = S.labor.find((x) => x._id === l._id);
      if (!latest) throw new Error('These hours were deleted while this was open.');
      if ((latest.endedAtMs || 0) !== opened) throw new Error(`Not saved. ${done ? 'The end time was changed' : `${l.workerName || 'They'} clocked out at ${clockTime(latest.endedAtMs)}`} while this was open. Close this and open it again.`);
      const endedAtMs = v.end ? ms(v.end, l.endedAtMs) : 0;
      const breakMinutes = Math.round(Number(v.lunch) || 0);
      if (!startedAtMs || startedAtMs > Date.now()) throw new Error('Check the start time.');
      if (done && !endedAtMs) throw new Error('Enter the end time.');
      if (endedAtMs && (endedAtMs <= startedAtMs || endedAtMs > Date.now() + 60000)) throw new Error('The end has to be after the start, and not in the future.');
      if (endedAtMs - startedAtMs > 86400000) throw new Error('That\'s longer than 24 hours. Split it in two.');
      if (breakMinutes > 720 || (endedAtMs && breakMinutes * 60000 >= endedAtMs - startedAtMs)) throw new Error('Lunch is longer than the hours worked.');
      if (OFF_JOB[v.job]) await writer.ensureOffJob(Number(v.job), OFF_JOB[v.job].title, OFFICE_SINCE);
      Object.assign(latest, await writer.saveLabor(l, { estimateLocalId: Number(v.job), startedAtMs, endedAtMs, breakMinutes, note: v.note.trim() }));
      render(); toast('Hours saved.');
    },
  });
}

$app.addEventListener('click', (ev) => {
  const el = ev.target.closest('[data-hours-action]');
  if (!el || ev.target.closest('a')) return;
  const start = hoursWeek(new URLSearchParams(location.hash.split('?')[1] || ''));
  const what = el.dataset.hoursAction;
  if (what === 'print') window.print();
  else if (what === 'csv') {
    const a = document.createElement('a');
    a.href = URL.createObjectURL(new Blob(['\ufeff', hoursCsv(weekHours(visibleLabor(), start, jobName), start)], { type: 'text/csv' }));
    a.download = `worker-hours-${dayKey(start)}.csv`;
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 1000);
  } else if (!S.isAdmin) return;
  else if (what === 'add') addHoursForm();
  else if (what === 'link') guarded(() => navigator.clipboard.writeText(new URL('clock/', location.href.split('#')[0]).href), 'Link copied. Send it to your crew with the invite code.');
  else { const l = S.labor.find((x) => x._id === el.dataset.id); if (l) editPunchForm(l); }
});

// ---------------- stale quote banner ----------------
const CLOSED_BANNERS = 'closedStaleQuotes';
const closedBanners = () => { try { return JSON.parse(localStorage.getItem(CLOSED_BANNERS)) || []; } catch { return []; } };
const bannerKey = (e) => `${e.localId}:${sentAtMs(S.billing[e.localId]) || e.archivedAtMs || 0}`;
function staleBannerHtml() {
  if (!S.isAdmin) return '';
  const closed = closedBanners();
  const stale = S.estimates.filter((e) => folderFor(e) === 'Expired' && !closed.includes(bannerKey(e)))
    .sort((a, b) => (b.archivedAtMs || 0) - (a.archivedAtMs || 0));
  if (!stale.length) return '';
  const e = stale[0];
  return `<div class="error row no-print" style="margin-bottom:12px"><span class="grow"><strong>Quote went stale: <a href="#/job/${e.localId}">${esc(title(e))}</a></strong><br>
    <span class="small">${EXPIRY_DAYS} days are up. It needs today's prices and has to be sent again.${stale.length > 1 ? ` ${stale.length - 1} more after this one.` : ''}</span></span>
    <button class="ghost" id="closeStaleBanner" data-key="${esc(bannerKey(e))}" aria-label="Close">✕</button></div>`;
}

function warningsHtml() {
  return S.warnings.length ? `<div class="error small" style="margin-bottom:14px">Some data couldn't load:<br>${S.warnings.map(esc).join('<br>')}</div>` : '';
}

function renderJoin() {
  return `<div class="card" style="max-width:520px;margin:50px auto">
    <h1 style="margin-top:0;font-size:22px">Join your company</h1>
    <p>You're signed in as <strong>${esc(S.user.email || S.user.displayName || '')}</strong>, but this account isn't part of a company yet.</p>
    <p class="muted small">Enter your company's 6-character invite code. An admin can find it in the phone app under <strong>Account → Team</strong>.</p>
    <form id="joinForm" class="row">
      <input id="inviteCode" maxlength="8" placeholder="ABC123" autocomplete="off"
        style="font:inherit;font-size:20px;letter-spacing:4px;text-transform:uppercase;padding:8px 12px;border:1px solid var(--line);border-radius:8px;width:170px">
      <button type="submit">Join</button>
    </form>
    <p id="joinErr" class="small neg"></p>
    <p class="muted small">You'll join as a crew member. For prices, the P&amp;L and invoices, an admin promotes you in the phone app (Account → Team → Promote to Admin).</p>
    <p class="small"><a href="#" id="switchAccount">Use a different Google account</a></p>
  </div>`;
}

function bindJoin() {
  document.getElementById('switchAccount')?.addEventListener('click', (ev) => { ev.preventDefault(); signOut(auth); });
  document.getElementById('joinForm')?.addEventListener('submit', async (ev) => {
    ev.preventDefault();
    const btn = ev.target.querySelector('button');
    const err = document.getElementById('joinErr');
    btn.disabled = true; err.textContent = '';
    try {
      const name = await joinCompanyWithInvite(db, S.user, document.getElementById('inviteCode').value);
      toast(name ? `Joined ${name}.` : 'Joined your company.');
      await loadAll();
    } catch (e) {
      err.textContent = e.message || friendlyError(e);
      btn.disabled = false;
    }
  });
}

function renderSignIn() {
  return `<div class="card center" style="max-width:460px;margin:60px auto">
    <h1 style="margin-top:0">JobSite Quote — Office</h1>
    <p class="muted">Sign in with the same Google account you use in the phone app.</p>
    <button id="signInBtn">Sign in with Google</button>
    <p id="signInErr" class="small neg"></p></div>`;
}

// ---------------- router ----------------
function render() {
  const nav = document.getElementById('nav');
  document.getElementById('signOutBtn').hidden = !S.user;
  document.getElementById('refreshBtn').hidden = !(S.user && S.loaded && S.companyId);
  document.getElementById('userLabel').textContent = S.user ? (S.user.displayName || S.user.email || '') : '';
  nav.hidden = !(S.user && S.companyId);
  document.getElementById('navPnl').hidden = !S.isAdmin;
  document.getElementById('companyName').textContent = S.company?.name || 'JobSite Quote';

  if (!S.user) { $app.innerHTML = renderSignIn(); bind(); return; }
  if (!S.loaded) { $app.innerHTML = '<div class="center muted">Loading your company\'s jobs…</div>'; return; }
  if (S.needsJoin) { $app.innerHTML = renderJoin(); bindJoin(); return; }
  if (S.loadError) { $app.innerHTML = `<div class="error" style="max-width:640px;margin:40px auto">${esc(S.loadError)}</div>`; return; }

  const [path, query = ''] = (location.hash.replace(/^#/, '') || '/jobs').split('?');
  const params = new URLSearchParams(query);
  const parts = path.split('/').filter(Boolean);
  const section = parts[0] === 'pnl' ? 'pnl' : parts[0] === 'hours' ? 'hours' : parts[0] === 'calendar' ? 'calendar' : (parts[0] === 'clients' || parts[0] === 'client') ? 'clients' : 'jobs';
  document.querySelectorAll('[data-nav]').forEach((a) => a.classList.toggle('active', a.dataset.nav === section));
  let html;
  if (parts[0] === 'pnl') html = renderPnl(params);
  else if (parts[0] === 'hours') html = renderHours(params);
  else if (parts[0] === 'calendar') html = renderCalendar(params);
  else if (parts[0] === 'job' && parts[2] === 'proposal') html = renderProposal(parts[1]);
  else if (parts[0] === 'job' && parts[2] === 'invoice') html = renderInvoice(parts[1], parts[3]);
  else if (parts[0] === 'job') html = renderJob(parts[1]);
  else if (parts[0] === 'clients') html = renderClients(params);
  else if (parts[0] === 'client') html = renderClient(parts[1]);
  else html = renderJobs(params);
  $app.innerHTML = (['proposal', 'invoice'].includes(parts[2]) ? '' : staleBannerHtml()) + html;
  bind();
}

function setQuery(updates) {
  const [path, query = ''] = (location.hash.replace(/^#/, '') || '/jobs').split('?');
  const params = new URLSearchParams(query);
  Object.entries(updates).forEach(([k, v]) => (v ? params.set(k, v) : params.delete(k)));
  location.hash = `${path}?${params.toString()}`;
}

function bind() {
  document.getElementById('signInBtn')?.addEventListener('click', async () => {
    try {
      await signInWithPopup(auth, new GoogleAuthProvider());
    } catch (err) {
      document.getElementById('signInErr').textContent = err?.code === 'auth/unauthorized-domain'
        ? 'This website address isn\'t allowed to sign in yet. In Firebase → Authentication → Settings → Authorized domains, add this site\'s address.'
        : friendlyError(err);
    }
  });
  $app.querySelectorAll('[data-href]').forEach((el) => el.addEventListener('click', (ev) => {
    if (ev.target.closest('[data-action]')) return; // buttons inside clickable rows
    location.hash = el.dataset.href;
  }));
  $app.querySelectorAll('[data-folder]').forEach((el) => el.addEventListener('click', () => setQuery({ folder: el.dataset.folder })));
  $app.querySelectorAll('[data-filter]').forEach((el) => el.addEventListener('change', () => setQuery({ [el.dataset.filter]: el.value })));
  document.getElementById('closeStaleBanner')?.addEventListener('click', (ev) => {
    localStorage.setItem(CLOSED_BANNERS, JSON.stringify([...closedBanners(), ev.currentTarget.dataset.key].slice(-500)));
    render();
  });
  const search = document.getElementById('jobSearch') || document.getElementById('clientSearch');
  if (search) {
    let t;
    search.addEventListener('input', () => { clearTimeout(t); t = setTimeout(() => setQuery({ q: search.value.trim() }), 300); });
    if (search.value) { search.focus(); search.setSelectionRange(search.value.length, search.value.length); }
  }
}

// ---------------- editing (admins) ----------------
const dlg = document.createElement('dialog');
dlg.className = 'dlg';
document.body.appendChild(dlg);

function toast(msg, isError = false) {
  const t = document.createElement('div');
  t.className = `toast${isError ? ' toast-err' : ''}`;
  t.textContent = msg;
  document.body.appendChild(t);
  setTimeout(() => t.remove(), isError ? 7000 : 2800);
}

/** Small form dialog. fields: [{ name, label, type, value, step, rows }] */
function openForm({ title: heading, intro = '', fields = [], submitLabel = 'Save', extra = [], onSubmit }) {
  dlg.innerHTML = `<form method="dialog" class="dlg-form">
    <h2>${esc(heading)}</h2>${intro ? `<p class="muted small">${intro}</p>` : ''}
    ${fields.map((f) => (f.type === 'checkbox'
      ? `<label class="chk"><input type="checkbox" name="${f.name}" ${f.value ? 'checked' : ''}> ${esc(f.label)}</label>`
      : f.type === 'select'
        ? `<label>${esc(f.label)}<select name="${f.name}">${f.options.map(([v, l]) => `<option value="${esc(v)}" ${String(v) === String(f.value ?? '') ? 'selected' : ''}>${esc(l)}</option>`).join('')}</select></label>`
      : f.type === 'textarea'
        ? `<label>${esc(f.label)}<textarea name="${f.name}" rows="${f.rows || 4}">${esc(f.value ?? '')}</textarea></label>`
        : `<label>${esc(f.label)}<input name="${f.name}" type="${f.type || 'text'}" ${f.step ? `step="${f.step}" min="0"` : ''} ${f.suggest ? `list="dl_${f.name}" autocomplete="off"` : ''} value="${esc(f.value ?? '')}">${
          f.suggest ? `<datalist id="dl_${f.name}">${f.suggest.map((v) => `<option value="${esc(v)}"></option>`).join('')}</datalist>` : ''}</label>`)).join('')}
    <p class="dlg-err neg small"></p>
    <div class="row">${extra.map((b, i) => `<button type="button" class="ghost ${b.danger ? 'danger' : ''}" data-extra="${i}">${esc(b.label)}</button>`).join('')}
      <span class="grow"></span><button type="button" class="ghost" data-cancel>Cancel</button><button type="submit" value="ok">${esc(submitLabel)}</button></div>
  </form>`;
  const form = dlg.querySelector('form');
  const errEl = dlg.querySelector('.dlg-err');
  const values = () => Object.fromEntries(fields.map((f) => [f.name, f.type === 'checkbox' ? form.elements[f.name].checked : form.elements[f.name].value]));
  const run = async (fn) => {
    form.querySelectorAll('button').forEach((b) => { b.disabled = true; });
    try { await fn(); dlg.close(); } catch (err) { errEl.textContent = friendlyError(err); } finally { form.querySelectorAll('button').forEach((b) => { b.disabled = false; }); }
  };
  form.addEventListener('submit', (ev) => { ev.preventDefault(); run(() => onSubmit(values())); });
  dlg.querySelector('[data-cancel]').addEventListener('click', () => dlg.close());
  dlg.querySelectorAll('[data-extra]').forEach((b) => b.addEventListener('click', () => run(() => extra[+b.dataset.extra].onClick(values()))));
  dlg.showModal();
  form.querySelector('input,textarea')?.focus();
}

function currentEstimate() {
  const parts = (location.hash.replace(/^#/, '').split('?')[0]).split('/').filter(Boolean);
  return parts[0] === 'job' ? S.estimates.find((x) => String(x.localId) === parts[1]) : null;
}

function patchEstimate(e, patch) { Object.assign(e, patch); render(); }

const priceBook = () => safeList(['companies', S.companyId, 'price_book'], 'Price Book');

async function saveBilling(e, changes) {
  const current = S.billing[e.localId] || {};
  S.billing[e.localId] = await writer.setBilling(
    e, { closedOut: !!current.closedOut, lockedRates: current.lockedRates || '', ...changes }, current);
}

/** Same as the app: sending saves the rates and the day (the 14 days count from it); won and completed keep them. */
async function changeStatus(e, status) {
  const to = estimateStatus(status);
  const from = estimateStatus(e.status);
  const billing = S.billing[e.localId];
  if (to === 'PROPOSAL_SENT') {
    const flags = oldPriceLines(S.lineItems[e.localId] || [], await priceBook());
    const missing = flags.filter((o) => o.missing);
    const old = flags.filter((o) => !o.missing);
    const list = (os) => os.map((o) => `• ${o.line.itemName}: ${o.why}`).join('\n');
    const parts = [
      missing.length ? `${missing.length === 1 ? '1 item is' : `${missing.length} items are`} missing a price on ${title(e)}:\n\n${list(missing)}` : '',
      old.length ? `${old.length} price${old.length === 1 ? ' needs' : 's need'} a look${missing.length ? '' : ` on ${title(e)}`}:\n\n${
        list(old.slice(0, 5))}${old.length > 5 ? `\n…and ${old.length - 5} more` : ''}\n\nThe phone app can refresh them.` : '',
      'Press Cancel to fix it first, or OK to send anyway.',
    ];
    if (flags.length && !confirm(parts.filter(Boolean).join('\n\n'))) return false;
  }
  const rates = ratesFor(billing, S.settings, e.status);
  if (!billing?.timeAndMaterials) {
    if (to === 'PROPOSAL_SENT') await saveBilling(e, { lockedRates: lockRates(rates, Date.now(), hasOwnRates(billing), Date.now()) });
    else if (to === 'COMPLETED' && (from === 'DRAFT' || !billing?.lockedRates)) {
      await saveBilling(e, { lockedRates: lockRates(rates, sentAtMs(billing), hasOwnRates(billing), Date.now()) });
    }
  }
  const patch = await writer.setStatus(e, status);
  unlockedSent.delete(e.localId);
  patchEstimate(e, patch);
  return true;
}

/** Back in Drafts with today's Price Book prices (and today's rates, which drafts always follow). */
async function restoreStaleQuote(e) {
  const prices = Object.fromEntries((await priceBook()).filter((p) => p.unit_price > 0).map((p) => [p.lowes_item_number, p.unit_price]));
  for (const line of S.lineItems[e.localId] || []) {
    const price = prices[line.matchedSkuCode];
    if (price && price !== line.unitMaterialCost) await writer.setLinePrice(e, line, price);
  }
  patchEstimate(e, await writer.restoreStaleQuote(e));
}

async function guarded(fn, okMsg) {
  try { await fn(); if (okMsg) toast(okMsg); } catch (err) { toast(friendlyError(err), true); }
}

const actions = {
  'edit-details': (e) => openForm({
    title: 'Project details',
    fields: [
      { name: 'projectTitle', label: 'Project title', value: e.projectTitle || '' },
      { name: 'clientName', label: 'Client name', value: e.clientName || '' },
      { name: 'jobAddress', label: 'Job address', value: e.jobAddress || '' },
      { name: 'scopeNotes', label: 'Scope notes', type: 'textarea', rows: 6, value: e.scopeNotes || '' },
    ],
    onSubmit: async (v) => { patchEstimate(e, await writer.saveDetails(e, v)); toast('Project details saved.'); },
  }),
  'unlock-sent': (e) => { unlockedSent.add(e.localId); render(); },
  'lock-sent': (e) => { unlockedSent.delete(e.localId); render(); },
  archive: (e, el) => {
    const archived = el.dataset.value === '1';
    if (archived && !confirm('Archive this estimate? You can restore it any time.')) return;
    const sentAt = sentAtMs(S.billing[e.localId]);
    if (!archived && folderFor(e) === 'Expired' && (!sentAt || expiresMs(e) <= Date.now())) {
      guarded(() => restoreStaleQuote(e), 'Back in Drafts with today\'s prices. Check it and send it again.');
      return;
    }
    guarded(async () => patchEstimate(e, await writer.setArchived(e, archived)), archived ? 'Archived.' : 'Restored.');
  },
  closeout: (e, el) => {
    const closed = el.dataset.value === '1';
    if (closed && !confirm('Close out this estimate? It will be locked on every device until an admin reopens it.')) return;
    guarded(async () => {
      const b = S.billing[e.localId];
      await saveBilling(e, { closedOut: closed, lockedRates: lockRates(ratesFor(b, S.settings, e.status), sentAtMs(b), hasOwnRates(b), Date.now()) });
      render();
    },
      closed ? 'Closed out and locked.' : 'Reopened for editing.');
  },
  'add-item': (e) => itemForm(e, null),
  'edit-item': (e, el) => {
    const item = (S.lineItems[e.localId] || []).find((x) => x._id === el.dataset.id);
    if (item) itemForm(e, item);
  },
  'co-status': (e, el) => {
    const co = S.changeOrders.find((x) => x._id === el.dataset.id);
    const to = el.dataset.to;
    const approve = to === 'approved';
    if (co) guarded(async () => {
      const items = co.items || [];
      if (approve && !items.length) throw new Error('Add priced items in the phone app before approving this one.');
      // Approving locks in the hours clocked onto it so far
      Object.assign(co, await writer.setChangeOrderStatus(co, to, approve ? withClockedLabor(items, changeOrderHours(co, S.labor)) : items));
      render();
    },
      approve ? `${co.co_number} approved — job total updated.` : to === 'declined' ? `${co.co_number} declined. It shows as a no in the phone app.` : `${co.co_number} set back to pending.`);
  },
  'co-edit': (e, el) => {
    const co = S.changeOrders.find((x) => x._id === el.dataset.id);
    if (!co) return;
    openForm({
      title: `Edit ${co.co_number}`,
      intro: 'To change its items or prices, use the phone app.',
      fields: [{ name: 'title', label: 'Title', value: co.title || '' }, { name: 'reason', label: 'Reason / field note', type: 'textarea', value: co.reason_note || '' }],
      onSubmit: async (v) => { Object.assign(co, await writer.saveChangeOrderText(co, v)); render(); toast('Change order saved.'); },
    });
  },
  'inv-pay': (e, el) => {
    const inv = S.invoices.find((x) => x._id === el.dataset.id);
    if (!inv) return;
    const owed = Math.max(0, (inv.total || 0) - (inv.amountPaid || 0));
    openForm({
      title: `Payment on ${inv.invoiceNumber}`,
      intro: `Owed: ${formatMoney(owed)}`,
      fields: [{ name: 'amount', label: 'Amount received ($)', type: 'number', step: '0.01', value: owed.toFixed(2) }],
      submitLabel: 'Save payment',
      onSubmit: async (v) => {
        const amt = Number(v.amount);
        if (!(amt > 0)) throw new Error('Enter an amount greater than $0.');
        Object.assign(inv, await writer.recordPayment(inv, amt)); render(); toast('Payment recorded.');
      },
    });
  },
  'inv-paid': (e, el) => {
    const inv = S.invoices.find((x) => x._id === el.dataset.id);
    if (inv) guarded(async () => { Object.assign(inv, await writer.setInvoicePaid(inv, inv.total || 0)); render(); }, `${inv.invoiceNumber} marked paid.`);
  },
  'inv-unpaid': (e, el) => {
    const inv = S.invoices.find((x) => x._id === el.dataset.id);
    if (inv && confirm(`Mark ${inv.invoiceNumber} as unpaid? Recorded payments on it are cleared.`)) {
      guarded(async () => { Object.assign(inv, await writer.setInvoicePaid(inv, 0)); render(); }, `${inv.invoiceNumber} marked unpaid.`);
    }
  },
};

function itemForm(e, item) {
  const list = S.lineItems[e.localId] || [];
  openForm({
    title: item ? 'Edit line item' : 'Add line item',
    fields: [
      { name: 'itemName', label: 'Item / work description', value: item?.itemName || '' },
      { name: 'matchedSkuCode', label: 'SKU / item number (shown on the estimate)', value: item ? clientItemNumber(item) : '' },
      { name: 'category', label: 'Category', value: item?.category || 'General' },
      { name: 'qty', label: 'Quantity', type: 'number', step: 'any', value: item?.qty ?? 1 },
      { name: 'unit', label: 'Unit', value: item?.unit || 'each' },
      { name: 'wastePct', label: 'Waste %', type: 'number', step: 'any', value: item?.wastePct ?? 0 },
      { name: 'unitMaterialCost', label: 'Material cost per unit ($)', type: 'number', step: '0.01', value: item?.unitMaterialCost ?? 0 },
      { name: 'laborHours', label: 'Labor hours (total for this line)', type: 'number', step: 'any', value: item?.laborHours ?? 0 },
      { name: 'hiddenInClientProposal', label: 'Hide this line on the client proposal (rolled into its category)', type: 'checkbox', value: !!item?.hiddenInClientProposal },
    ],
    extra: item ? [{
      label: 'Delete', danger: true,
      onClick: async () => {
        if (!confirm(`Delete "${item.itemName}"?`)) throw new Error('Not deleted.');
        const estPatch = await writer.deleteLineItem(e, item);
        S.lineItems[e.localId] = list.filter((x) => x._id !== item._id);
        patchEstimate(e, estPatch); toast('Line item deleted.');
      },
    }] : [],
    onSubmit: async (v) => {
      if (!v.itemName.trim()) throw new Error('Enter a description.');
      const typed = v.matchedSkuCode.trim();
      const number = itemNumberToSave(typed, item?.matchedSkuCode, typed ? await priceBook() : []);
      const sortOrder = Math.min(10000, list.reduce((m, x) => Math.max(m, x.sortOrder || 0), 0) + 1);
      const { item: saved, estPatch } = await writer.saveLineItem(e, item, { ...v, matchedSkuCode: number, sortOrder });
      // Hours raised by hand get no cushion on top, same as the app
      const { hoursCushion: cushion } = ratesFor(S.billing[e.localId], S.settings, e.status);
      if (item && cushion && saved.laborHours > (Number(item.laborHours) || 0)) {
        const b = S.billing[e.localId];
        const rates = { ...ratesFor(b, S.settings, e.status), hoursCushion: { ...cushion, handSet: { ...cushion.handSet, [saved.localId]: saved.laborHours } } };
        await saveBilling(e, { lockedRates: lockRates(rates, sentAtMs(b), hasOwnRates(b), Date.now()) });
      }
      S.lineItems[e.localId] = item ? list.map((x) => (x._id === item._id ? saved : x)) : [...list, saved];
      patchEstimate(e, estPatch); toast(item ? 'Line item saved.' : 'Line item added.');
    },
  });
}

$app.addEventListener('click', (ev) => {
  const el = ev.target.closest('[data-action]');
  if (!el || el.tagName === 'SELECT' || !S.isAdmin) return;
  const e = currentEstimate();
  const fn = actions[el.dataset.action];
  if (e && fn) { ev.stopPropagation(); fn(e, el); }
});
function clientForm(client) {
  openForm({
    title: client ? 'Edit client' : 'Add client',
    fields: [
      { name: 'name', label: 'Name', value: client?.name || '' },
      { name: 'companyName', label: 'Company (optional)', value: client?.companyName || '' },
      { name: 'phone', label: 'Phone', type: 'tel', value: client?.phone || '' },
      { name: 'email', label: 'Email', type: 'email', value: client?.email || '' },
      { name: 'address', label: 'Address', value: client?.address || '' },
      { name: 'notes', label: 'Notes', type: 'textarea', value: client?.notes || '' },
    ],
    extra: client ? [{
      label: 'Delete', danger: true,
      onClick: async () => {
        const jobs = clientJobs(client).length;
        if (!confirm(`Delete ${client.name}?${jobs ? ` Their ${jobs} job(s) are kept.` : ''}`)) throw new Error('Not deleted.');
        await writer.deleteClient(client);
        S.clients = S.clients.filter((x) => x._id !== client._id);
        location.hash = '#/clients';
        toast('Client deleted.');
      },
    }] : [],
    onSubmit: async (v) => {
      if (!v.name.trim()) throw new Error('Enter the client\'s name.');
      const linked = client ? S.estimates.filter((e) => e.clientLocalId === client.localId) : [];
      const { client: saved, estPatches } = await writer.saveClient(client, v, linked);
      estPatches.forEach(([est, patch]) => Object.assign(est, patch));
      S.clients = client ? S.clients.map((x) => (x._id === client._id ? saved : x)) : [...S.clients, saved];
      if (!client) location.hash = `#/client/${saved.localId}`; else render();
      toast(client ? 'Client saved.' : 'Client added.');
    },
  });
}

$app.addEventListener('click', (ev) => {
  const el = ev.target.closest('[data-client-action]');
  if (!el || !S.isAdmin) return;
  if (el.dataset.clientAction === 'add') clientForm(null);
  else {
    const id = (location.hash.split('?')[0]).split('/')[2];
    const c = S.clients.find((x) => String(x.localId) === id);
    if (c) clientForm(c);
  }
});

$app.addEventListener('change', (ev) => {
  const el = ev.target.closest('select[data-action="status"]');
  const e = currentEstimate();
  if (!el || !e || !S.isAdmin) return;
  const next = el.value;
  guarded(async () => {
    if (await changeStatus(e, next)) toast(`Status changed to ${STATUS_LABELS[estimateStatus(next)]}.`);
    else render();
  });
});

document.getElementById('signOutBtn').addEventListener('click', () => signOut(auth));
document.getElementById('refreshBtn').addEventListener('click', () => loadAll());
window.addEventListener('hashchange', render);
// Moves the running bars along
setInterval(() => { if (onHoursPage() && !document.hidden) render(); }, 60000);
['online', 'offline'].forEach((name) => window.addEventListener(name, () => { if (onHoursPage()) render(); }));

onAuthStateChanged(auth, (user) => {
  S.user = user;
  if (user) loadAll();
  else { stopLive(); Object.assign(S, { profile: null, companyId: '', company: null, isAdmin: false, loaded: false }); render(); }
});
