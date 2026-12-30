// Worker hours: the week by worker and job, and what each punch's location record says. No Firebase in here, so it can be
// tested. The phone app's copy is domain/WorkerHours.kt.
import { laborHours } from './calc.js';

const HOUR_MS = 3600000;
export const ADDED_NOTE = 'Added manually';

/** How the phone app titles a job started from the clock with no quote. An admin's phone sees it and marks the job T&M. */
export const TM_TITLE = 'T&M – ';

/**
 * Meetings and shop time. One made-up job with a fixed number, so every phone and page means the same one and nobody can
 * make two. It's left out of every list that leads to a quote, a bill or the P&L; only the hours screens show it. Never
 * change the number: hours are saved under it. The phone app has it in EstimateEntity, the clock page in clock.js.
 */
export const OFFICE_ID = 999999999;
/** Loading tools and materials at the yard. Works the same way as Office. */
export const YARD_ID = 999999998;
export const OFF_JOB = { [OFFICE_ID]: { title: 'Office', what: 'meetings and shop time' }, [YARD_ID]: { title: 'Yard', what: 'loading tools and materials' } };
/** Its start date is fixed too: the rules don't let one change once it's saved, so two people making it at once have to agree. */
export const OFFICE_SINCE = 1767225600000;

/** What the clock-in page puts first in a clock-out's reason when they're going to lunch. */
export const LUNCH = 'Lunch';
const wentToLunch = (r) => r.kind === 'out' && /^Lunch(\.|$)/.test(r.reason || '');

/** Billed for whatever time it takes, so there's no quote to go over. */
export const isTimeAndMaterial = (est, billing) => !!billing?.timeAndMaterials || String(est?.projectTitle || '').startsWith(TM_TITLE);

/**
 * The job on this list that a one-off job would repeat: same name, and no two different addresses. Two people on one crew
 * both starting it should land on one job.
 */
export function sameTmJob(jobs, name, address) {
  const plain = (v) => String(v || '').trim().toLowerCase().replace(/\s+/g, ' ');
  return jobs.find((j) => plain(j.projectTitle) === plain(TM_TITLE + name)
    && (!plain(address) || !plain(j.jobAddress) || plain(address) === plain(j.jobAddress))) || null;
}

