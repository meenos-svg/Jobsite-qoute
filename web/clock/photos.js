// Pictures taken while on the clock. Each goes on the job as the same jobPhotos record the phone app reads, with a small
// copy inside it, so it sends with no signal the way a punch does. The full-size copy waits on this phone and goes to
// Firebase Storage when it can. If Storage isn't there, the job still has the small one.
import {
  doc, setDoc, updateDoc, waitForPendingWrites, serverTimestamp,
} from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-firestore.js';

const STORAGE_JS = 'https://www.gstatic.com/firebasejs/10.14.1/firebase-storage.js';
const FULL = 1024; // same as the phone app
const FULL_BYTES = 250000;
const SMALL_CHARS = 72000; // the Firestore rules stop at 80,000
const KEEP_MS = 14 * 24 * 3600 * 1000;
const sameDay = (a, b) => new Date(a).toDateString() === new Date(b).toDateString();

export function fit(w, h, max) {
  const by = Math.min(1, max / Math.max(w, h));
  return [Math.max(1, Math.round(w * by)), Math.max(1, Math.round(h * by))];
}

/** The record the phone app's gallery reads (CloudJobPhoto) and firestore.rules checks. */
export const photoRecord = (row) => ({
  companyId: row.companyId, photoId: row.id, updatedByUid: row.uid, estimateLocalId: row.jobId, lineItemName: '',
  category: 'during', caption: row.caption.slice(0, 1000), storagePath: `companies/${row.companyId}/jobs/job_${row.jobId}/photos/${row.id}.jpg`,
  downloadUrl: '', thumbnailBase64: row.small, widthPx: row.width, heightPx: row.height, sizeBytes: row.bytes,
  uploadedByUid: row.uid, uploadedByName: row.name.slice(0, 120), takenAtMs: row.atMs, sortOrder: 0, syncStatus: 'storage_pending',
});

/** What this person added to this job today, oldest first. */
export const addedToday = (rows, uid, jobId, now) => rows
  .filter((r) => r.uid === uid && r.jobId === jobId && sameDay(r.atMs, now)).sort((a, b) => a.atMs - b.atMs);

function draw(img, max) {
  const [w, h] = fit(img.naturalWidth, img.naturalHeight, max);
  const c = Object.assign(document.createElement('canvas'), { width: w, height: h });
  c.getContext('2d').drawImage(img, 0, 0, w, h);
  return c;
}
const jpeg = (canvas, quality) => new Promise((done, fail) => { canvas.toBlob((b) => (b ? done(b) : fail(new Error('No picture'))), 'image/jpeg', quality); });

async function shrink(file) {
  const url = URL.createObjectURL(file);
  try {
    const img = new Image();
    await new Promise((done, fail) => { img.onload = done; img.onerror = () => fail(new Error('Not a picture this phone can open')); img.src = url; });
    const canvas = draw(img, FULL);
    let full;
    for (const q of [0.75, 0.65, 0.55, 0.45]) {
      // eslint-disable-next-line no-await-in-loop
      full = await jpeg(canvas, q);
      if (full.size <= FULL_BYTES) break;
    }
    let small = '';
    for (const [max, q] of [[720, 0.7], [720, 0.55], [600, 0.55], [480, 0.55], [360, 0.5], [360, 0.3]]) {
      small = draw(img, max).toDataURL('image/jpeg', q).split(',')[1];
      if (small.length <= SMALL_CHARS) break;
    }
    // Kept as plain bytes: some iPhones can't keep a Blob in their database
    return { full: await full.arrayBuffer(), small, width: canvas.width, height: canvas.height, bytes: full.size };
  } finally { URL.revokeObjectURL(url); }
}

// ---------------- kept on the phone ----------------
let opened;
const database = () => (opened ||= new Promise((done, fail) => {
  const ask = indexedDB.open('jobsiteClockPhotos', 1);
  ask.onupgradeneeded = () => ask.result.createObjectStore('photos', { keyPath: 'id' });
  ask.onsuccess = () => done(ask.result);
  ask.onerror = () => fail(ask.error);
}));
async function stored(mode, use) {
  const d = await database();
  return new Promise((done, fail) => {
    const t = d.transaction('photos', mode);
    const r = use(t.objectStore('photos'));
    t.oncomplete = () => done(r.result);
    t.onerror = () => fail(t.error);
    t.onabort = () => fail(t.error);
  });
}

