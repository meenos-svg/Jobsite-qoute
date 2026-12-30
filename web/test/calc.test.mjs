// Run with: node --test web/test
import test from 'node:test';
import assert from 'node:assert/strict';
import {
  D, toNum, computeBilledQty, calculateEstimate, isPlumbing, summarizeChangeOrders, paymentSchedule,
  folderFor, daysUntilExpiry, calculatePnl, settingsFromCompany,
  expiresAtMs, lockRates, ratesFor, actualCost, calendarItems, dayKey, oldPriceLines, withClockedLabor, changeOrderHours, clientItemNumber, missingPrice, itemNumberToSave, materialBalance,
} from '../js/calc.js';

const money = (v) => toNum(v).toFixed(2);

test('waste rounding matches the app', () => {
  assert.equal(computeBilledQty(10, 10), 11);
  assert.equal(computeBilledQty(12, 10), 14);
  assert.equal(computeBilledQty(2, 0), 2);
  assert.equal(computeBilledQty(0, 10), 0);
});

test('estimate totals match EstimateCalculatorTest', () => {
  const items = [
    { category: 'Framing', itemName: '2x4x8 Stud', qty: 12, wastePct: 10, unitMaterialCost: 4, laborHours: 2 },
    { category: 'Fasteners', itemName: 'Nails', qty: 1, wastePct: 0, unitMaterialCost: 50, laborHours: 0 },
  ];
  const r = calculateEstimate(items, { hourlyLaborRate: 100, emergencyRateMultiplier: 1, materialMarkupPct: 10, laborMarkupPct: 20, taxRatePct: 10, taxMaterialsOnly: true });
  assert.equal(money(r.materialSubtotal), '106.00');
  assert.equal(money(r.laborSubtotal), '200.00');
  assert.equal(money(r.materialMarkupAmount), '10.60');
  assert.equal(money(r.laborMarkupAmount), '40.00');
  assert.equal(money(r.subtotalBeforeTax), '356.60');
  assert.equal(money(r.taxAmount), '11.66');
  assert.equal(money(r.grandTotal), '368.26');
  // client rows add up exactly to the pre-tax subtotal
  const clientSum = r.lines.reduce((a, l) => a + l.clientLineTotal, 0n);
  assert.equal(clientSum, r.subtotalBeforeTax);
});

test('sections lump labor and add up to the subtotal, hidden items included', () => {
  const items = [
    { category: 'Framing', itemName: '2x4x8 Stud', qty: 12, wastePct: 10, unitMaterialCost: 4, laborHours: 2, matchedSkuCode: '00006014' },
    { category: 'Framing', itemName: 'Nails', qty: 1, wastePct: 0, unitMaterialCost: 50, laborHours: 1, hiddenInClientProposal: true },
    { category: ' ', itemName: 'Cleanup', qty: 1, wastePct: 0, unitMaterialCost: 0, laborHours: 3 },
  ];
  const r = calculateEstimate(items, { hourlyLaborRate: 100, emergencyRateMultiplier: 1, materialMarkupPct: 10, laborMarkupPct: 20, taxRatePct: 10, taxMaterialsOnly: true });
  assert.deepEqual(r.sections.map((s) => s.category), ['Framing', 'General']);
  const [framing, general] = r.sections;
  assert.equal(framing.laborHours, 3);
  assert.equal(money(framing.clientLaborTotal), '360.00');
  assert.equal(framing.visibleLines.length, 1);
  assert.equal(framing.hiddenCount, 1);
  assert.equal(money(framing.clientMaterialTotal), '116.60');
  assert.equal(money(general.clientTotal), '360.00');
  r.sections.forEach((s) => assert.equal(s.clientMaterialTotal + s.clientLaborTotal, s.clientTotal));
  assert.equal(framing.clientTotal + general.clientTotal, r.subtotalBeforeTax);
});

test('client item number skips our own codes', () => {
  assert.equal(clientItemNumber({ matchedSkuCode: ' 00006014 ' }), '00006014');
  assert.equal(clientItemNumber({ matchedSkuCode: 'CUSTOM-4F2A' }), '');
  assert.equal(clientItemNumber({}), '');
});

