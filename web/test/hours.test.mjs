// Run with: TZ=America/New_York node --test web/test. The numbers match WorkerHoursTest in the phone app.
process.env.TZ = 'America/New_York';
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { weekStart, dayStart, dayHours, dayWindow, weekHours, hoursCsv, workerIdForName, typedSpan, milesBetween, siteCheck, punchNotes, isTimeAndMaterial, sameTmJob, jobsAtAddress, streetOf, namesTown, lunchSince, OFF_JOB, OFFICE_SINCE, LUNCH, hoursTyped } from '../js/hours.js';

const HOUR = 3600000;
const at = (m, d, h, min = 0, y = 2026) => new Date(y, m - 1, d, h, min).getTime();
const punch = (uid, name, job, start, hours, breakMinutes = 0) => ({ workerUid: uid, workerName: name, estimateLocalId: job, startedAtMs: start, endedAtMs: start + hours * HOUR, breakMinutes });
const title = (id) => (id === 1 ? 'Deck, back yard' : 'Bathroom');
const week = at(12, 27, 0);

test('the week starts Sunday and runs across New Year', () => {
  assert.equal(weekStart(at(12, 29, 12)), week);
  assert.equal(weekStart(week), week);
  assert.equal(weekStart(at(1, 5, 9, 0, 2027), -1), week);
});

test('hours add up by worker, job and day', () => {
  const w = weekHours([
    punch('a', 'Mike', 1, at(12, 28, 7), 8.5, 30), punch('a', 'Mike', 1, at(12, 29, 7), 4), punch('a', 'Mike', 2, at(12, 29, 12), 3),
    punch('b', 'Ann', 2, at(1, 2, 22, 0, 2027), 4), punch('b', 'Ann', 2, at(12, 26, 23), 2), punch('b', 'Ann', 2, at(1, 3, 0, 0, 2027), 2),
    { workerUid: 'c', workerName: 'Zed', estimateLocalId: 1, startedAtMs: at(12, 29, 7), endedAtMs: 0 },
  ], week, title);
  assert.deepEqual(w.map((x) => [x.name, x.total, !!x.running]), [['Ann', 4, false], ['Mike', 15, false], ['Zed', 0, true]]);
  assert.deepEqual(w[1].jobs.find((j) => j.jobId === 1).days, [0, 8, 4, 0, 0, 0, 0]);
});

test('a week with a clock change keeps its days', () => {
  const w = weekHours([punch('a', 'Mike', 1, at(3, 9, 0, 15), 2), punch('a', 'Mike', 1, at(3, 14, 23), 1)], at(3, 8, 0), title);
  assert.deepEqual(w[0].jobs[0].days, [0, 2, 0, 0, 0, 0, 1]);
});

test('a day has who is on the clock first, and clocks left running from before', () => {
  const day = at(12, 29, 0);
  const now = at(12, 29, 13);
  const open = (uid, name, start) => ({ ...punch(uid, name, 1, start, 0), endedAtMs: 0 });
  const all = [punch('a', 'Ann', 1, at(12, 29, 7), 3), punch('m', 'Mike', 1, at(12, 29, 5, 30), 4, 30), open('m', 'Mike', at(12, 29, 10)),
    open('z', 'Zed', at(12, 28, 7)), punch('a', 'Ann', 1, at(12, 28, 7), 8)];
  const today = dayHours(all, day, now);
  assert.deepEqual(today.map((w) => [w.name, w.total, !!w.running]), [['Mike', 6.5, true], ['Zed', 24, true], ['Ann', 3, false]]);
  assert.deepEqual(dayWindow(today, day, now), { from: day, to: at(12, 29, 18) });
  assert.deepEqual(dayWindow(today.filter((w) => w.name !== 'Zed'), day, now), { from: at(12, 29, 5), to: at(12, 29, 18) });
  // Yesterday has the clock that started then, and not today's
  assert.deepEqual(dayHours(all, dayStart(day, -1), now).map((w) => [w.name, w.entries.length]), [['Zed', 1], ['Ann', 1]]);
});

test('the spreadsheet matches the phone app\'s', () => {
  assert.equal(hoursCsv(weekHours([punch('a', '=Mike', 1, at(12, 28, 7), 8)], week, title), week),
    'Worker,Job,Sun 12/27,Mon 12/28,Tue 12/29,Wed 12/30,Thu 12/31,Fri 1/1,Sat 1/2,Total\r\n\'=Mike,"Deck, back yard",0.00,8.00,0.00,0.00,0.00,0.00,0.00,8.00\r\n');
});

