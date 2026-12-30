// Estimate, change order and P&L math for the JobSite Quote web app.
// Mirrors the Android app's Kotlin BigDecimal logic (EstimateCalculator, ChangeOrderCalculator,
// ProfitLossCalculator) using exact BigInt decimals so both show the same totals to the penny.

const SCALE = 100000000n; // 8 decimal places
const S = 8;

/** Number -> scaled BigInt (exact decimal of the number's shortest string form). */
export function D(x) {
  if (typeof x === 'bigint') return x;
  const n = Number(x);
  if (!Number.isFinite(n)) return 0n;
  let str = n.toString();
  let exp = 0;
  const eIdx = str.search(/e/i);
  if (eIdx >= 0) {
    exp = parseInt(str.slice(eIdx + 1), 10);
    str = str.slice(0, eIdx);
  }
  const neg = str.startsWith('-');
  if (neg) str = str.slice(1);
  let [intPart, frac = ''] = str.split('.');
  let digits = intPart + frac;
  let pointPos = intPart.length + exp; // digits before the decimal point
  if (pointPos < 0) {
    digits = '0'.repeat(-pointPos) + digits;
    pointPos = 0;
  }
  if (pointPos > digits.length) digits = digits + '0'.repeat(pointPos - digits.length);
  let i = digits.slice(0, pointPos) || '0';
  let f = digits.slice(pointPos);
  let roundUp = false;
  if (f.length > S) {
    roundUp = f.charCodeAt(S) >= 53; // '5'
    f = f.slice(0, S);
  }
  let v = BigInt(i) * SCALE + BigInt((f + '0'.repeat(S)).slice(0, S) || '0');
  if (roundUp) v += 1n;
  return neg ? -v : v;
}

/** Round a scaled value to `places` decimals, HALF_UP (away from zero on .5). */
export function round(v, places) {
  const unit = 10n ** BigInt(S - places);
  if (unit === 1n) return v;
  const neg = v < 0n;
  const a = neg ? -v : v;
  const q = a / unit;
  const r = a % unit;
  const res = (r * 2n >= unit ? q + 1n : q) * unit;
  return neg ? -res : res;
}

/** a × b (scaled), result rounded to 8 places. */
export function mul(a, b) {
  const p = a * b;
  const neg = p < 0n;
  const ap = neg ? -p : p;
  const q = ap / SCALE;
  const r = ap % SCALE;
  const res = r * 2n >= SCALE ? q + 1n : q;
  return neg ? -res : res;
}

/** a ÷ b rounded HALF_UP to `places`. */
export function div(a, b, places) {
  if (b === 0n) return 0n;
  const unit = 10n ** BigInt(S - places);
  // result in units of 10^-places
  const num = a * SCALE / unit; // scaled up so integer division yields 10^-places units
  const neg = (num < 0n) !== (b < 0n);
  const an = num < 0n ? -num : num;
  const ab = b < 0n ? -b : b;
  const q = an / ab;
  const r = an % ab;
  const res = (r * 2n >= ab ? q + 1n : q) * unit;
  return neg ? -res : res;
}

export const toNum = (v) => Number(v) / 1e8;
export const ZERO = 0n;
const HUNDRED = D(100);
const max0 = (v) => (v < 0n ? 0n : v);
const safeNonNeg = (x) => {
  const n = Number(x);
  return Number.isFinite(n) && n > 0 ? n : 0;
};
const clamp = (x, lo, hi, dflt) => {
  const n = Number(x);
  if (!Number.isFinite(n)) return dflt;
  return Math.min(hi, Math.max(lo, n));
};

export function formatMoney(v) {
  const n = typeof v === 'bigint' ? toNum(v) : Number(v) || 0;
  return n.toLocaleString('en-US', { style: 'currency', currency: 'USD' });
}

/** Company workspace doc -> quoting settings (same clamps as the app). */
export function settingsFromCompany(c = {}) {
  return {
    hourlyLaborRate: clamp(c.hourlyLaborRate ?? 85, 0, 10000, 85),
    emergencyRateMultiplier: clamp(c.emergencyRateMultiplier ?? 1, 1, 10, 1),
    materialMarkupPct: clamp(c.materialMarkupPct ?? 15, 0, 500, 15),
    laborMarkupPct: clamp(c.laborMarkupPct ?? 10, 0, 500, 10),
    taxRatePct: clamp(c.taxRatePct ?? 8.25, 0, 50, 8.25),
    taxMaterialsOnly: c.taxMaterialsOnly ?? true,
  };
}