test('emergency multiplier', () => {
  const r = calculateEstimate([{ qty: 1, wastePct: 0, unitMaterialCost: 100, laborHours: 2 }],
    { hourlyLaborRate: 100, emergencyRateMultiplier: 1.5, materialMarkupPct: 10, laborMarkupPct: 0, taxRatePct: 10, taxMaterialsOnly: true });
  assert.equal(money(r.effectiveHourlyRate), '150.00');
  assert.equal(money(r.laborSubtotal), '300.00');
  assert.equal(money(r.taxAmount), '11.00');
  assert.equal(money(r.grandTotal), '421.00');
});

test('decimal parsing and rounding', () => {
  assert.equal(D(0.1) + D(0.2), D(0.3));
  assert.equal(D(1e-9), 0n);
  assert.equal(D(-2.5), -250000000n);
});

test('change orders and payment schedule', () => {
  const s = settingsFromCompany({ hourlyLaborRate: 100, materialMarkupPct: 0, laborMarkupPct: 0, taxRatePct: 0 });
  const base = calculateEstimate([{ qty: 1, unitMaterialCost: 1000, laborHours: 0 }], s);
  const co = summarizeChangeOrders(base, [
    { co_number: 'CO-1', status: 'approved', items: [{ qty: 1, unitMaterialCost: 200, laborHours: 1 }] },
    { co_number: 'CO-2', status: 'pending_approval', items: [{ qty: 1, unitMaterialCost: 50 }] },
    { co_number: 'CO-3', status: 'declined', items: [{ qty: 1, unitMaterialCost: 900 }] },
  ], s);
  assert.equal(money(co.revisedContractTotal), '1300.00');
  assert.equal(money(co.pendingGrandTotal), '50.00');
  const sched = paymentSchedule(D(1234.57));
  assert.deepEqual(sched.map((p) => money(p.amount)), ['617.29', '308.64', '308.64']);
});

test('folders and expiry', () => {
  assert.equal(folderFor({ status: 'draft' }), 'Drafts');
  assert.equal(folderFor({ status: 'proposal_sent', archived: true }), 'Expired');
  assert.equal(folderFor({ status: 'denied', archived: true }), 'Archived');
  assert.equal(folderFor({ status: 'completed' }), 'Closed');
  const now = 1_800_000_000_000;
  const sentAt = now - 13 * 86400000;
  assert.equal(daysUntilExpiry({ status: 'proposal_sent' }, expiresAtMs({ lockedRates: lockRates(settingsFromCompany({}), sentAt, false, now) }, now), now), 1);
  assert.equal(expiresAtMs(undefined, sentAt), now + 86400000); // sent by an older version: counts from the last change
  assert.equal(daysUntilExpiry({ status: 'draft' }, now - 60 * 86400000, now), null);
});

test('P&L: T&M job uses invoices, receipts and clocked hours', () => {
  const start = 1_700_000_000_000;
  const pnl = calculatePnl([{
    est: { status: 'won_in_progress' }, createdMs: start, lineItems: [], changeOrders: [], isTimeAndMaterials: true,
    receipts: [{ totalAmount: 200 }],
    invoices: [{ subtotal: 1000, total: 1060, amountPaid: 500 }],
    labor: [{ startedAtMs: start, endedAtMs: start + 5 * 3600000 }],
  }], settingsFromCompany({}), { crewCostPerHour: 40 });
  assert.equal(money(pnl.totalRevenue), '1000.00');
  assert.equal(money(pnl.totalActualCosts), '400.00');
  assert.equal(money(pnl.totalCollected), '500.00');
  assert.equal(money(pnl.totalOutstanding), '560.00');
});

test('P&L: quoted labor counts at what a worker costs, not the charge rate', () => {
  const job = {
    est: { status: 'won_in_progress' }, createdMs: 1_700_000_000_000, changeOrders: [], receipts: [], invoices: [], labor: [],
    lineItems: [{ qty: 1, wastePct: 0, unitMaterialCost: 1000, laborHours: 40 }],
  };
  const settings = settingsFromCompany({ hourlyLaborRate: 75, laborMarkupPct: 0, materialMarkupPct: 15 });
  const pnl = calculatePnl([job], settings, { crewCostPerHour: 55 });
  assert.equal(money(pnl.netProfit), '950.00');
  assert.equal(pnl.profitMarginPct, 22.89);
  assert.equal(pnl.missingCrewCost, false);
  assert.equal(calculatePnl([job], settings).missingCrewCost, true);
});

test('labor hours take out lunch', async () => {
  const { laborHours } = await import('../js/calc.js');
  const start = 1_700_000_000_000;
  assert.equal(laborHours({ startedAtMs: start, endedAtMs: start + 8 * 3600000, breakMinutes: 30 }), 7.5);
  assert.equal(laborHours({ startedAtMs: start, endedAtMs: start + 2 * 3600000 }), 2);
});

