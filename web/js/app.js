// JobSite Quote — office web app (phase 1: view everything, print proposals & invoices).
import { initializeApp } from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-app.js';
import {
  getAuth, GoogleAuthProvider, onAuthStateChanged, signInWithPopup, signOut,
} from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-auth.js';
import {
  getFirestore, doc, getDoc, collection, getDocs,
} from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-firestore.js';
import { firebaseConfig, FIRESTORE_DB_ID } from './config.js';
import {
  calculateEstimate, summarizeChangeOrders, paymentSchedule, calculatePnl, settingsFromCompany, folderFor, FOLDERS,
  estimateStatus, STATUS_LABELS, daysUntilExpiry, laborHours, formatMoney, toNum, isCoApproved, EXPIRY_DAYS,
} from './calc.js';

const app = initializeApp(firebaseConfig);
const auth = getAuth(app);
const db = getFirestore(app, FIRESTORE_DB_ID);
const $app = document.getElementById('app');

const S = {
  user: null, profile: null, companyId: '', company: null, settings: settingsFromCompany({}), isAdmin: false,
  members: [], estimates: [], lineItems: {}, receipts: [], changeOrders: [], labor: [], invoices: [],
  billing: {}, crewCostPerHour: 0, loaded: false, loadError: '', warnings: [],
};

