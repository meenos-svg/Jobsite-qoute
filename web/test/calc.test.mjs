// Run with: node --test web/test
import test from 'node:test';
import assert from 'node:assert/strict';
import {
  D, toNum, computeBilledQty, calculateEstimate, summarizeChangeOrders, paymentSchedule,
  folderFor, daysUntilExpiry, calculatePnl, settingsFromCompany,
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
  assert.equal(daysUntilExpiry({ status: 'proposal_sent' }, now - 13 * 86400000, now), 1);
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

test('labor hours take out lunch', async () => {
  const { laborHours } = await import('../js/calc.js');
  const start = 1_700_000_000_000;
  assert.equal(laborHours({ startedAtMs: start, endedAtMs: start + 8 * 3600000, breakMinutes: 30 }), 7.5);
  assert.equal(laborHours({ startedAtMs: start, endedAtMs: start + 2 * 3600000 }), 2);
});

test('a closed-out quote keeps the rates it was closed with', async () => {
  const { ratesFor, encodeRates } = await import('../js/calc.js');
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
  ];
  assert.equal(money(calculateEstimate(items, s).taxAmount), '60.00');
  assert.equal(money(calculateEstimate(items, { ...s, taxMaterialsOnly: false }).taxAmount), '60.00');
});