test('typed hours stay inside their day and the past', () => {
  const day = at(12, 29, 0);
  assert.equal(workerIdForName('Mike  Smith '), 'name:mike smith');
  assert.deepEqual(typedSpan(day, 8, day + 48 * HOUR), { start: day + 7 * HOUR, end: day + 15 * HOUR });
  assert.deepEqual(typedSpan(day, 8, day + 12 * HOUR), { start: day + 4 * HOUR, end: day + 12 * HOUR });
  assert.equal(typedSpan(day, 8, day + 5 * HOUR), null);
});

test('not at the job: GPS error comes off first, and a street-only address gets more room', () => {
  const here = { lat: 39.63, lng: -79.95, accuracyM: 20 };
  assert.ok(Math.abs(milesBetween(here, { lat: 40.63, lng: -79.95 }) - 69.09) < 0.1);
  const north = (miles, exact = true) => ({ lat: 39.63 + miles / 69.09, lng: -79.95, exact });
  assert.equal(siteCheck(here, north(0.1)).away, false);
  assert.equal(siteCheck(here, north(0.4)).away, true);
  assert.equal(siteCheck({ ...here, accuracyM: 400 }, north(0.4)).away, false);
  assert.equal(siteCheck(here, north(0.8, false)).away, false);
  assert.equal(siteCheck(here, north(1.5, false)).away, true);
  assert.deepEqual(siteCheck(here, null), { miles: null, away: false });
});

test('punch notes show the place, the answer, and anything changed afterward', () => {
  const start = at(12, 29, 7);
  const entry = { localId: 5, estimateLocalId: 1, startedAtMs: start, endedAtMs: start + 8 * HOUR };
  const rec = (kind, atMs, x = {}) => ({ laborLocalId: 5, estimateLocalId: 1, kind, atMs, gps: 'ok', lat: 39.63, lng: -79.95, address: '12 High St', jobMiles: 0.02, reason: '', createdAt: { toMillis: () => atMs + 5000 }, ...x });
  const texts = (e, r, warnOnly = true) => punchNotes(e, r).filter((n) => !warnOnly || n.warn).map((n) => n.text);
  const good = [rec('in', start), rec('out', start + 8 * HOUR)];
  assert.deepEqual(texts(entry, good, false), ['In: 12 High St', 'Out: 12 High St']);
  assert.deepEqual(texts({ ...entry, startedAtMs: start - HOUR }, good), ['Time changed: they clocked in at 7:00 AM'.replace(' AM', new Date(start).toLocaleTimeString('en-US', { hour: 'numeric', minute: '2-digit' }).slice(4))]);
  assert.deepEqual(texts({ ...entry, estimateLocalId: 2 }, good), ['Job changed after they clocked in']);
  assert.deepEqual(texts(entry, [rec('in', start, { jobMiles: 3.24, reason: 'Picking up materials' }), good[1]]), ['3.2 mi from the job. They said: Picking up materials']);
  assert.deepEqual(texts(entry, [good[0]]), ['Out: no location, typed in later']);
  assert.match(texts(entry, [rec('in', start, { createdAt: { toMillis: () => start + HOUR } }), good[1]])[0], /60 min after/);
  assert.match(texts(entry, [rec('in', start, { gps: 'denied', lat: undefined, lng: undefined, reason: 'I can\'t turn location on' }), good[1]])[0], /blocked/);
  assert.deepEqual(punchNotes(entry, []).map((n) => n.warn), [false]);
});

test('time and material jobs: known by the flag or by the title the clock gives them', () => {
  assert.equal(isTimeAndMaterial({ projectTitle: 'Porch' }, { timeAndMaterials: true }), true);
  assert.equal(isTimeAndMaterial({ projectTitle: 'T&M – Ann' }, undefined), true);
  assert.equal(isTimeAndMaterial({ projectTitle: 'Porch' }, undefined), false);
  assert.equal(isTimeAndMaterial(undefined, undefined), false);
});

test('a one-off job someone already started is used again', () => {
  const jobs = [{ localId: 1, projectTitle: 'T&M – Ann Lee', jobAddress: '12 High St' }, { localId: 2, projectTitle: 'Ann Lee', jobAddress: '' }];
  assert.equal(sameTmJob(jobs, ' ann  lee', '')?.localId, 1);
  assert.equal(sameTmJob(jobs, 'Ann Lee', '12 high st')?.localId, 1);
  assert.equal(sameTmJob(jobs, 'Ann Lee', '9 Elm St'), null);
  assert.equal(sameTmJob(jobs, 'Bob', ''), null);
});