/** Port of PlumbingRate: a line's section decides, and a bathroom or General line counts when its name is plainly plumbing. */
const MIXED_SECTIONS = new Set(['', 'general', 'bath & shower', 'bath', 'bathroom', 'kitchen']);
const PLUMBING = /\b(plumb(er|ers|ing)|toilets?|faucets?|(shower|mixing|shut-?off|supply|diverter) valves?|shut-?offs?|water heaters?|p-?traps?|pex|(supply|water|drain|sewer|waste) (lines?|pipes?)|(shower|tub|sink|floor) drains?|closet flanges?|hose bibbs?|sump pumps?|garbage disposals?)\b/;
const NOT_PLUMBING = /\b(egress|window wells?|well drain|french drains?|footing drains?|gutters?|downspouts?|yard|demo|demolition|tear[- ]?(out|off)|paper holders?|grab bars?|caulk\w*|paint\w*|tiles?|drywall)\b/;
export function isPlumbing(category, itemName) {
  const section = String(category || '').trim().toLowerCase();
  if (section.includes('plumbing') && !section.includes('electrical')) return true;
  const name = String(itemName || '').toLowerCase();
  return MIXED_SECTIONS.has(section) && PLUMBING.test(name) && !NOT_PLUMBING.test(name);
}

/** The six rates that make a total, same text as QuoteRates in the app. */
export const encodeRates = (s) => [
  s.hourlyLaborRate, s.emergencyRateMultiplier, s.materialMarkupPct, s.laborMarkupPct, s.taxRatePct, s.taxMaterialsOnly,
].join('|');

/** What's saved with a quote when it's sent, won or closed out: its rates, the day it was sent, and whether they're its own. */
export const lockRates = (s, sentAtMs, own, nowMs) => `${encodeRates(s)}|${sentAtMs || 0}|${!!own}|${nowMs}${
  s.hoursCushion || s.plumbingLaborRate != null ? `~${s.hoursCushion?.pct ?? 0}~${[
    ...Object.entries(s.hoursCushion?.handSet ?? {}).map(([id, h]) => `${id}:${h}`),
    ...(s.plumbingLaborRate != null ? [`p:${s.plumbingLaborRate}`] : []),
  ].join(',')}` : ''}`;

const lockPart = (billing, i) => {
  const parts = String(billing?.lockedRates || '').split('|');
  return parts.length === 9 ? parts[i] : '';
};
export const sentAtMs = (billing) => Number(lockPart(billing, 6)) || 0;
export const hasOwnRates = (billing) => lockPart(billing, 7) === 'true';

/** Company settings with a quote's own rates once it's sent, won or closed out, so later rate changes don't move its total. */
export function ratesFor(billing, settings, status) {
  const rates = savedRates(billing, settings, status);
  const cushion = billing?.timeAndMaterials ? null : hoursCushion(billing);
  const plumbingLaborRate = savedPlumbingRate(billing);
  return { ...rates, ...(cushion ? { hoursCushion: cushion } : {}), ...(plumbingLaborRate != null ? { plumbingLaborRate } : {}) };
}

/** What this quote charges for an hour of plumbing, "p:92.0" next to the hand-set hours. Null = one rate for everything. */
function savedPlumbingRate(billing) {
  const entry = (lockPart(billing, 8).split('~')[2] || '').split(',').find((p) => p.startsWith('p:'));
  const rate = entry ? Number(entry.slice(2) || NaN) : NaN;
  return Number.isFinite(rate) && rate >= 0 ? rate : null;
}

function savedRates(billing, settings, status) {
  const applies = billing?.closedOut || hasOwnRates(billing)
    || (!billing?.timeAndMaterials && estimateStatus(status) !== 'DRAFT');
  const parts = applies ? String(billing?.lockedRates || '').split('|') : [];
  const nums = parts.slice(0, 5).map((p) => (p.trim() === '' ? NaN : Number(p)));
  if (![6, 9].includes(parts.length) || nums.some((n) => !Number.isFinite(n) || n < 0) || !['true', 'false'].includes(parts[5])) return settings;
  const [hourlyLaborRate, emergencyRateMultiplier, materialMarkupPct, laborMarkupPct, taxRatePct] = nums;
  return {
    ...settings, hourlyLaborRate, emergencyRateMultiplier, materialMarkupPct, laborMarkupPct, taxRatePct,
    taxMaterialsOnly: parts[5] === 'true',
  };
}

/** A quote's hours cushion, "saved at~10~line:hours,line:hours": extra hours on every line but the ones set by hand. Same as HoursCushion in the app. */
export function hoursCushion(billing) {
  const parts = lockPart(billing, 8).split('~');
  const pct = Number(parts[1]);
  if (parts.length !== 3 || parts[1].trim() === '' || !Number.isFinite(pct)) return null;
  const handSet = Object.fromEntries(parts[2].split(',').filter((p) => p && !p.startsWith('p:')).map((p) => p.split(':')).map(([id, h]) => [id, Number(h)]));
  return { pct: Math.min(100, Math.max(0, pct)), handSet };
}

