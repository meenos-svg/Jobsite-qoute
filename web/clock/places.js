// Where the phone is, and what address that is. Addresses come from OpenStreetMap's free lookup, the same one the phone
// app uses for weather. Its rules: one request a second at most, keep the answers, and only the address or point is sent.
import { namesTown } from '../js/hours.js';

const LOOKUP = 'https://nominatim.openstreetmap.org';
// 2: the first list could hold a street of the same name in another state
const SAVED = 'jobsiteClockPlaces2';
const GAP_MS = 1100;

const GOOD_M = 25;
const SETTLE_MS = 8000;

/**
 * { gps: 'ok' | 'denied' | 'unavailable', lat, lng, accuracyM }. A phone's first answer is often a guess from cell towers
 * that can be blocks off, so this waits a few seconds for a close one and takes the best it got.
 */
export function whereAmI() {
  return new Promise((done) => {
    if (!navigator.geolocation) { done({ gps: 'unavailable' }); return; }
    let best = null;
    let watch;
    let settle;
    const finish = (v) => { clearTimeout(settle); navigator.geolocation.clearWatch(watch); done(v); };
    watch = navigator.geolocation.watchPosition(
      (p) => {
        const got = { gps: 'ok', lat: p.coords.latitude, lng: p.coords.longitude, accuracyM: Math.round(p.coords.accuracy || 0) };
        if (!best) settle = setTimeout(() => finish(best), SETTLE_MS);
        if (!best || got.accuracyM < best.accuracyM) best = got;
        if (best.accuracyM <= GOOD_M) finish(best);
      },
      (e) => finish(best || { gps: e.code === 1 ? 'denied' : 'unavailable' }),
      { enableHighAccuracy: true, timeout: 15000, maximumAge: 0 },
    );
  });
}

let queue = Promise.resolve();
let lastAt = 0;
function lookup(path) {
  const run = queue.then(async () => {
    if (!navigator.onLine) return null;
    const wait = lastAt + GAP_MS - Date.now();
    if (wait > 0) await new Promise((r) => { setTimeout(r, wait); });
    lastAt = Date.now();
    try {
      const res = await fetch(LOOKUP + path, { signal: AbortSignal.timeout(6000) });
      return res.ok ? await res.json() : null;
    } catch { return null; }
  });
  queue = run;
  return run;
}

/** Street address for a point, or '' when the lookup can't be reached. */
export async function addressAt({ lat, lng }) {
  const r = await lookup(`/reverse?format=jsonv2&zoom=18&addressdetails=1&lat=${lat.toFixed(6)}&lon=${lng.toFixed(6)}`);
  const a = r?.address;
  if (!a) return '';
  const street = [a.house_number, a.road].filter(Boolean).join(' ');
  const town = a.city || a.town || a.village || a.hamlet || a.municipality || a.county;
  return ([street, town, a.state].filter(Boolean).join(', ') || r.display_name || '').slice(0, 300);
}

const saved = () => { try { return JSON.parse(localStorage.getItem(SAVED)) || {}; } catch { return {}; } };

const isPoint = (p) => p?.lat !== undefined;
const keep = (key, value) => { try { localStorage.setItem(SAVED, JSON.stringify({ ...saved(), [key]: value })); } catch { /* full or blocked storage: it's looked up again */ } };
const search = (q, extra = '') => lookup(`/search?format=jsonv2&limit=1&countrycodes=us&q=${encodeURIComponent(q)}${extra}`);

const going = new Map();

/** About 60 miles each way. */
const around = ({ lat, lng }) => `&bounded=1&viewbox=${[lng - 1.15, lat + 0.87, lng + 1.15, lat - 0.87].map((n) => n.toFixed(4)).join(',')}`;

/** Where the company works, from its own city or ZIP. Null when the office hasn't filled that in. */
async function homeOf(company) {
  const { contractorCity: city = '', contractorState: state = '', contractorZip: zip = '' } = company || {};
  if (!zip.trim() && !(city.trim() && state.trim())) return null;
  const q = [city, `${state} ${zip}`].map((v) => v.trim()).filter(Boolean).join(', ');
  const key = `company: ${q.toLowerCase()}`;
  const known = saved()[key];
  if (isPoint(known)) return known;
  const hit = (await search(q))?.[0];
  if (!hit) return null;
  const home = { lat: Number(hit.lat), lng: Number(hit.lon) };
  keep(key, home);
  return home;
}

/**
 * The job address as a point, kept on the phone so it still works with no signal. Null when the map doesn't know it. It's
 * looked for around the company first, or around the phone (here) when the company has no address. Only an address that
 * names its town and state is looked for any farther, because the same street name turns up in other states.
 */
export function placeOf(address, company, here) {
  const q = String(address || '').trim();
  const key = q.toLowerCase();
  if (!key) return Promise.resolve(null);
  // Picking a job looks its address up, and clocking in right after shouldn't look it up again
  const run = Promise.resolve(going.get(key)).then(() => find(q, key, company, here));
  going.set(key, run);
  return run;
}

async function find(q, key, company, here) {
  const known = saved()[key];
  // An address the map didn't know is asked again the next day
  if (known && (isPoint(known) || Date.now() - known.missedAt < 86400000)) return isPoint(known) ? known : null;
  const home = await homeOf(company);
  const near = home || (here?.gps === 'ok' ? here : null);
  const full = namesTown(q);
  if (!near && !full) return null;
  // place_rank: 26 and up is a street, 28 and up a house. A town's middle is no use for checking a job site
  const street = (found) => (found?.[0]?.place_rank >= 26 ? found[0] : null);
  let found = near ? await search(q, around(near)) : [];
  let hit = street(found);
  if (!hit && found && full) { found = await search(q); hit = street(found); }
  if (!found) return null;
  const place = hit && { lat: Number(hit.lat), lng: Number(hit.lon), exact: hit.place_rank >= 28 };
  // Not found around this phone doesn't mean it isn't there the next time, from somewhere else
  if (place || home || full) keep(key, place || { missedAt: Date.now() });
  return place;
}
