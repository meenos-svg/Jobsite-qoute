// Where the phone is, and what address that is. Addresses come from OpenStreetMap's free lookup, the same one the phone
// app uses for weather. Its rules: one request a second at most, keep the answers, and only the address or point is sent.
const LOOKUP = 'https://nominatim.openstreetmap.org';
const SAVED = 'jobsiteClockPlaces';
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

/** The job address as a point, kept on the phone so it still works with no signal. Null when the map doesn't know it. */
export async function placeOf(address) {
  const key = String(address || '').trim().toLowerCase();
  if (!key) return null;
  const known = saved()[key];
  // An address the map didn't know is asked again the next day
  if (known && (known.lat !== undefined || Date.now() - known.missedAt < 86400000)) return known.lat !== undefined ? known : null;
  const found = await lookup(`/search?format=jsonv2&limit=1&countrycodes=us&q=${encodeURIComponent(address.trim())}`);
  if (!found) return null;
  const hit = found[0];
  // place_rank: 26 and up is a street, 28 and up a house. A town's middle is no use for checking a job site
  const place = hit && hit.place_rank >= 26 ? { lat: Number(hit.lat), lng: Number(hit.lon), exact: hit.place_rank >= 28 } : null;
  try { localStorage.setItem(SAVED, JSON.stringify({ ...saved(), [key]: place || { missedAt: Date.now() } })); } catch { /* full or blocked storage: it's looked up again */ }
  return place;
}