const SHORT = { street: 'st', road: 'rd', avenue: 'ave', drive: 'dr', lane: 'ln', court: 'ct', circle: 'cir', boulevard: 'blvd', highway: 'hwy', place: 'pl', north: 'n', south: 's', east: 'e', west: 'w' };
const addressWords = (v) => String(v || '').toLowerCase().replace(/[.']/g, '').split(/[^a-z0-9]+/).filter(Boolean).map((w) => SHORT[w] || w);

/** Jobs already at a typed address. "12 High Street" finds "12 High St, Morgantown", since people leave the town off. */
export function jobsAtAddress(jobs, address) {
  const typed = addressWords(address);
  // Without a house number, half a road would match
  const numbered = typed.length > 2 && /^\d/.test(typed[0]);
  return jobs.filter((j) => {
    const theirs = addressWords(j.jobAddress);
    if (!typed.length || !theirs.length) return false;
    const n = numbered && theirs.length > 2 ? Math.min(typed.length, theirs.length) : Math.max(typed.length, theirs.length);
    return typed.slice(0, n).join(' ') === theirs.slice(0, n).join(' ');
  });
}

/** What to call a job nobody named: the street part of its address. */
export const streetOf = (address) => (String(address).split(',')[0].trim() || String(address).trim()).slice(0, 120);

/** Midnight on the Sunday `weeks` away from the week holding ms. */
export function weekStart(ms, weeks = 0) {
  const d = new Date(ms);
  return new Date(d.getFullYear(), d.getMonth(), d.getDate() - d.getDay() + weeks * 7).getTime();
}

/** The seven midnights of the week, plus the one that ends it. */
export function dayStarts(startMs) {
  const d = new Date(startMs);
  return Array.from({ length: 8 }, (_, i) => new Date(d.getFullYear(), d.getMonth(), d.getDate() + i).getTime());
}

const groupBy = (list, key) => list.reduce((m, x) => m.set(key(x), [...(m.get(key(x)) || []), x]), new Map());
const byText = (a, b) => (a.toLowerCase() < b.toLowerCase() ? -1 : a.toLowerCase() > b.toLowerCase() ? 1 : 0);

/** Finished hours by worker and job. A punch counts on the day it started; a running clock isn't counted yet. */
export function weekHours(entries, startMs, jobTitle) {
  const days = dayStarts(startMs);
  const inWeek = entries.filter((l) => l.startedAtMs >= days[0] && l.startedAtMs < days[7]);
  return [...groupBy(inWeek, (l) => l.workerUid)].map(([uid, mine]) => {
    const done = mine.filter((l) => l.endedAtMs > 0);
    const jobs = [...groupBy(done, (l) => l.estimateLocalId)].map(([jobId, list]) => {
      const perDay = Array.from({ length: 7 }, (_, i) => list
        .filter((l) => l.startedAtMs >= days[i] && l.startedAtMs < days[i + 1]).reduce((a, l) => a + laborHours(l), 0));
      return { jobId, title: jobTitle(jobId), days: perDay, total: perDay.reduce((a, h) => a + h, 0), entries: [...list].sort((a, b) => a.startedAtMs - b.startedAtMs) };
    }).sort((a, b) => byText(a.title, b.title));
    const latest = mine.reduce((a, l) => (l.startedAtMs > a.startedAtMs ? l : a));
    return {
      uid, name: latest.workerName || 'Crew', jobs, total: jobs.reduce((a, j) => a + j.total, 0), running: mine.find((l) => !(l.endedAtMs > 0)) || null,
    };
  }).sort((a, b) => byText(a.name, b.name));
}

/** Midnight `days` away from the day holding ms. */
export function dayStart(ms, days = 0) {
  const d = new Date(ms);
  return new Date(d.getFullYear(), d.getMonth(), d.getDate() + days).getTime();
}

/**
 * Who worked a day, whoever is on the clock first, with a running clock counted up to now. Punches go with the day they
 * started, and today also has any clock left running from before, since somebody has to fix it.
 */
export function dayHours(entries, startMs, nowMs) {
  const next = dayStart(startMs, 1);
  const isToday = nowMs >= startMs && nowMs < next;
  const open = (l) => !(l.endedAtMs > 0);
  const mine = entries.filter((l) => (l.startedAtMs >= startMs && l.startedAtMs < next) || (isToday && open(l) && l.startedAtMs < startMs));
  return [...groupBy(mine, (l) => l.workerUid)].map(([uid, list]) => {
    const sorted = [...list].sort((a, b) => a.startedAtMs - b.startedAtMs);
    return {
      uid, name: sorted[sorted.length - 1].workerName || 'Crew', entries: sorted, running: sorted.filter(open).pop() || null,
      total: sorted.reduce((a, l) => a + laborHours(l, nowMs), 0),
    };
  }).sort((a, b) => !a.running - !b.running || byText(a.name, b.name));
}

/** When somebody off the clock left for lunch, from the clock-in page's records, or 0 when they aren't at lunch. */
export function lunchSince(worker, records) {
  if (worker.running) return 0;
  const last = worker.entries[worker.entries.length - 1];
  const out = records.find((r) => r.laborLocalId === last?.localId && r.kind === 'out');
  return out && wentToLunch(out) && Math.abs(out.atMs - last.endedAtMs) < 60000 ? last.endedAtMs : 0;
}

/** What the day chart covers: 6 AM to 6 PM, or wider on the hour when somebody worked outside that. */
export function dayWindow(day, startMs, nowMs) {
  const next = dayStart(startMs, 1);
  const all = day.flatMap((w) => w.entries);
  const first = Math.max(startMs, Math.min(startMs + 6 * HOUR_MS, ...all.map((l) => l.startedAtMs)));
  const last = Math.min(next, Math.max(startMs + 18 * HOUR_MS, ...all.map((l) => (l.endedAtMs > 0 ? l.endedAtMs : nowMs))));
  return { from: startMs + Math.floor((first - startMs) / HOUR_MS) * HOUR_MS, to: Math.min(next, startMs + Math.ceil((last - startMs) / HOUR_MS) * HOUR_MS) };
}

/** A leading = + - @ would run as a formula in Excel, so it gets an apostrophe. */
function csvCell(raw) {
  const v = /^[=+\-@]/.test(String(raw)) ? `'${raw}` : String(raw);
  return /[",\r\n]/.test(v) ? `"${v.replace(/"/g, '""')}"` : v;
}

export function hoursCsv(week, startMs) {
  const head = ['Worker', 'Job', ...dayStarts(startMs).slice(0, 7).map((d) => {
    const x = new Date(d);
    return `${x.toLocaleDateString('en-US', { weekday: 'short' })} ${x.getMonth() + 1}/${x.getDate()}`;
  }), 'Total'];
  const rows = week.flatMap((w) => w.jobs.map((j) => [w.name, j.title, ...j.days.map((h) => h.toFixed(2)), j.total.toFixed(2)]));
  return [head, ...rows].map((r) => `${r.map(csvCell).join(',')}\r\n`).join('');
}

/** Who a punch belongs to when the person has no account: the same typed name is the same worker. */
export const workerIdForName = (name) => `name:${String(name).trim().toLowerCase().replace(/\s+/g, ' ').slice(0, 100)}`;

/** Hours the way people type them: "0.58", or "0:35" and ":35" for 35 minutes. NaN when it isn't a time. */
export function hoursTyped(text) {
  const t = String(text).trim();
  const m = /^(\d*):([0-5]\d)$/.exec(t);
  return m ? Number(m[1] || 0) + Number(m[2]) / 60 : t ? Number(t) : NaN;
}

/** Start and end for hours typed in for a day, or null when the day hasn't had that many hours yet. */
export function typedSpan(dayStartMs, hours, nowMs) {
  if (!Number.isFinite(hours) || hours <= 0 || hours > 24) return null;
  const length = Math.floor(hours * HOUR_MS);
  const start = Math.min(dayStartMs + 7 * HOUR_MS, Math.min(dayStartMs + 24 * HOUR_MS, nowMs) - length);
  return start < dayStartMs ? null : { start, end: start + length };
}

// ---------------- where a punch was made ----------------

export function milesBetween(a, b) {
  const rad = (d) => (d * Math.PI) / 180;
  const h = Math.sin(rad(b.lat - a.lat) / 2) ** 2
    + Math.cos(rad(a.lat)) * Math.cos(rad(b.lat)) * Math.sin(rad(b.lng - a.lng) / 2) ** 2;
  return 2 * 3958.8 * Math.asin(Math.min(1, Math.sqrt(h)));
}

const METERS_PER_MILE = 1609.34;

/**
 * Is the phone at the job? The GPS's own error comes off first. An address the map only knows by its street gets a mile,
 * because the point it gives can be anywhere along the road. miles is null when there's nothing to compare.
 */
export function siteCheck(here, site) {
  if (!here || !site) return { miles: null, away: false };
  const miles = milesBetween(here, site);
  return { miles, away: miles - (here.accuracyM || 0) / METERS_PER_MILE > (site.exact ? 0.25 : 1) };
}

/**
 * Does an address say which town it means? Only with a ZIP, or a town and state. Anything less can match the same street
 * hundreds of miles away.
 */
export const namesTown = (address) => /\d{5}(-\d{4})?\s*$|,\s*[a-z][a-z.' -]{2,},?\s+([a-z]{2}|maryland|pennsylvania|(west )?virginia|ohio)\.?\s*$/i.test(String(address || ''));

/** Past this much GPS error the street address is only a guess. */
export const isRough = (here) => (here.accuracyM || 0) > 100;

/** Nobody clocks in this far from a job. The map matched the job's address to the wrong place. */
const WRONG_PLACE_MILES = 100;

export const formatMiles = (m) => (m < 0.1 ? 'under 0.1 mi' : `${m < 10 ? m.toFixed(1) : Math.round(m)} mi`);

const clock = (ms) => new Date(ms).toLocaleTimeString('en-US', { hour: 'numeric', minute: '2-digit' });

/**
 * What the office should know about a punch, from the clock-in page's records. Workers can't change those records, so a
 * time or job that was changed afterward shows here. warn marks the ones worth a question for the worker.
 */
export function punchNotes(entry, records) {
  const mine = records.filter((r) => r.laborLocalId === entry.localId);
  if (!mine.length) return [{ text: 'No location: not made on the clock-in page', warn: false }];
  const notes = [];
  [['in', 'In', entry.startedAtMs], ['out', 'Out', entry.endedAtMs]].forEach(([kind, label, time]) => {
    const r = mine.find((x) => x.kind === kind);
    if (!r) {
      if (time > 0) notes.push({ text: `${label}: no location, typed in later`, warn: true });
      return;
    }
    const point = Number.isFinite(r.lat) && Number.isFinite(r.lng) ? { lat: r.lat, lng: r.lng } : null;
    if (point) notes.push({ text: `${label}: ${r.address || 'location saved'}`, warn: false, point });
    else notes.push({ text: `${label}: ${r.gps === 'denied' ? 'location was blocked on the phone' : 'the phone couldn\'t get a location'}`, warn: true });
    const reason = wentToLunch(r) ? r.reason.slice(LUNCH.length).replace(/^[.\s]+/, '') : r.reason;
    if (wentToLunch(r)) notes.push({ text: 'Out for lunch', warn: false });
    if (reason && point && r.jobMiles > WRONG_PLACE_MILES) {
      notes.push({ text: `The map put this job ${formatMiles(r.jobMiles)} away, likely the wrong place. Check that the job's address has its town and state. They said: ${reason}`, warn: false });
    } else if (reason) {
      notes.push({ text: `${point ? `${Number.isFinite(r.jobMiles) ? `${formatMiles(r.jobMiles)} from the job` : 'Not at the job'}. ` : ''}They said: ${reason}`, warn: true });
    } else if (point && !Number.isFinite(r.jobMiles)) notes.push({ text: `${label}: not checked against the job's address`, warn: false });
    if (Math.abs((time || 0) - r.atMs) > 60000) notes.push({ text: `Time changed: they clocked ${kind} at ${clock(r.atMs)}`, warn: true });
    if (kind === 'in' && r.estimateLocalId !== entry.estimateLocalId) notes.push({ text: 'Job changed after they clocked in', warn: true });
    const sent = typeof r.createdAt?.toMillis === 'function' ? r.createdAt.toMillis() : 0;
    const late = Math.round((sent - r.atMs) / 60000);
    if (sent && Math.abs(late) > 10) {
      notes.push({ text: `${label}: reached the office ${late > 0 ? `${late} min after` : `${-late} min before`} the time on it (no signal, or the phone's clock is off)`, warn: true });
    }
  });
  return notes;
}