test('a closed-out quote keeps the rates it was closed with', async () => {
  const { encodeRates } = await import('../js/calc.js');
  const then = settingsFromCompany({ hourlyLaborRate: 100, taxRatePct: 6, taxMaterialsOnly: false });
  const now = settingsFromCompany({ hourlyLaborRate: 120, taxRatePct: 8 });
  const billing = { closedOut: true, lockedRates: encodeRates(then) };
  assert.deepEqual(ratesFor(billing, now), then);
  assert.deepEqual(ratesFor({ closedOut: true, lockedRates: '100.0|1.0|15.0|10.0|6.0|false' }, now), then); // written by the phone
  assert.deepEqual(ratesFor({ ...billing, closedOut: false }, now), now);
  assert.deepEqual(ratesFor({ closedOut: true }, now), now);
  assert.deepEqual(ratesFor(undefined, now), now);
});

test('no sales tax on permits and dumpsters, same as TaxRulesTest', () => {
  const s = settingsFromCompany({ hourlyLaborRate: 100, materialMarkupPct: 0, laborMarkupPct: 0, taxRatePct: 6 });
  const items = [
    { itemName: '2x8x12 PT lumber', qty: 1, unitMaterialCost: 1000 },
    { itemName: 'Building permit and inspection fees', qty: 1, unitMaterialCost: 600 },
    { itemName: 'Roll-off dumpster 15-yard', qty: 1, unitMaterialCost: 533.5 },
    { itemName: 'Excavator with operator and laborer (egress dig and backfill)', qty: 2, unitMaterialCost: 1500 },
  ];
  assert.equal(money(calculateEstimate(items, s).taxAmount), '60.00');
  assert.equal(money(calculateEstimate(items, { ...s, taxMaterialsOnly: false }).taxAmount), '60.00');
});

test('a sent quote keeps the rates and day it was sent; a draft follows the company unless it has its own', () => {
  const then = settingsFromCompany({ hourlyLaborRate: 100 });
  const now = settingsFromCompany({ hourlyLaborRate: 120 });
  const sent = { lockedRates: lockRates(then, 5000, false, 6000) };
  assert.equal(sent.lockedRates, '100|1|15|10|8.25|true|5000|false|6000'); // same text as QuoteRates.lock
  assert.deepEqual(ratesFor(sent, now, 'proposal_sent'), then);
  assert.deepEqual(ratesFor(sent, now, 'won_in_progress'), then);
  assert.deepEqual(ratesFor(sent, now, 'draft'), now);
  assert.deepEqual(ratesFor({ lockedRates: lockRates(then, 0, true, 6000) }, now, 'draft'), then);
  assert.deepEqual(ratesFor({ ...sent, timeAndMaterials: true }, now, 'won_in_progress'), now);
});

test('open jobs start at the budget, finished ones cost what was spent', () => {
  assert.equal(actualCost(false, 100n, 40n, true), 100n);
  assert.equal(actualCost(false, 100n, 140n, true), 140n);
  assert.equal(actualCost(true, 100n, 40n, true), 40n);
  assert.equal(actualCost(true, 100n, 0n, false), 100n);
});

test('P&L counts a job in the month it was won', () => {
  const nov = new Date(2026, 10, 20).getTime(), dec = new Date(2026, 11, 3).getTime();
  const job = (est) => ({ est, createdMs: nov, lineItems: [], receipts: [], changeOrders: [], invoices: [], labor: [] });
  const pnl = calculatePnl([job({ status: 'won_in_progress', approvedAtMs: dec }), job({ status: 'draft', approvedAtMs: dec })], settingsFromCompany({}));
  assert.deepEqual(pnl.monthly.map((m) => [m.key, m.jobs]), [['2026-11', 1], ['2026-12', 1]]);
});

test('calendar shows job starts, meetings and stale quotes on their days', () => {
  const stale = new Date(2026, 11, 20, 9).getTime();
  const days = calendarItems(
    [{ localId: 1, status: 'won_in_progress', scheduled_date: Date.UTC(2026, 11, 22) }, { localId: 2, status: 'proposal_sent' },
      { localId: 3, status: 'won_in_progress', scheduled_date: Date.UTC(2026, 11, 22), archived: true }],
    [{ kind: 'meeting', title: 'Walkthrough', startMs: stale }, { kind: 'job', estimateLocalId: 1, startMs: stale }],
    () => stale,
  );
  assert.deepEqual(days['2026-12-22'].map((i) => i.kind), ['job']);
  assert.deepEqual(days[dayKey(stale)].map((i) => i.kind), ['stale', 'meeting']);
});