/** The man-hours a line is charged at. */
function chargedHours(item, cushion) {
  const hours = safeNonNeg(item.laborHours);
  if (!cushion || cushion.pct <= 0 || Math.abs((cushion.handSet[item.localId] ?? Infinity) - hours) < 0.005) return hours;
  return toNum(round(mul(D(hours), SCALE + div(D(cushion.pct), HUNDRED, 6)), 2));
}

export function computeBilledQty(rawQty, wastePct) {
  const q = Number(rawQty);
  if (!Number.isFinite(q) || q <= 0) return 0;
  const w = Number(wastePct);
  const safeWaste = Number.isFinite(w) && w > 0 ? w : 0;
  const withWaste = q * (1 + safeWaste / 100);
  const rounded6 = toNum(round(D(withWaste), 6));
  return Math.max(0, Math.ceil(rounded6));
}

/** Port of TaxRules: fees and services, not materials, so no sales tax on them. */
const NON_TAXABLE = [
  /\bpermits?\b/, /\bplan review\b/, /\binspection fees?\b/, /\bengineer(ing|'s)?\b/, /\bdumpsters?\b/,
  /\broll[- ]?offs?\b/, /\blandfill\b/, /\btipping fees?\b/, /\bdisposal fees?\b/,
  /\bexcavator (with|and) (an? )?(operator|laborer)\b/, /\bconcrete cutter\b/,
];
export const isNonTaxable = (name) => NON_TAXABLE.some((r) => r.test(String(name || '').toLowerCase()));

/** Store SKU / item number for the client's copy. Our own CUSTOM-XXXX codes mean nothing in a store, so they stay off. */
export const clientItemNumber = (item) => {
  const id = String(item?.matchedSkuCode || '').trim();
  return /^custom-/i.test(id) ? '' : id;
};

/** Port of EstimateCalculator.calculate. Items use the Firestore line item fields. */
export function calculateEstimate(items, settings) {
  const hourlyRate = round(mul(D(Math.max(0, settings.hourlyLaborRate)), D(settings.emergencyRateMultiplier)), 2);
  const plumbingRate = settings.plumbingLaborRate == null ? null
    : round(mul(D(Math.max(0, settings.plumbingLaborRate)), D(settings.emergencyRateMultiplier)), 2);
  const matPct = D(Math.max(0, settings.materialMarkupPct));
  const labPct = D(Math.max(0, settings.laborMarkupPct));
  const matMult = SCALE + div(matPct, HUNDRED, 6);
  const labMult = SCALE + div(labPct, HUNDRED, 6);
  const taxPct = D(Math.max(0, settings.taxRatePct));

  let materialSub = 0n;
  let laborSub = 0n;
  let totalHours = 0;
  let baseHours = 0;
  let unpriced = 0;
  let lines = items.map((item) => {
    const billedQty = computeBilledQty(item.qty, item.wastePct);
    const unitCost = safeNonNeg(item.unitMaterialCost);
    const hours = chargedHours(item, settings.hoursCushion);
    baseHours += safeNonNeg(item.laborHours);
    if (unitCost <= 0 && billedQty > 0) unpriced += 1;
    const lineMat = round(mul(D(billedQty), D(unitCost)), 2);
    const plumbing = plumbingRate != null && isPlumbing(item.category, item.itemName);
    const lineLab = round(mul(D(hours), plumbing ? plumbingRate : hourlyRate), 2);
    const clientMat = round(mul(lineMat, matMult), 2);
    const clientLab = round(mul(lineLab, labMult), 2);
    materialSub += lineMat;
    laborSub += lineLab;
    totalHours += hours;
    return {
      item,
      billedQty,
      chargedHours: hours,
      isPlumbing: plumbing,
      lineMaterialCost: lineMat,
      lineLaborCost: lineLab,
      lineTotal: lineMat + lineLab,
      clientLineTotal: clientMat + clientLab,
      clientLaborTotal: clientLab,
      clientMaterialTotal: clientMat,
    };
  });
  const materialMarkup = div(mul(materialSub, matPct), HUNDRED, 2);
  const laborMarkup = div(mul(laborSub, labPct), HUNDRED, 2);
  const totalMarkup = materialMarkup + laborMarkup;
  const subtotalBeforeTax = materialSub + laborSub + totalMarkup;
  const noTaxLines = lines.filter((l) => isNonTaxable(l.item.itemName));
  const taxableBase = max0(settings.taxMaterialsOnly
    ? materialSub + materialMarkup - noTaxLines.reduce((a, l) => a + l.clientMaterialTotal, 0n)
    : subtotalBeforeTax - noTaxLines.reduce((a, l) => a + l.clientLineTotal, 0n));
  const taxAmount = div(mul(taxableBase, taxPct), HUNDRED, 2);
  const grandTotal = subtotalBeforeTax + taxAmount;

  // Penny-reconcile client line totals so they add up exactly to the pre-tax subtotal
  if (lines.length) {
    const rawSum = lines.reduce((a, l) => a + l.clientLineTotal, 0n);
    const residual = subtotalBeforeTax - rawSum;
    if (residual !== 0n) {
      let target = 0;
      lines.forEach((l, i) => {
        if (l.clientLineTotal > lines[target].clientLineTotal) target = i;
      });
      lines = lines.map((l, i) => {
        if (i !== target) return l;
        const adjusted = max0(l.clientLineTotal + residual);
        const recMat = adjusted - l.clientLaborTotal;
        return recMat >= 0n
          ? { ...l, clientLineTotal: adjusted, clientMaterialTotal: recMat }
          : { ...l, clientLineTotal: adjusted, clientLaborTotal: adjusted, clientMaterialTotal: 0n };
      });
    }
  }

  // One section per category. Client prices are per section only, one materials lump and one labor lump, hidden items included
  const byCategory = new Map();
  lines.forEach((l) => {
    const cat = (l.item.category || '').trim() || 'General';
    if (!byCategory.has(cat)) byCategory.set(cat, []);
    byCategory.get(cat).push(l);
  });
  const sum = (ls, f) => ls.reduce((a, l) => a + l[f], 0n);
  const sections = [...byCategory].map(([category, ls]) => {
    const visibleLines = ls.filter((l) => !l.item.hiddenInClientProposal);
    return {
      category,
      lines: ls,
      visibleLines,
      hiddenCount: ls.length - visibleLines.length,
      laborHours: ls.reduce((a, l) => a + l.chargedHours, 0),
      materialCost: sum(ls, 'lineMaterialCost'),
      laborCost: sum(ls, 'lineLaborCost'),
      clientMaterialTotal: sum(ls, 'clientMaterialTotal'),
      clientLaborTotal: sum(ls, 'clientLaborTotal'),
      clientTotal: sum(ls, 'clientLineTotal'),
    };
  });

  return {
    lines,
    sections,
    totalLaborHours: totalHours,
    baseLaborHours: baseHours,
    effectiveHourlyRate: hourlyRate,
    plumbingHourlyRate: plumbingRate,
    plumbingHours: lines.reduce((a, l) => a + (l.isPlumbing ? l.chargedHours : 0), 0),
    materialSubtotal: materialSub,
    laborSubtotal: laborSub,
    materialMarkupAmount: materialMarkup,
    laborMarkupAmount: laborMarkup,
    totalMarkup,
    subtotalBeforeTax,
    taxAmount,
    grandTotal,
    unpricedCount: unpriced,
  };
}

const coSeq = (n) => {
  const m = /^CO-(\d+)$/i.exec(String(n || '').trim());
  return m ? parseInt(m[1], 10) : Number.MAX_SAFE_INTEGER;
};
export const isCoApproved = (co) => String(co.status || '').trim().toLowerCase() === 'approved';
/** The office said no. Stays on the job for the record and counts toward nothing. */
export const isCoDeclined = (co) => String(co.status || '').trim().toLowerCase() === 'declined';

/** Port of ChangeOrderCalculator.summarizeJob. */
export function summarizeChangeOrders(baseCalc, changeOrders, settings) {
  const sorted = [...changeOrders].sort((a, b) =>
    coSeq(a.co_number) - coSeq(b.co_number) || (a.created_at_ms || 0) - (b.created_at_ms || 0) || (a.localId || 0) - (b.localId || 0));
  const all = sorted.map((co) => ({ co, approved: isCoApproved(co), declined: isCoDeclined(co), calc: calculateEstimate(co.items || [], { ...settings, hoursCushion: null }) }));
  const approved = all.filter((c) => c.approved);
  const pending = all.filter((c) => !c.approved && !c.declined);
  const sum = (arr, f) => arr.reduce((a, c) => a + f(c), 0n);
  const approvedPreTax = sum(approved, (c) => c.calc.subtotalBeforeTax);
  const approvedGrand = sum(approved, (c) => c.calc.grandTotal);
  return {
    all,
    approved,
    pending,
    originalBidPreTax: baseCalc.subtotalBeforeTax,
    originalBidTotal: baseCalc.grandTotal,
    approvedPreTaxDelta: approvedPreTax,
    approvedMaterialCostDelta: sum(approved, (c) => c.calc.materialSubtotal),
    approvedLaborHoursDelta: approved.reduce((a, c) => a + c.calc.totalLaborHours, 0),
    approvedLaborCostDelta: sum(approved, (c) => c.calc.laborSubtotal),
    approvedGrandTotalDelta: approvedGrand,
    pendingGrandTotal: sum(pending, (c) => c.calc.grandTotal),
    revisedPreTaxTotal: baseCalc.subtotalBeforeTax + approvedPreTax,
    revisedContractTotal: baseCalc.grandTotal + approvedGrand,
  };
}

/** 50% / 25% / 25% payment schedule that adds up to the penny. */
export function paymentSchedule(total) {
  const t = max0(round(total, 2));
  const deposit = round(mul(t, D(0.5)), 2);
  const progress = round(mul(t, D(0.25)), 2);
  return [
    { title: 'Initial Deposit', detail: 'Due upon proposal acceptance to schedule work & order materials', pct: '50%', amount: deposit },
    { title: 'Progress Draw', detail: 'Due at material delivery / project midpoint', pct: '25%', amount: progress },
    { title: 'Final Balance', detail: 'Due upon substantial completion & final walkthrough', pct: '25%', amount: max0(t - deposit - progress) },
  ];
}

// ---------------- Estimate status & folders ----------------

export function estimateStatus(raw) {
  switch (String(raw || '').trim().toLowerCase()) {
    case 'proposal_sent': case 'proposal sent': case 'sent': case 'pending': return 'PROPOSAL_SENT';
    case 'won_in_progress': case 'won / in progress': case 'won': case 'accepted': case 'approved': case 'in_progress': case 'active': return 'WON_IN_PROGRESS';
    case 'completed': case 'complete': case 'finished': return 'COMPLETED';
    case 'denied': case 'declined': case 'rejected': case 'expired': return 'DENIED';
    default: return 'DRAFT';
  }
}

export const STATUS_LABELS = {
  DRAFT: 'Draft', PROPOSAL_SENT: 'Sent', WON_IN_PROGRESS: 'Won / In Progress', COMPLETED: 'Completed', DENIED: 'Denied',
};

export const FOLDERS = ['Drafts', 'Sent', 'Approved', 'Closed', 'Expired', 'Archived'];

export function folderFor(est) {
  const st = estimateStatus(est.status);
  if (est.archived) return st === 'PROPOSAL_SENT' ? 'Expired' : 'Archived';
  return { DRAFT: 'Drafts', PROPOSAL_SENT: 'Sent', WON_IN_PROGRESS: 'Approved', COMPLETED: 'Closed', DENIED: 'Closed' }[st];
}

export const EXPIRY_DAYS = 14;
const DAY_MS = 86400000;

/** When a sent quote goes stale: 14 days from the day it was sent (last change, for quotes sent by older versions). */
export const expiresAtMs = (billing, updatedMs) => (sentAtMs(billing) || updatedMs) + EXPIRY_DAYS * DAY_MS;

/** Days left before a sent quote moves to Expired (null when it can't expire). [expiresMs] from expiresAtMs. */
export function daysUntilExpiry(est, expiresMs, nowMs = Date.now()) {
  if (est.archived || estimateStatus(est.status) !== 'PROPOSAL_SENT') return null;
  const remaining = expiresMs - nowMs;
  if (remaining <= 0) return 0;
  return Math.ceil(remaining / DAY_MS);
}

const normalizeNumber = (raw) => String(raw || '').trim().replace(/^lowe'?s\s*#?\s*/i, '').replace(/^#+/, '').trim()
  .replace(/[/.\s]+/g, '-').replace(/[^A-Za-z0-9_-]/g, '').replace(/^-+|-+$/g, '').slice(0, 80);
const numberKey = (id) => (/^\d+$/.test(id) ? id.replace(/^0+/, '') : id.toUpperCase());

/** Port of PriceBookMatcher.itemNumberToSave: the Price Book's own spelling of a typed number; blank keeps a CUSTOM code. */
export function itemNumberToSave(typed, current, priceBook) {
  const number = normalizeNumber(typed);
  if (!number) return /^CUSTOM-/i.test(current || '') ? current : '';
  const ids = priceBook.map((p) => p.lowes_item_number || '');
  return ids.find((id) => id === number) || ids.find((id) => id && numberKey(id) === numberKey(number)) || number;
}

const LABOR_ANYWHERE = /\b(labor|installation|demo|demolition|removal|tear[- ]?(out|off)|haul(ing)?([- ]?(off|away))?|clean[- ]?up|disposal)\b/i;
const LABOR_FIRST = /^\s*(install|remove|demolish|tear|hang|tape|finish|paint|lay|move|relocate|reframe|frame|repair|patch|prep|protect|clean|sand|set up|reset|replace)\b/i;
const LABOR_UNITS = ['hr', 'hrs', 'hour', 'hours', 'day', 'days'];

/** Port of OldPrices.missing: why a $0 line looks like a forgotten price, or '' when it's priced or plain labor. */
export function missingPrice(line) {
  if (Number(line.unitMaterialCost) > 0) return '';
  if (!(Number(line.laborHours) > 0)) return 'no price';
  const name = String(line.itemName || '');
  const labor = !String(line.matchedSkuCode || '').trim() && !String(line.verificationNote || '').includes('NO PRICE YET.')
    && (LABOR_UNITS.includes(String(line.unit || '').trim().toLowerCase()) || LABOR_ANYWHERE.test(name) || LABOR_FIRST.test(name));
  return labor ? '' : 'labor only, no material price';
}

/** Port of StarterPriceBook.NEVER_CHECKED: a starter item whose price nobody has looked up or typed in. */
const neverChecked = (item) => String(item.sourceNote || '').includes('Came with the app, never checked');

/** Port of OldPrices: lines with a missing price, and lines tied to a Price Book item older than 14 days. */
export function oldPriceLines(lines, priceBook, nowMs = Date.now()) {
  const old = new Map(priceBook
    .filter((p) => p.unit_price > 0 && (nowMs - (p.lastUpdatedMs || 0) > EXPIRY_DAYS * DAY_MS || neverChecked(p)))
    .map((p) => [p.lowes_item_number, p]));
  return lines.flatMap((line) => {
    const cost = Number(line.unitMaterialCost) || 0;
    if (cost <= 0) return missingPrice(line) ? [{ line, why: missingPrice(line), missing: true }] : [];
    const item = old.get(line.matchedSkuCode);
    // A price typed on the line itself isn't the Price Book's, so that item's age doesn't matter
    if (!item || Math.abs(item.unit_price - cost) >= 0.005) return [];
    return [{ line, why: String(item.sourceNote || '').includes('AI price estimate') ? 'AI guess, never looked up'
      : neverChecked(item) ? 'came with the app, never checked'
      : item.lastUpdatedMs > 0 ? `price is ${Math.floor((nowMs - item.lastUpdatedMs) / DAY_MS)} days old` : 'old price' }];
  });
}

// ---------------- Calendar ----------------

/** Local "YYYY-M-D" key for a moment; scheduled job days are saved as UTC midnight, so those use [utc]. */
export function dayKey(ms, utc = false) {
  const d = new Date(ms);
  return utc ? `${d.getUTCFullYear()}-${d.getUTCMonth() + 1}-${d.getUTCDate()}` : `${d.getFullYear()}-${d.getMonth() + 1}-${d.getDate()}`;
}

/**
 * Port of CalendarPlanner.items: job starts, meetings and the day each sent quote goes stale.
 * [expiresMs] gives a quote's last moment. Returns { dayKey: [{ kind, label, est, event, timeMs }] }.
 */
export function calendarItems(estimates, events, expiresMs) {
  const days = {};
  const add = (key, item) => { (days[key] = days[key] || []).push(item); };
  const reminders = {};
  events.filter((ev) => ev.kind === 'job' && ev.estimateLocalId > 0)
    .sort((a, b) => (a.clientUpdatedAtMs || 0) - (b.clientUpdatedAtMs || 0))
    .forEach((ev) => { reminders[ev.estimateLocalId] = ev; });
  estimates.forEach((est) => {
    if (est.scheduled_date != null && !est.archived) {
      add(dayKey(est.scheduled_date, true), { kind: 'job', est, timeMs: reminders[est.localId]?.startMs || 0 });
    }
    if (estimateStatus(est.status) === 'PROPOSAL_SENT') {
      add(dayKey(est.archived && est.archivedAtMs > 0 ? est.archivedAtMs : expiresMs(est)), { kind: 'stale', est, timeMs: 0 });
    }
  });
  events.filter((ev) => ev.kind !== 'job' && ev.startMs > 0)
    .forEach((ev) => add(dayKey(ev.startMs), { kind: 'meeting', event: ev, timeMs: ev.startMs }));
  const minutes = (ms) => { const d = new Date(ms); return ms ? d.getHours() * 60 + d.getMinutes() : -1; };
  Object.values(days).forEach((list) => list.sort((a, b) => minutes(a.timeMs) - minutes(b.timeMs)));
  return days;
}

// ---------------- Labor ----------------

export function laborHours(entry, nowMs = Date.now()) {
  const end = entry.endedAtMs > 0 ? entry.endedAtMs : nowMs;
  const h = (end - (entry.startedAtMs || 0)) / 3600000 - Math.max(0, Number(entry.breakMinutes) || 0) / 60;
  return Math.max(0, Math.min(24, h));
}

const coNumberOf = (note) => (/^CO-\d+\b/i.exec(String(note || '').trim())?.[0] || '').toUpperCase();

/** Port of ChangeOrderClock.hours: finished punches clocked onto this change order. */
export const changeOrderHours = (co, labor) => labor
  .filter((l) => l.estimateLocalId === co.estimateLocalId && l.endedAtMs > 0 && coNumberOf(l.note) === String(co.co_number || '').trim().toUpperCase())
  .reduce((a, l) => a + laborHours(l), 0);

/** Port of ChangeOrderClock.withClockedLabor: clocked hours go on the form; labor typed in by hand is left alone. */
export function withClockedLabor(items, hours) {
  const laborHrs = Math.round(hours * 100) / 100;
  if (laborHrs <= 0) return items;
  if (items.some((i) => i.itemName === 'Clocked labor')) {
    return items.map((i) => (i.itemName === 'Clocked labor' ? { ...i, laborHours: laborHrs } : i));
  }
  if (items.some((i) => Number(i.laborHours) > 0)) return items;
  return [...items, {
    category: 'Labor', itemName: 'Clocked labor', qty: 1, unit: 'job', wastePct: 0, unitMaterialCost: 0, laborHours: laborHrs, lowesItemNumber: '',
  }];
}

// ---------------- P&L ----------------

export function marginPct(profit, revenue) {
  if (revenue <= 0n) return 0;
  return toNum(div(profit * 100n, revenue, 2));
}

export function timeframeStart(filter, nowMs = Date.now()) {
  const d = new Date(nowMs);
  switch (filter) {
    case 'LAST_90_DAYS': return nowMs - 90 * DAY_MS;
    case 'THIS_MONTH': return new Date(d.getFullYear(), d.getMonth(), 1).getTime();
    case 'YEAR_TO_DATE': return new Date(d.getFullYear(), 0, 1).getTime();
    default: return null;
  }
}

/** Port of JobActuals: an open job starts at the budget; a finished one costs what was really spent. */
export function actualCost(finished, budget, spent, anyLogged) {
  if (!anyLogged) return budget;
  return finished || spent > budget ? spent : budget;
}

/**
 * Port of MaterialBalance: the estimate's material money (before markup, approved change orders included) minus each
 * receipt in the order they were logged. A T&M job has nothing to subtract from, so it only adds up.
 */
export function materialBalance(calc, co, receipts, isTimeAndMaterials) {
  const budget = calc.materialSubtotal + co.approvedMaterialCostDelta;
  const markup = calc.materialMarkupAmount + co.approved.reduce((a, c) => a + c.calc.materialMarkupAmount, 0n);
  const hasBudget = !isTimeAndMaterials && budget > 0n;
  let used = 0n;
  const rows = [...receipts]
    .map((r) => ({ receipt: r, at: r.createdAt?.toMillis?.() ?? 0, id: Number(r.localId) || 0 }))
    .sort((a, b) => a.at - b.at || a.id - b.id)
    .map(({ receipt }) => {
      used += round(D(Math.max(0, Number(receipt.totalAmount) || 0)), 2);
      return { receipt, left: hasBudget ? budget - used : null };
    });
  const left = budget - used;
  return { budget, markup, used, left, rows, hasBudget, isOver: hasBudget && left < 0n };
}

/** The day the P&L counts a job: when it was won, or when it was written if it isn't won yet. */
export const pnlDateMs = (j) => {
  const st = estimateStatus(j.est.status);
  return ((st === 'WON_IN_PROGRESS' || st === 'COMPLETED') && j.est.approvedAtMs > 0) ? j.est.approvedAtMs : j.createdMs;
};

/**
 * Port of ProfitLossCalculator.calculate (job rows + totals + monthly series).
 * jobs: [{ est, createdMs, lineItems, receipts, changeOrders, invoices, labor, isTimeAndMaterials, closedOut, rates }]
 */
export function calculatePnl(jobs, settings, { statusFilter = 'ALL', timeframe = 'ALL_TIME', crewCostPerHour = 0, nowMs = Date.now() } = {}) {
  const cutoff = timeframeStart(timeframe, nowMs);
  const crewRate = D(Math.max(0, Number(crewCostPerHour) || 0));
  const matches = jobs.filter((j) => {
    const st = estimateStatus(j.est.status);
    if (statusFilter === 'APPROVED_WON') return st === 'WON_IN_PROGRESS' || st === 'COMPLETED';
    if (statusFilter === 'PENDING') return st === 'DRAFT' || st === 'PROPOSAL_SENT';
    return true;
  });

  const rows = matches.map((j) => {
    const receiptSpend = j.receipts.reduce((a, r) => a + round(D(Math.max(0, Number(r.totalAmount) || 0)), 2), 0n);
    const hours = j.labor.filter((l) => l.endedAtMs > 0).reduce((a, l) => a + laborHours(l, nowMs), 0);
    const laborCost = round(mul(crewRate, D(hours)), 2);
    const calc = calculateEstimate(j.lineItems, j.rates || settings);
    const co = summarizeChangeOrders(calc, j.changeOrders, j.rates || settings);
    if (j.isTimeAndMaterials) {
      const revenue = j.invoices.reduce((a, i) => a + round(D(Math.max(0, i.subtotal || 0)), 2), 0n) + co.approvedPreTaxDelta;
      const invoiced = j.invoices.reduce((a, i) => a + round(D(Math.max(0, i.total || 0)), 2), 0n);
      const collected = j.invoices.reduce((a, i) => a + round(D(Math.max(0, Math.min(i.amountPaid || 0, i.total || 0))), 2), 0n);
      const cost = receiptSpend + laborCost;
      const profit = revenue - cost;
      return {
        job: j, isTimeAndMaterials: true, revenue, jobCost: cost, netProfit: profit, marginPct: marginPct(profit, revenue),
        actualJobCost: cost, actualNetProfit: profit, actualMarginPct: marginPct(profit, revenue),
        receiptSpend, receiptCount: j.receipts.length, invoiced, collected, outstanding: max0(invoiced - collected), clockedHours: hours,
      };
    }
    const revenue = calc.subtotalBeforeTax + co.approvedPreTaxDelta;
    const estMat = calc.materialSubtotal + co.approvedMaterialCostDelta;
    const quotedHours = calc.totalLaborHours + co.approvedLaborHoursDelta;
    // The charge rate has profit in it, so it only stands in until a worker's cost is saved
    const estLab = crewRate > 0n ? round(mul(crewRate, D(quotedHours)), 2) : calc.laborSubtotal + co.approvedLaborCostDelta;
    const cost = estMat + estLab;
    const profit = revenue - cost;
    const finished = !!j.closedOut || estimateStatus(j.est.status) === 'COMPLETED';
    const actualJobCost = actualCost(finished, estMat, receiptSpend, j.receipts.length > 0)
      + actualCost(finished, estLab, laborCost, laborCost > 0n);
    const actualProfit = revenue - actualJobCost;
    return {
      job: j, isTimeAndMaterials: false, revenue, contractTotal: co.revisedContractTotal, jobCost: cost, netProfit: profit,
      marginPct: marginPct(profit, revenue), actualJobCost, actualNetProfit: actualProfit,
      actualMarginPct: marginPct(actualProfit, revenue), estimatedMaterialCost: estMat, receiptSpend, receiptCount: j.receipts.length,
      clockedHours: hours, quotedHours,
    };
  });

  const inRange = cutoff == null ? rows : rows.filter((r) => pnlDateMs(r.job) >= cutoff);
  const sum = (arr, f) => arr.reduce((a, r) => a + f(r), 0n);
  const totalRevenue = sum(inRange, (r) => r.revenue);
  const totalCosts = sum(inRange, (r) => r.jobCost);
  const totalActualCosts = sum(inRange, (r) => r.actualJobCost);
  const tm = inRange.filter((r) => r.isTimeAndMaterials);

  const months = {};
  inRange.forEach((r) => {
    const d = new Date(pnlDateMs(r.job));
    const key = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`;
    months[key] = months[key] || { key, label: d.toLocaleDateString('en-US', { month: 'short', year: '2-digit' }), revenue: 0n, cost: 0n, actualCost: 0n, jobs: 0 };
    months[key].revenue += r.revenue;
    months[key].cost += r.jobCost;
    months[key].actualCost += r.actualJobCost;
    months[key].jobs += 1;
  });

  return {
    rows: inRange,
    totalRevenue,
    totalCosts,
    netProfit: totalRevenue - totalCosts,
    profitMarginPct: marginPct(totalRevenue - totalCosts, totalRevenue),
    totalActualCosts,
    actualNetProfit: totalRevenue - totalActualCosts,
    actualProfitMarginPct: marginPct(totalRevenue - totalActualCosts, totalRevenue),
    monthly: Object.values(months).sort((a, b) => a.key.localeCompare(b.key)),
    tmJobCount: tm.length,
    totalInvoiced: sum(tm, (r) => r.invoiced),
    totalCollected: sum(tm, (r) => r.collected),
    totalOutstanding: sum(tm, (r) => r.outstanding),
    missingCrewCost: crewRate === 0n && inRange.some((r) => r.clockedHours > 0 || r.quotedHours > 0),
  };
}