/** [me]: the signed-in uid. [onChange]: the list moved. [onRefused]: the office's copy wouldn't take one. */
export function makePhotos({ app, db, me, onChange, onRefused }) {
  let rows = [];
  let sending = false;
  // Still in memory if the phone won't keep it (private browsing, no room), so it sends as long as the page is open
  const keep = (row) => stored('readwrite', (s) => s.put(row)).catch((err) => console.warn(err));
  const drop = (row) => { rows = rows.filter((r) => r !== row); return stored('readwrite', (s) => s.delete(row.id)).catch(() => {}); };
  const record = (row) => doc(db, 'companies', row.companyId, 'jobPhotos', row.id);

  async function sendFull() {
    if (sending || !navigator.onLine) return;
    // Looked up again after each one, so a picture added meanwhile goes too
    const next = () => rows.find((r) => r.full && r.sent && r.uid === me());
    if (!next()) return;
    sending = true;
    try {
      const { getStorage, ref, uploadBytes, getDownloadURL } = await import(STORAGE_JS);
      const storage = getStorage(app);
      storage.maxUploadRetryTime = 60000;
      for (let row = next(); row; row = next()) {
        const at = ref(storage, photoRecord(row).storagePath);
        // eslint-disable-next-line no-await-in-loop
        await uploadBytes(at, row.full, { contentType: 'image/jpeg' });
        // eslint-disable-next-line no-await-in-loop
        const downloadUrl = await getDownloadURL(at);
        // eslint-disable-next-line no-await-in-loop
        await updateDoc(record(row), { downloadUrl, syncStatus: 'synced', updatedByUid: row.uid, updatedAt: serverTimestamp() })
          .catch((err) => { if (!/not-found|permission-denied/.test(err?.code)) throw err; }); // the office deleted it
        row.full = null;
        // eslint-disable-next-line no-await-in-loop
        await keep(row);
      }
    } catch (err) { console.warn('Full-size pictures will be tried again', err); } finally { sending = false; }
  }

  async function sent(row) {
    row.sent = true;
    await keep(row);
    onChange();
    sendFull();
  }

  /** Puts the pictures on the job. Returns how many worked; the rest couldn't be opened. */
  async function add(files, { companyId, uid, name, jobId, caption }) {
    let added = 0;
    for (const file of files) {
      try {
        // One at a time: full-size pictures are big for an older phone to hold together
        // eslint-disable-next-line no-await-in-loop
        const row = { id: `pho_${crypto.randomUUID().replaceAll('-', '')}`, companyId, uid, name, jobId, caption, atMs: Date.now(), sent: false, ...await shrink(file) };
        rows.push(row);
        // eslint-disable-next-line no-await-in-loop
        await keep(row);
        added += 1;
        setDoc(record(row), { ...photoRecord(row), createdAt: serverTimestamp(), updatedAt: serverTimestamp() })
          .then(() => sent(row), (err) => { console.error(err); drop(row); onRefused(err); onChange(); });
        onChange();
      } catch (err) { console.warn(err); }
    }
    return added;
  }

  /** Reads back what's on the phone. Called once someone is signed in. */
  async function load() {
    const kept = await stored('readonly', (s) => s.getAll()).catch(() => []);
    const now = Date.now();
    const fresh = kept.filter((r) => !rows.some((x) => x.id === r.id));
    const before = fresh.filter((r) => !r.sent && r.uid === me());
    rows = [...fresh, ...rows];
    fresh.filter((r) => r.sent && (now - r.atMs > KEEP_MS || (!r.full && !sameDay(r.atMs, now)))).forEach(drop);
    onChange();
    // Firestore kept these to send. Once it has nothing left to send, they're in.
    if (before.length) waitForPendingWrites(db).then(() => before.forEach(sent), () => {});
    sendFull();
  }

  window.addEventListener('online', sendFull);
  document.addEventListener('visibilitychange', () => { if (!document.hidden) sendFull(); });
  return { add, load, today: (jobId) => addedToday(rows, me(), jobId, Date.now()), unsent: () => rows.some((r) => !r.sent && r.uid === me()) };
}