test('old and missing prices are found; labor-only lines are fine', () => {
  const now = 1_800_000_000_000;
  const book = [{ lowes_item_number: 'A', unit_price: 5, lastUpdatedMs: now - 15 * 86400000 }, { lowes_item_number: 'B', unit_price: 5, lastUpdatedMs: now }];
  const lines = [{ id: 1, unitMaterialCost: 5, matchedSkuCode: 'A' }, { id: 2, unitMaterialCost: 5, matchedSkuCode: 'B' },
    { id: 3, itemName: 'Labor: painting', unitMaterialCost: 0, laborHours: 2 }, { id: 4, unitMaterialCost: 0, laborHours: 0 }];
  assert.deepEqual(oldPriceLines(lines, book, now).map((o) => o.line.id), [1, 4]);
  // A starter item nobody checked is flagged however new its date is
  const starter = [{ lowes_item_number: 'B', unit_price: 5, lastUpdatedMs: now, sourceNote: 'Came with the app, never checked' }];
  assert.equal(oldPriceLines(lines, starter, now).find((o) => o.line.id === 2).why, 'came with the app, never checked');
});

test('a typed item number is saved the way the Price Book writes it', () => {
  const book = [{ lowes_item_number: '00142891' }];
  assert.equal(itemNumberToSave(" Lowe's #142891 ", '00006014', book), '00142891');
  assert.equal(itemNumberToSave('5550123', '00006014', book), '5550123');
  assert.equal(itemNumberToSave('', '00006014', book), '');
  assert.equal(itemNumberToSave('', 'CUSTOM-4F2A', book), 'CUSTOM-4F2A');
});

test('a forgotten $ is caught even when the line has labor', () => {
  const why = (itemName, x = {}) => missingPrice({ itemName, unit: 'each', unitMaterialCost: 0, laborHours: 4, ...x });
  assert.equal(why('32x80 Steel Entry Door'), 'labor only, no material price');
  assert.equal(why('32x80 Steel Entry Door', { laborHours: 0 }), 'no price');
  assert.equal(why('32x80 Steel Entry Door', { unitMaterialCost: 279 }), '');
  assert.equal(why('Labor: hang doors and set windows'), '');
  assert.equal(why('Tape and finish'), '');
  assert.equal(why('Selective Bathroom Demolition & Debris Haul-Off'), '');
  assert.equal(why('Crew', { unit: 'hours' }), '');
  // An item number or the walk-through's own note says it has something to buy, whatever the name says
  assert.equal(why('Paint, 5 gal', { matchedSkuCode: '00012345' }), 'labor only, no material price');
  assert.equal(why('Replace smoke detector', { verificationNote: 'From the walk-through. NO PRICE YET.' }), 'labor only, no material price');
});

test('hours clocked onto a change order fill in its labor', () => {
  const start = 1_700_000_000_000;
  const punch = (note) => ({ estimateLocalId: 7, note, startedAtMs: start, endedAtMs: start + 2 * 3600000 });
  const hours = changeOrderHours({ estimateLocalId: 7, co_number: 'CO-1' }, [punch('CO-1 · Outlet — moved it'), punch('CO-12 · Fence'), punch('Framing')]);
  assert.equal(hours, 2);
  assert.equal(withClockedLabor([], hours)[0].laborHours, 2);
  assert.deepEqual(withClockedLabor([{ itemName: 'Labor', laborHours: 3 }], hours), [{ itemName: 'Labor', laborHours: 3 }]);
});