// ---------------- helpers ----------------
const esc = (v) => String(v ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const fmtDate = (ms) => (ms ? new Date(ms).toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' }) : '—');
const tsMs = (t) => (t && typeof t.toMillis === 'function' ? t.toMillis() : 0);
const updatedMs = (e) => e.clientUpdatedAtMs || tsMs(e.updatedAt) || tsMs(e.createdAt);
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
  S.loaded = false; S.loadError = ''; S.warnings = [];
  render();
  try {
    const profSnap = await getDoc(doc(db, 'users', S.user.uid));
    S.profile = profSnap.exists() ? profSnap.data() : null;
    S.companyId = S.profile?.companyId || '';
    if (!S.companyId) {
      S.loadError = 'This Google account isn\'t linked to a company yet. Sign in to the JobSite Quote phone app with it first (or join with your company\'s invite code), then come back.';
      S.loaded = true; render(); return;
    }
    S.isAdmin = S.profile.role === 'admin';
    const cid = S.companyId;
    const compSnap = await getDoc(doc(db, 'companies', cid));
    S.company = compSnap.exists() ? compSnap.data() : {};
    S.settings = settingsFromCompany(S.company);

    const [members, estimates, receipts, changeOrders, labor, invoices, billing] = await Promise.all([
      safeList(['companies', cid, 'members'], 'Team'),
      safeList(['companies', cid, 'estimates'], 'Estimates'),
      safeList(['companies', cid, 'receipts'], 'Receipts'),
      safeList(['companies', cid, 'changeOrders'], 'Change orders'),
      safeList(['companies', cid, 'laborEntries'], 'Labor hours'),
      S.isAdmin ? safeList(['companies', cid, 'invoices'], 'Invoices', true) : [],
      S.isAdmin ? safeList(['companies', cid, 'billing'], 'Billing', true) : [],
    ]);
    S.members = members;
    S.estimates = estimates.filter((e) => e.localId >= 1);
    S.receipts = receipts; S.changeOrders = changeOrders; S.labor = labor; S.invoices = invoices;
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
  };
}

function estimateTotals(e) {
  const calc = calculateEstimate(S.lineItems[e.localId] || [], S.settings);
  const co = summarizeChangeOrders(calc, byEst(S.changeOrders)[e.localId] || [], S.settings);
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
    const days = daysUntilExpiry(e, updatedMs(e));
    return `<tr class="click" data-href="#/job/${e.localId}">
      <td><strong>${esc(title(e))}</strong>${flagBadges(e)}<div class="muted small">${esc(e.clientName || '')}${e.jobAddress ? ' · ' + esc(e.jobAddress) : ''}</div></td>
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
    ${folder === 'Expired' ? `<div class="notice small">Sent quotes move here after ${EXPIRY_DAYS} days without an answer. Restore one in the phone app to re-send it.</div>` : ''}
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
  const days = daysUntilExpiry(e, updatedMs(e));
  const hoursByWorker = {};
  job.labor.forEach((l) => { const n = l.workerName || 'Crew'; hoursByWorker[n] = (hoursByWorker[n] || 0) + laborHours(l); });
  const totalHours = Object.values(hoursByWorker).reduce((a, b) => a + b, 0);
  const receiptTotal = job.receipts.reduce((a, r) => a + (Number(r.totalAmount) || 0), 0);
  const admin = S.isAdmin;

  const lineRows = calc.lines.map((l) => `<tr>
      <td>${esc(l.item.itemName || 'Line item')}${l.item.hiddenInClientProposal ? '<span class="badge">hidden on proposal</span>' : ''}
        ${l.item.needsVerification ? `<div class="small" style="color:#b45309">Verify: ${esc(l.item.verificationNote || 'on site')}</div>` : ''}</td>
      <td class="muted">${esc(l.item.category || 'General')}</td>
      <td class="num">${l.billedQty} ${esc(l.item.unit || '')}</td>
      <td class="num">${(Number(l.item.laborHours) || 0).toFixed(2)}</td>
      ${admin ? `<td class="num">${formatMoney(l.lineMaterialCost)}</td><td class="num">${formatMoney(l.lineLaborCost)}</td><td class="num"><strong>${formatMoney(l.clientLineTotal)}</strong></td>` : ''}
    </tr>`).join('');

  const coRows = co.all.map((c) => `<tr><td><strong>${esc(c.co.co_number)}</strong> ${esc(c.co.title || '')}
      <div class="muted small">${esc(c.co.reason_note || '')}</div></td>
      <td>${c.approved ? '<span class="badge b-won">Approved</span>' : '<span class="badge b-sent">Pending</span>'}</td>
      <td class="num">${(c.co.items || []).length} item(s)</td>
      ${admin ? `<td class="num">${formatMoney(c.calc.grandTotal)}</td>` : ''}</tr>`).join('');

  const invRows = job.invoices.sort((a, b) => (b.issuedAtMs || 0) - (a.issuedAtMs || 0)).map((i) => {
    const paid = Math.min(i.amountPaid || 0, i.total || 0);
    return `<tr class="click" data-href="#/job/${e.localId}/invoice/${esc(i._id)}"><td><strong>${esc(i.invoiceNumber)}</strong><div class="muted small">${fmtDate(i.issuedAtMs)}</div></td>
      <td class="num">${formatMoney(i.total)}</td><td class="num">${formatMoney(paid)}</td>
      <td class="num ${i.total - paid > 0.005 ? 'neg' : 'pos'}">${i.total - paid > 0.005 ? formatMoney(i.total - paid) : 'Paid'}</td></tr>`;
  }).join('');

  return `
    <a class="back" href="#/jobs?folder=${encodeURIComponent(folderFor(e))}">← ${folderFor(e)}</a>
    ${warningsHtml()}
    <div class="row" style="margin-bottom:6px">
      <h1 class="grow" style="margin:0;font-size:24px">${esc(title(e))} ${statusBadge(e)}${flagBadges(e)}</h1>
      ${admin ? `<a class="btn" href="#/job/${e.localId}/proposal">Print proposal</a>` : ''}
    </div>
    <div class="muted" style="margin-bottom:16px">${esc(e.clientName || 'No client')}${e.jobAddress ? ' · ' + esc(e.jobAddress) : ''}
      · Updated ${fmtDate(updatedMs(e))}${e.updatedByName ? ' by ' + esc(e.updatedByName) : ''}${days != null ? ` · <strong>${days} day${days === 1 ? '' : 's'} until it expires</strong>` : ''}</div>
    <div class="grid2">
      <div>
        ${e.scopeNotes ? `<div class="card"><h2>Scope notes</h2><div class="pre">${esc(e.scopeNotes)}</div></div>` : ''}
        <div class="card"><h2>Line items (${calc.lines.length})</h2>
          ${calc.lines.length ? `<table><thead><tr><th>Item</th><th>Category</th><th class="num">Qty</th><th class="num">Labor hrs</th>
            ${admin ? '<th class="num">Material</th><th class="num">Labor</th><th class="num">Client price</th>' : ''}</tr></thead><tbody>${lineRows}</tbody></table>`
            : '<div class="muted">No line items yet.</div>'}
        </div>
        ${co.all.length ? `<div class="card"><h2>Change orders</h2><table><thead><tr><th>Change order</th><th>Status</th><th class="num">Items</th>${admin ? '<th class="num">Total</th>' : ''}</tr></thead><tbody>${coRows}</tbody></table></div>` : ''}
        <div class="card"><h2>Receipts (${job.receipts.length})</h2>
          ${job.receipts.length ? `<table><thead><tr><th>Vendor</th><th>Date</th><th>Items</th><th class="num">Total</th></tr></thead><tbody>
            ${job.receipts.map((r) => `<tr><td>${esc(r.vendorName || 'Receipt')}<div class="muted small">${esc(r.loggedByName || '')}</div></td><td>${esc(r.receiptDate || '')}</td>
              <td class="small pre">${esc(r.itemsSummary || r.notes || '')}</td><td class="num">${formatMoney(r.totalAmount)}</td></tr>`).join('')}
            <tr><td colspan="3"><strong>Total spent</strong></td><td class="num"><strong>${formatMoney(receiptTotal)}</strong></td></tr></tbody></table>`
            : '<div class="muted">No receipts logged on this job.</div>'}
        </div>
      </div>
      <div>
        ${admin ? `<div class="card"><h2>Totals</h2><table class="totals">
          <tr><td>Materials</td><td class="num">${formatMoney(calc.materialSubtotal)}</td></tr>
          <tr><td>Labor (${calc.totalLaborHours.toFixed(2)} h @ ${formatMoney(calc.effectiveHourlyRate)})</td><td class="num">${formatMoney(calc.laborSubtotal)}</td></tr>
          <tr><td>Markup</td><td class="num">${formatMoney(calc.totalMarkup)}</td></tr>
          <tr><td>Tax</td><td class="num">${formatMoney(calc.taxAmount)}</td></tr>
          <tr class="grand"><td>${co.approved.length ? 'Original total' : 'Total'}</td><td class="num">${formatMoney(calc.grandTotal)}</td></tr>
          ${co.approved.length ? `<tr><td>+ ${co.approved.length} approved change order(s)</td><td class="num">${formatMoney(co.approvedGrandTotalDelta)}</td></tr>
            <tr class="grand"><td>Revised total</td><td class="num">${formatMoney(co.revisedContractTotal)}</td></tr>` : ''}
          ${calc.unpricedCount ? `<tr><td colspan="2" class="small neg">${calc.unpricedCount} item(s) have no price yet</td></tr>` : ''}
        </table></div>` : ''}
        <div class="card"><h2>Hours on site</h2>
          ${totalHours ? `<table>${Object.entries(hoursByWorker).map(([n, h]) => `<tr><td>${esc(n)}</td><td class="num">${h.toFixed(2)} h</td></tr>`).join('')}
            <tr><td><strong>Total</strong></td><td class="num"><strong>${totalHours.toFixed(2)} h</strong></td></tr></table>
            <div class="muted small">Estimated: ${calc.totalLaborHours.toFixed(2)} h</div>` : '<div class="muted">No time clocked yet.</div>'}
        </div>
        ${admin ? `<div class="card"><h2>Invoices</h2>
          ${job.invoices.length ? `<table><thead><tr><th>Invoice</th><th class="num">Total</th><th class="num">Paid</th><th class="num">Owed</th></tr></thead><tbody>${invRows}</tbody></table>
            <div class="muted small">Tap an invoice to print it.</div>` : '<div class="muted small">No saved invoices. Make T&amp;M invoices on the Invoice tab in the phone app.</div>'}
        </div>` : ''}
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
  const e = S.estimates.find((x) => String(x.localId) === String(id));
  if (!e || !S.isAdmin) return '<div class="card center muted">Not available.</div>';
  const { calc, co } = estimateTotals(e);
  const total = co.approved.length ? co.revisedContractTotal : calc.grandTotal;
  const rows = calc.clientRows.map((r) => (r.type === 'item'
    ? `<tr><td>${esc(r.line.item.itemName)}<div class="muted small">${esc(r.line.item.category || '')}</div></td><td class="num">${r.line.billedQty} ${esc(r.line.item.unit || '')}</td><td class="num">${formatMoney(r.line.clientLineTotal)}</td></tr>`
    : `<tr><td>${esc(r.group.category)} <span class="muted small">(${r.group.itemCount} items)</span></td><td></td><td class="num">${formatMoney(r.group.clientGroupTotal)}</td></tr>`)).join('');
  const coRows = co.approved.map((c) => `<tr><td>${esc(c.co.co_number)} — ${esc(c.co.title || 'Change order')}</td><td></td><td class="num">${formatMoney(c.calc.grandTotal)}</td></tr>`).join('');
  return `
    <div class="row no-print" style="margin-bottom:12px"><a class="back grow" href="#/job/${e.localId}">← Back to job</a>
      <button onclick="window.print()">Print / Save as PDF</button></div>
    <div class="doc">
      <div class="doc-head">${companyHeader()}<div><div class="big">PROPOSAL</div><div class="small" style="text-align:right">${fmtDate(Date.now())}</div></div></div>
      <div class="row" style="align-items:flex-start;margin-bottom:18px">
        <div class="grow"><div class="muted small">PREPARED FOR</div><strong>${esc(e.clientName || 'Client')}</strong><div>${esc(e.jobAddress || '')}</div></div>
        <div class="grow"><div class="muted small">PROJECT</div><strong>${esc(e.projectTitle || 'Project')}</strong></div>
      </div>
      ${e.proposalScopeNarrative || e.scopeNotes ? `<h3>Scope of work</h3><div class="pre">${esc(e.proposalScopeNarrative || e.scopeNotes)}</div>` : ''}
      <h3>Pricing</h3>
      <table><thead><tr><th>Description</th><th class="num">Qty</th><th class="num">Price</th></tr></thead><tbody>${rows}
        <tr><td colspan="2">Sales tax</td><td class="num">${formatMoney(calc.taxAmount)}</td></tr>
        ${coRows ? `<tr><td colspan="3"><strong>Approved change orders</strong></td></tr>${coRows}` : ''}
        <tr><td colspan="2"><strong>Total</strong></td><td class="num"><strong>${formatMoney(total)}</strong></td></tr></tbody></table>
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
  const statusFilter = params.get('status') || 'ALL';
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
    <div class="kpis">
      <div class="kpi"><div class="label">Revenue (pre-tax)</div><div class="value">${formatMoney(pnl.totalRevenue)}</div></div>
      <div class="kpi"><div class="label">Costs (actual)</div><div class="value">${formatMoney(pnl.totalActualCosts)}</div><div class="small muted">Quoted ${formatMoney(pnl.totalCosts)}</div></div>
      <div class="kpi"><div class="label">Net profit</div><div class="value ${cls(pnl.actualNetProfit)}">${formatMoney(pnl.actualNetProfit)}</div></div>
      <div class="kpi"><div class="label">Margin</div><div class="value">${pnl.actualProfitMarginPct.toFixed(1)}%</div><div class="small muted">Quoted ${pnl.profitMarginPct.toFixed(1)}%</div></div>
    </div>
    ${pnl.tmJobCount ? `<div class="card"><h2>Time &amp; Materials billing (${pnl.tmJobCount} job${pnl.tmJobCount === 1 ? '' : 's'})</h2>
      <div class="kpis" style="margin:0"><div class="kpi"><div class="label">Invoiced</div><div class="value">${formatMoney(pnl.totalInvoiced)}</div></div>
      <div class="kpi"><div class="label">Collected</div><div class="value">${formatMoney(pnl.totalCollected)}</div></div>
      <div class="kpi"><div class="label">Owed</div><div class="value ${pnl.totalOutstanding > 0n ? 'neg' : ''}">${formatMoney(pnl.totalOutstanding)}</div></div></div>
      ${pnl.missingCrewCost ? '<div class="small neg" style="margin-top:8px">Set your crew cost per hour on a job\'s Invoice tab in the phone app — until then T&amp;M labor counts as $0.</div>' : ''}</div>` : ''}
    <div class="card"><h2>By month</h2>${barChart(pnl.monthly)}</div>
    <div class="card" style="padding:4px 8px"><table><thead><tr><th>Job</th><th>Status</th><th class="num">Revenue</th><th class="num">Cost</th><th class="num">Profit</th><th class="num">Margin</th></tr></thead>
      <tbody>${rows || '<tr><td colspan="6" class="center muted">No jobs match these filters.</td></tr>'}</tbody></table>
      <div class="small muted" style="padding:8px 10px">Costs use logged receipts where a job has them. T&amp;M jobs count invoiced amounts, receipts and clocked hours × crew cost.</div></div>`;
}

function warningsHtml() {
  return S.warnings.length ? `<div class="error small" style="margin-bottom:14px">Some data couldn't load:<br>${S.warnings.map(esc).join('<br>')}</div>` : '';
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
  if (S.loadError) { $app.innerHTML = `<div class="error" style="max-width:640px;margin:40px auto">${esc(S.loadError)}</div>`; return; }

  const [path, query = ''] = (location.hash.replace(/^#/, '') || '/jobs').split('?');
  const params = new URLSearchParams(query);
  const parts = path.split('/').filter(Boolean);
  document.querySelectorAll('[data-nav]').forEach((a) => a.classList.toggle('active', a.dataset.nav === (parts[0] === 'pnl' ? 'pnl' : 'jobs')));
  let html;
  if (parts[0] === 'pnl') html = renderPnl(params);
  else if (parts[0] === 'job' && parts[2] === 'proposal') html = renderProposal(parts[1]);
  else if (parts[0] === 'job' && parts[2] === 'invoice') html = renderInvoice(parts[1], parts[3]);
  else if (parts[0] === 'job') html = renderJob(parts[1]);
  else html = renderJobs(params);
  $app.innerHTML = html;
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
  $app.querySelectorAll('[data-href]').forEach((el) => el.addEventListener('click', () => { location.hash = el.dataset.href; }));
  $app.querySelectorAll('[data-folder]').forEach((el) => el.addEventListener('click', () => setQuery({ folder: el.dataset.folder })));
  $app.querySelectorAll('[data-filter]').forEach((el) => el.addEventListener('change', () => setQuery({ [el.dataset.filter]: el.value })));
  const search = document.getElementById('jobSearch');
  if (search) {
    let t;
    search.addEventListener('input', () => { clearTimeout(t); t = setTimeout(() => setQuery({ q: search.value.trim() }), 300); });
    if (search.value) { search.focus(); search.setSelectionRange(search.value.length, search.value.length); }
  }
}

document.getElementById('signOutBtn').addEventListener('click', () => signOut(auth));
document.getElementById('refreshBtn').addEventListener('click', () => loadAll());
window.addEventListener('hashchange', render);

onAuthStateChanged(auth, (user) => {
  S.user = user;
  if (user) loadAll();
  else { Object.assign(S, { profile: null, companyId: '', company: null, isAdmin: false, loaded: false }); render(); }
});