test('a typed address finds the job already there, with or without the town', () => {
  const jobs = [{ localId: 1, jobAddress: '12 High St, Morgantown, WV' }, { localId: 2, jobAddress: '12 High Street' }, { localId: 3, jobAddress: '120 High St' }, { localId: 4, jobAddress: '' }, { localId: 5, jobAddress: '12' }];
  const ids = (a) => jobsAtAddress(jobs, a).map((j) => j.localId);
  assert.deepEqual(ids('12 high street'), [1, 2]);
  assert.deepEqual(ids('12 High St., Fairmont'), [2]);
  assert.deepEqual(ids('High St'), []);
  assert.deepEqual(ids(''), []);
  assert.equal(streetOf('12 High St, Morgantown, WV'), '12 High St');
});

test('only a ZIP, or a town and state, says which town an address means', () => {
  ['71 Mechanic St, Cumberland, MD', '71 Mechanic St, Cumberland MD', '71 Mechanic St, Cumberland, Maryland', '71 mechanic st 21502', '5 Oak Rd, Oak Hill, West Virginia'].forEach((a) => assert.equal(namesTown(a), true, a));
  ['71 mechanics st', '71 Mechanic St, MD', '71 Mechanic St, Maryland', '71 Mechanic St, Cumberland', '', undefined].forEach((a) => assert.equal(namesTown(a), false, a));
});

test('a job the map put in another state is the address\'s fault, not the worker\'s', () => {
  const start = at(12, 30, 11);
  const rec = { laborLocalId: 5, estimateLocalId: 1, kind: 'in', atMs: start, gps: 'ok', lat: 39.65, lng: -78.76, address: '71 Mechanic St', jobMiles: 465, reason: '71 mechanics st' };
  const notes = punchNotes({ localId: 5, estimateLocalId: 1, startedAtMs: start, endedAtMs: 0 }, [rec]);
  assert.deepEqual(notes.map((n) => n.warn), [false, false]);
  assert.match(notes[1].text, /465 mi away, likely the wrong place.*They said: 71 mechanics st$/);
});
test('at lunch: only from a lunch punch, and only until they clock back in or the office changes it', () => {
  const start = at(12, 30, 7);
  const first = { ...punch('a', 'Mike', 1, start, 5), localId: 5 };
  const out = (reason, atMs = first.endedAtMs) => [{ laborLocalId: 5, kind: 'out', atMs, gps: 'ok', lat: 39.6, lng: -79.9, address: '12 High St', jobMiles: 0.01, reason }];
  const worker = (...entries) => dayHours(entries, at(12, 30, 0), at(12, 30, 12, 20))[0];
  assert.equal(lunchSince(worker(first), out('Lunch')), first.endedAtMs);
  assert.equal(lunchSince(worker(first), out('Lunch. The GPS is wrong')), first.endedAtMs);
  assert.equal(lunchSince(worker(first), out('')), 0);
  assert.equal(lunchSince(worker(first), []), 0);
  assert.equal(lunchSince(worker(first), out('Lunch', first.endedAtMs - HOUR)), 0);
  assert.equal(lunchSince(worker(first, { ...first, localId: 6, startedAtMs: at(12, 30, 12, 10), endedAtMs: 0 }), out('Lunch')), 0);
  const notes = (reason) => punchNotes(first, out(reason)).filter((n) => /lunch|said/i.test(n.text)).map((n) => [n.text, n.warn]);
  assert.deepEqual(notes('Lunch'), [['Out for lunch', false]]);
  assert.deepEqual(notes('Lunch. The GPS is wrong'), [['Out for lunch', false], ['Under 0.1 mi from the job. They said: The GPS is wrong'.replace('Under', 'under'), true]]);
});

test('the clock page keeps its own copy of the office and yard numbers and the lunch word', () => {
  const page = readFileSync(new URL('../clock/clock.js', import.meta.url), 'utf8');
  Object.entries(OFF_JOB).forEach(([id, o]) => assert.ok(page.includes(`localId: ${id}, projectTitle: '${o.title}'`)));
  assert.ok(page.includes(`const OFFICE_SINCE = ${OFFICE_SINCE};`));
  assert.ok(page.includes(`const LUNCH = '${LUNCH}';`));
});

test('35 minutes can be typed as a time', () => {
  assert.deepEqual(['0:35', ':35', '1:15', '0.5', '8'].map((t) => Math.round(hoursTyped(t) * 60)), [35, 35, 75, 30, 480]);
  ['', '0:75', '1:2', 'abc', '1:2:3'].forEach((t) => assert.ok(Number.isNaN(hoursTyped(t)), t));
});