test('hours cushion matches HoursCushionTest', () => {
  const company = settingsFromCompany({ hourlyLaborRate: 75, laborMarkupPct: 0, materialMarkupPct: 0, taxRatePct: 0 });
  const items = [{ localId: 1, category: 'Framing', qty: 1, unitMaterialCost: 0, laborHours: 60 }, { localId: 2, category: 'Framing', qty: 1, unitMaterialCost: 0, laborHours: 40 }];
  const billing = (end, extra = {}) => ({ lockedRates: `99|1|0|0|0|true|0|false|${end}`, ...extra });
  const plain = calculateEstimate(items, ratesFor(billing('5~10.0~'), company, 'draft'));
  assert.equal(plain.totalLaborHours, 110);
  assert.equal(plain.baseLaborHours, 100);
  assert.equal(money(plain.grandTotal), '8250.00'); // a draft still follows the company's rate
  const byHand = ratesFor(billing('5~10.0~2:40.0'), company, 'draft');
  assert.equal(calculateEstimate(items, byHand).totalLaborHours, 106);
  assert.equal(calculateEstimate(items, ratesFor(billing('5~10.0~', { timeAndMaterials: true }), company, 'draft')).totalLaborHours, 100);
  assert.equal(calculateEstimate(items, ratesFor(billing('5'), company, 'draft')).totalLaborHours, 100);
  // Sending from the office keeps the cushion and the hours set by hand
  const sent = { lockedRates: lockRates(byHand, 7, false, 8) };
  assert.equal(calculateEstimate(items, ratesFor(sent, company, 'proposal_sent')).totalLaborHours, 106);
  const co = summarizeChangeOrders(plain, [{ status: 'approved', items: [{ qty: 1, laborHours: 10 }] }], byHand);
  assert.equal(co.approvedLaborHoursDelta, 10);
});

test('material tab matches MaterialBalanceTest', () => {
  const rates = { ...settingsFromCompany({}), materialMarkupPct: 10 };
  const line = (cost) => ({ itemName: 'Lumber', qty: 1, wastePct: 0, unitMaterialCost: cost, laborHours: 0 });
  const calc = calculateEstimate([line(1000)], rates);
  const co = summarizeChangeOrders(calc, [
    { co_number: 'CO-1', status: 'approved', items: [line(200)] },
    { co_number: 'CO-2', status: 'pending_approval', items: [line(900)] }], rates);
  const at = (ms) => ({ toMillis: () => ms });
  const receipts = [{ localId: 2, totalAmount: 700, createdAt: at(2) }, { localId: 1, totalAmount: 600.5, createdAt: at(1) }];
  const m = materialBalance(calc, co, receipts, false);
  assert.deepEqual([m.budget, m.markup, m.used, m.left].map(money), ['1200.00', '120.00', '1300.50', '-100.50']);
  assert.deepEqual(m.rows.map((r) => money(r.left)), ['599.50', '-100.50']);
  assert.equal(m.isOver, true);
  // Time & Materials only adds up
  const tm = materialBalance(calc, co, receipts, true);
  assert.deepEqual([tm.hasBudget, tm.isOver, tm.rows[0].left, money(tm.used)], [false, false, null, '1300.50']);
});

test('plumbing has its own rate, saved with the quote, same as PlumbingRateTest', () => {
  const yes = [['Plumbing', 'Anything'], ['Bath & Shower', 'Install toilet'], ['General', 'Replace kitchen faucet'], ['', '50 gal water heater']];
  const no = [['Demo', 'Remove toilet'], ['Bath & Shower', 'Toilet paper holder'], ['General', 'Egress well drain, 4-in pipe, grate and filter fabric'],
    ['Egress window', 'Egress well drain'], ['Bath & Shower', 'Tub surround'], ['Concrete', 'Drain pipe'], ['Framing', '2x4 stud']];
  yes.forEach(([c, n]) => assert.equal(isPlumbing(c, n), true, `${c}: ${n}`));
  no.forEach(([c, n]) => assert.equal(isPlumbing(c, n), false, `${c}: ${n}`));

  const items = [{ category: 'Framing', itemName: 'Labor: wall', qty: 1, laborHours: 10 }, { category: 'Plumbing', itemName: 'Labor: rough-in', qty: 1, laborHours: 5 }];
  const company = settingsFromCompany({ hourlyLaborRate: 65, laborMarkupPct: 0, materialMarkupPct: 0, taxRatePct: 0 });
  // What the phone writes for a new quote
  const billing = { lockedRates: '65.0|1.0|0.0|0.0|0.0|true|0|false|100~0.0~p:92.0' };
  const rates = ratesFor(billing, company, 'draft');
  assert.equal(money(calculateEstimate(items, rates).grandTotal), '1110.00');
  assert.equal(money(calculateEstimate(items, ratesFor(undefined, company, 'draft')).grandTotal), '975.00');
  const sent = { lockedRates: lockRates(rates, 5, false, 200) };
  assert.equal(money(calculateEstimate(items, ratesFor(sent, settingsFromCompany({ hourlyLaborRate: 80 }), 'proposal_sent')).grandTotal), '1110.00');
});
