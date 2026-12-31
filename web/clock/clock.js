// JobSite Clock: the crew's clock-in page. Writes the same laborEntries the phone app and office page read, plus a
// clockPunches record of when and where each punch was made, which the Firestore rules don't let a worker change.
import { initializeApp } from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-app.js';
import {
  getAuth, GoogleAuthProvider, onAuthStateChanged, signInWithPopup, signOut,
  createUserWithEmailAndPassword, signInWithEmailAndPassword, sendPasswordResetEmail, updateProfile,
} from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-auth.js';
import {
  initializeFirestore, persistentLocalCache, persistentMultipleTabManager, doc, collection, query, where, onSnapshot,
  setDoc, updateDoc, writeBatch, serverTimestamp,
} from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-firestore.js';
import { firebaseConfig, FIRESTORE_DB_ID } from '../js/config.js';
import { joinCompanyWithInvite, newLocalId } from '../js/edit.js';
import { laborHours } from '../js/calc.js';
import { weekStart, siteCheck, isRough, formatMiles, sameTmJob, jobsAtAddress, streetOf, TM_TITLE } from '../js/hours.js';
import { whereAmI, addressAt, placeOf } from './places.js';
import { phone, googleWorks, watchInstall, askToInstall, installHtml } from './install.js';

const app = initializeApp(firebaseConfig);
const auth = getAuth(app);
// Kept on the phone: with no signal the page still opens, and punches wait here until they can be sent
const db = initializeFirestore(app, { localCache: persistentLocalCache({ tabManager: persistentMultipleTabManager() }) }, FIRESTORE_DB_ID);

const $app = document.getElementById('app');
const $ask = document.getElementById('ask');
const TASKS = ['Demo', 'Framing', 'Drywall', 'Plumbing', 'Electrical', 'Paint', 'Flooring', 'Tile', 'Roofing', 'Siding', 'Cleanup', 'Material pickup', 'Loading', 'Travel', 'Meeting', 'Shop', 'Other'];
const NEW_JOB = 'new';
const DRAFT = 'jobsiteClockDraft';
// Hours that count but never go on a bill. Their numbers and LUNCH are also in ../js/hours.js; they're
// repeated because a phone with weak signal can load this file new and that one old, and the page still has to open.
const OFF_JOBS = [
  { localId: 999999999, projectTitle: 'Office', jobAddress: '', what: 'Meetings and shop time' },
  { localId: 999999998, projectTitle: 'Yard', jobAddress: '', what: 'Loading tools and materials' },
];
const offJob = (id) => OFF_JOBS.find((j) => j.localId === id);
const OFFICE_SINCE = 1767225600000;
const LUNCH = 'Lunch';
const S = { user: null, ready: false, profile: undefined, company: null, jobs: null, offJobsSaved: [], entries: null, unsent: false, busy: '', error: '', pickedJob: null, picking: false, search: '', switching: false, newLogin: false };
let stops = [];
// Loaded on its own: a phone with weak signal can get this file without that one, and clocking in still has to work
let photos = null;
import('./photos.js').then((m) => {
  photos = m.makePhotos({
    app, db, me: () => S.user?.uid, onChange: () => render(),
    onRefused: (err) => toast(`A picture didn't save. ${problemText(err)}`),
  });
  if (S.user) photos.load();
  render();
}).catch((err) => console.warn(err));
// Holding down the app's icon offers Clock in, Start lunch and Clock out (manifest.webmanifest), which open the page with
// ?do=. Taken out of the address right away, so reloading the page doesn't punch again.
let shortcut = new URLSearchParams(location.search).get('do') || '';
if (shortcut) window.history.replaceState(null, '', location.pathname);
let punchesCurrent = false;

const esc = (v) => String(v ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const jobTitle = (j) => j?.projectTitle || j?.jobAddress || 'Job';
const time = (ms) => new Date(ms).toLocaleTimeString('en-US', { hour: 'numeric', minute: '2-digit' });
const day = (ms) => new Date(ms).toLocaleDateString('en-US', { weekday: 'short', month: 'short', day: 'numeric' });
const running = () => (S.entries || []).find((e) => !(e.endedAtMs > 0)) || null;
const jobFor = (id) => offJob(id) || (S.jobs || []).find((j) => j.localId === id);
/** The task a punch is for. What was done comes after it in the note, the same way the phone app writes it. */
const taskOf = (entry) => String(entry.note || '').split(' — ')[0].trim();
const draft = () => { try { return JSON.parse(localStorage.getItem(DRAFT)) || {}; } catch { return {}; } };
const saveDraft = (patch) => { try { localStorage.setItem(DRAFT, JSON.stringify({ ...draft(), ...patch })); } catch { /* only a convenience */ } };

/** The punch they went to lunch from, until they clock in again or the day is over. */
function atLunch() {
  const last = (S.entries || []).reduce((a, e) => (!a || e.startedAtMs > a.startedAtMs ? e : a), null);
  if (!last || running() || draft().lunchId !== last.localId) return null;
  return new Date(last.endedAtMs).toDateString() === new Date().toDateString() ? last : null;
}

let toastTimer;
function toast(text) {
  const t = document.getElementById('toast');
  t.textContent = text; t.className = 'on';
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { t.className = ''; }, 5000);
}

function problemText(err) {
  const code = String(err?.code || '');
  if (code.includes('permission-denied')) return 'The office hasn\'t let this account in. Ask them to check the Team list.';
  if (code.includes('operation-not-allowed')) return 'Email sign-in isn\'t turned on yet. Tell the office.';
  if (code.includes('email-already-in-use')) return 'That email already has a login. Go back and sign in, or tap "Forgot password".';
  if (/invalid-credential|wrong-password|user-not-found/.test(code)) return 'That email and password don\'t match. First time here? Tap "Make a login".';
  if (code.includes('invalid-email') || code.includes('missing-email')) return 'Check the email address.';
  if (code.includes('weak-password') || code.includes('password-does-not-meet')) return 'Use a longer password, at least 6 characters.';
  if (code.includes('too-many-requests')) return 'Too many tries. Wait a few minutes, then try again.';
  if (code.includes('popup-closed') || code.includes('cancelled-popup')) return 'Sign-in was closed before it finished. Try again.';
  if (code.includes('popup-blocked')) return 'The phone blocked the sign-in window. Allow pop-ups for this page, then try again.';
  if (code.includes('network') || code.includes('unavailable')) return 'No signal. Try again when you\'re back online.';
  return err?.message || 'Something went wrong. Try again.';
}

// ---------------- data ----------------
function listen(user) {
  stops.forEach((stop) => stop());
  stops = [];
  Object.assign(S, { user, ready: true, profile: undefined, company: null, jobs: null, offJobsSaved: [], entries: null, unsent: false, error: '', pickedJob: null, picking: false, search: '', switching: false });
  render();
  if (!user) return;
  photos?.load();
  let companyId = null;
  const fail = (err) => { S.error = problemText(err); render(); };
  stops.push(onSnapshot(doc(db, 'users', user.uid), { includeMetadataChanges: true }, (snap) => {
    // Just joined, and the office's copy doesn't have it yet: asking for the jobs now would be refused
    if (snap.metadata.hasPendingWrites) return;
    // Offline and never opened before: wait for the real answer before saying they're not in a company
    if (!snap.exists() && snap.metadata.fromCache) return;
    S.profile = snap.data() || null;
    const cid = S.profile?.companyId || '';
    if (cid && cid !== companyId) { companyId = cid; listenCompany(cid, user.uid, fail); }
    render();
  }, fail));
}

function listenCompany(cid, uid, fail) {
  const col = (name) => collection(db, 'companies', cid, name);
  stops.push(
    onSnapshot(doc(db, 'companies', cid), (s) => { S.company = s.data() || null; render(); }, () => {}),
    onSnapshot(query(col('estimates'), where('status', 'in', ['won_in_progress', 'accepted'])), (snap) => {
      const all = snap.docs.map((d) => d.data());
      S.offJobsSaved = all.filter((j) => offJob(j.localId)).map((j) => j.localId);
      S.jobs = all.filter((j) => !j.archived && j.localId >= 1 && !offJob(j.localId))
        .sort((a, b) => jobTitle(a).localeCompare(jobTitle(b)));
      render();
    }, fail),
    onSnapshot(query(col('laborEntries'), where('workerUid', '==', uid)), { includeMetadataChanges: true }, (snap) => {
      S.entries = snap.docs.map((d) => ({ _id: d.id, ...d.data() })).sort((a, b) => b.startedAtMs - a.startedAtMs);
      S.unsent = snap.metadata.hasPendingWrites;
      punchesCurrent = !snap.metadata.fromCache;
      render();
    }, fail),
  );
}

/**
 * Saves without waiting for the office: with no signal Firestore keeps it on the phone and sends it later, and the
 * returned promise only settles then.
 */
function send(write, onRefused) {
  write.catch((err) => { console.error(err); onRefused?.(err); });
}

function savePunch(kind, entry, atMs, place, reason) {
  const id = `lab_${entry.localId}_${kind}`;
  const at = place.gps === 'ok'
    ? { lat: place.lat, lng: place.lng, accuracyM: place.accuracyM, address: place.address || '', ...(place.miles != null ? { jobMiles: Math.round(place.miles * 100) / 100 } : {}) }
    : {};
  send(setDoc(doc(db, 'companies', S.profile.companyId, 'clockPunches', id), {
    companyId: S.profile.companyId, workerUid: S.user.uid, laborLocalId: entry.localId, estimateLocalId: entry.estimateLocalId,
    kind, atMs, gps: place.gps, reason: reason.slice(0, 300), createdAt: serverTimestamp(), ...at,
  }));
}

// ---------------- the questions ----------------
/** Shows a question and waits for a choice. A choice with ask: true needs a few words typed first. Resolves null on Cancel. */
function question(title, text, choices) {
  return new Promise((done) => {
    $ask.innerHTML = `<h1>${esc(title)}</h1><p>${esc(text)}</p><div class="choices">
      ${choices.map((c, i) => `<button class="plain" data-i="${i}">${esc(c.label)}</button>`).join('')}</div>
      <form hidden><label class="field">Tell the office what's going on<textarea rows="3" maxlength="280" required></textarea></label>
      <button class="big">Send and continue</button></form>
      <button class="link" data-cancel>Cancel</button>`;
    const finish = (v) => { $ask.oncancel = null; $ask.close(); done(v); };
    const form = $ask.querySelector('form');
    $ask.querySelectorAll('[data-i]').forEach((b) => b.addEventListener('click', () => {
      const c = choices[b.dataset.i];
      if (!c.ask) { finish(c); return; }
      $ask.querySelector('.choices').hidden = true;
      form.hidden = false;
      form.querySelector('textarea').focus();
    }));
    form.addEventListener('submit', (ev) => {
      ev.preventDefault();
      const typed = form.querySelector('textarea').value.trim();
      if (typed) finish({ reason: typed });
    });
    $ask.querySelector('[data-cancel]').addEventListener('click', () => finish(null));
    $ask.oncancel = (ev) => { ev.preventDefault(); finish(null); };
    $ask.showModal();
  });
}

const OTHER = { label: 'Something else', ask: true };
const said = (reason) => ({ label: reason, reason });

/** Finds the phone and compares it with the job ('switch': the one they're going to). Returns { place, reason }, or null when they backed out. */
async function checkPlace(kind, job) {
  for (;;) {
    S.busy = 'Checking where you are…'; render();
    // eslint-disable-next-line no-await-in-loop
    const here = await whereAmI();
    if (here.gps !== 'ok') {
      S.busy = 'Waiting on your answer…'; render();
      const blocked = here.gps === 'denied';
      // eslint-disable-next-line no-await-in-loop
      const answer = await question(
        blocked ? 'Location is blocked' : 'Can\'t find your location',
        blocked ? 'Turn on location for this page in your phone\'s settings, then try again. You can go on without it, but the office will see that.'
          : 'This can happen in a basement or with no signal. Step outside and try again, or go on without it. The office will see that.',
        [{ label: 'Try again', retry: true }, said(blocked ? 'I can\'t turn location on' : 'No GPS where I\'m working'), OTHER],
      );
      if (!answer) return null;
      if (answer.retry) continue;
      return { place: here, reason: answer.reason };
    }
    // eslint-disable-next-line no-await-in-loop
    const [address, site] = await Promise.all([addressAt(here), placeOf(job?.jobAddress, S.company, here)]);
    const { miles, away } = siteCheck(here, site);
    const rough = isRough(here);
    const place = { ...here, address: address && rough ? `Near ${address}`.slice(0, 300) : address, miles };
    if (!away) return { place, reason: '' };
    S.busy = 'Waiting on your answer…'; render();
    // eslint-disable-next-line no-await-in-loop
    const answer = await question(
      'Are you at the job?',
      `${address ? `Your phone says it's ${rough ? 'near' : 'at'} ${address}. That's` : 'Your phone says it\'s'} ${formatMiles(miles)} from ${jobTitle(job)}${job.jobAddress ? ` (${job.jobAddress})` : ''}. What's going on?`,
      [
        said('I\'m at the job. The GPS is wrong'),
        ...(kind === 'out' ? [said('I left the job before clocking out')] : [{ label: 'Wrong job. Let me pick again', wrong: true }]),
        ...(kind === 'switch' ? [said('On my way there now')] : []),
        said('Picking up materials'), said('Working somewhere else for this job'), said('The job\'s address is wrong'), OTHER,
      ],
    );
    if (!answer || answer.wrong) return null;
    return { place, reason: answer.reason };
  }
}

// ---------------- clocking ----------------
const workerName = () => (S.profile.displayName || S.user.displayName || S.user.email || 'Crew').trim().slice(0, 120);

function newEntry(job, task, atMs) {
  return {
    companyId: S.profile.companyId, updatedByUid: S.user.uid, localId: newLocalId(), estimateLocalId: job.localId, workerUid: S.user.uid,
    workerName: workerName(),
    startedAtMs: atMs, endedAtMs: 0, note: task, clientUpdatedAtMs: Date.now(), createdAt: serverTimestamp(), updatedAt: serverTimestamp(),
  };
}

/** Minutes picked from the old lunch list before lunch became a punch. Still comes out, so nobody's lunch is lost. */
const pickedLunch = (entry, atMs) => {
  const minutes = draft().id === entry.localId ? draft().lunch || 0 : 0;
  return minutes * 60000 < atMs - entry.startedAtMs ? minutes : 0;
};

/** What ends this punch, with the details typed so far. [toLunch]: the punch itself is the lunch, so none is taken out. */
function closing(entry, atMs, toLunch = false) {
  const { details = '' } = draft().id === entry.localId ? draft() : {};
  const task = taskOf(entry);
  const lunch = toLunch ? 0 : pickedLunch(entry, atMs);
  return {
    endedAtMs: Math.max(atMs, entry.startedAtMs), note: [task, details.trim()].filter(Boolean).join(' — ').slice(0, 500),
    ...(lunch > 0 ? { breakMinutes: lunch } : {}), updatedByUid: S.user.uid, clientUpdatedAtMs: Date.now(), updatedAt: serverTimestamp(),
  };
}

/**
 * The job at the address typed. Someone may have it in the list already, quoted or not, so a match is offered before a
 * second one is made. isNew: it's saved to the list along with the punch. Null when nothing's typed or they backed out.
 */
async function typedJob() {
  const { newName = '', newAddress = '' } = draft();
  const clientName = newName.trim().slice(0, 120);
  const jobAddress = newAddress.trim().slice(0, 300);
  if (!clientName && !jobAddress) { toast('Type the job\'s address.'); document.getElementById('newAddress')?.focus(); return null; }
  const name = clientName || streetOf(jobAddress);
  const same = sameTmJob(S.jobs, name, jobAddress);
  if (same) return same;
  const there = jobsAtAddress(S.jobs, jobAddress);
  if (there.length) {
    const answer = await question('That address is already in the list', 'Is it one of these?', [...there.map((job) => ({ label: jobTitle(job), job })), { label: 'No, it\'s a different job' }]);
    if (!answer) return null;
    if (answer.job) return answer.job;
  }
  return { isNew: true, localId: newLocalId(), projectTitle: TM_TITLE + name, clientName, jobAddress };
}

const pickedJob = () => (S.pickedJob === NEW_JOB ? typedJob() : jobFor(S.pickedJob));

const estimateDoc = (id) => doc(db, 'companies', S.profile.companyId, 'estimates', `est_${id}`);
const jobRecord = (job, atMs) => ({
  companyId: S.profile.companyId, updatedByUid: S.user.uid, updatedByName: workerName(), localId: job.localId,
  clientName: job.clientName || '', projectTitle: job.projectTitle, jobAddress: job.jobAddress,
  scopeNotes: '', proposalScopeNarrative: '', archived: false, status: 'won_in_progress', approvedAtMs: atMs,
  clientUpdatedAtMs: Date.now(), createdAt: serverTimestamp(), updatedAt: serverTimestamp(),
});

/** The first office or yard punch anybody makes. On its own, not with the punch: if someone else just made it this is refused, and that's fine. */
function saveOffJob(job) {
  if (offJob(job.localId) && !S.offJobsSaved.includes(job.localId)) send(setDoc(estimateDoc(job.localId), jobRecord(job, OFFICE_SINCE)));
}

/** Same as a time and material job started from the phone app's clock. The address is only ever what they typed: GPS can be a few doors off. */
function saveNewJob(batch, job, atMs) {
  if (!job.isNew) return;
  batch.set(estimateDoc(job.localId), jobRecord(job, atMs));
  S.pickedJob = job.localId;
  saveDraft({ newName: '', newAddress: '' });
}

const laborDoc = (id) => doc(db, 'companies', S.profile.companyId, 'laborEntries', id);
const jobOf = (entry) => jobFor(entry.estimateLocalId);

async function clockIn(job, task) {
  if (S.busy || running()) return;
  const atMs = Date.now();
  try {
    const checked = await checkPlace('in', job);
    if (!checked || running()) return;
    const entry = newEntry(job, task, atMs);
    saveOffJob(job);
    const batch = writeBatch(db);
    saveNewJob(batch, job, atMs);
    batch.set(laborDoc(`lab_${entry.localId}`), entry);
    send(batch.commit(), (err) => toast(`Clock in didn't save. ${problemText(err)}`));
    savePunch('in', entry, atMs, checked.place, checked.reason);
    saveDraft({ details: '', lunch: 0, id: entry.localId, lunchId: 0 });
    toast(`Clocked in at ${time(atMs)}.`);
  } finally { S.busy = ''; render(); }
}

/** [toLunch]: the same clock out, but the page waits on "Back from lunch" for the same job and task. */
async function clockOut(entry, toLunch = false) {
  if (S.busy) return;
  const atMs = Date.now();
  try {
    const checked = await checkPlace('out', jobOf(entry));
    if (!checked) return;
    send(updateDoc(laborDoc(entry._id), closing(entry, atMs, toLunch)), (err) => toast(`${toLunch ? 'Lunch' : 'Clock out'} didn't save. ${problemText(err)}`));
    savePunch('out', entry, atMs, checked.place, toLunch ? [LUNCH, checked.reason].filter(Boolean).join('. ') : checked.reason);
    saveDraft({ details: '', lunch: 0, id: 0, lunchId: toLunch ? entry.localId : 0, lunchTask: toLunch ? taskOf(entry) : '' });
    toast(toLunch ? `Lunch started at ${time(atMs)}. You're off the clock.` : `Clocked out at ${time(atMs)}.`);
  } finally { S.busy = ''; render(); }
}

/** Ends the running punch and starts one on another job at the same moment, so no time falls between them. */
async function switchJob(entry, job, task) {
  if (S.busy) return;
  const atMs = Date.now();
  const end = closing(entry, atMs);
  try {
    const checked = await checkPlace('switch', job);
    if (!checked) return;
    const { place, reason } = checked;
    // One spot for both records, so the job they left gets its own distance and the office sees why it's far
    const left = place.gps === 'ok' ? siteCheck(place, await placeOf(jobOf(entry)?.jobAddress, S.company, place)) : null;
    if (running()?._id !== entry._id) return;
    const next = newEntry(job, task, atMs);
    saveOffJob(job);
    // Together, so a lost signal can't leave them on two jobs or none
    const batch = writeBatch(db);
    saveNewJob(batch, job, atMs);
    batch.update(laborDoc(entry._id), end);
    batch.set(laborDoc(`lab_${next.localId}`), next);
    send(batch.commit(), (err) => toast(`The switch didn't save. ${problemText(err)}`));
    savePunch('in', next, atMs, place, reason);
    savePunch('out', entry, atMs, left ? { ...place, miles: left.miles } : place, left ? (left.away ? `Switched to ${jobTitle(job)}` : '') : reason);
    saveDraft({ details: '', lunch: 0, id: next.localId, lunchId: 0 });
    S.switching = false;
    toast(`Switched to ${jobTitle(job)} at ${time(atMs)}.`);
  } finally { S.busy = ''; render(); }
}

// The boxes that open the camera and the phone's pictures. Outside the page's own area, so they last while the camera is open.
const shotBox = Object.assign(document.createElement('input'), { type: 'file', accept: 'image/*', id: 'shotBox', hidden: true });
shotBox.setAttribute('capture', 'environment');
const pickBox = Object.assign(document.createElement('input'), { type: 'file', accept: 'image/*', multiple: true, id: 'pickBox', hidden: true });
let pictureFor = null;
[shotBox, pickBox].forEach((box) => {
  document.body.append(box);
  box.addEventListener('change', async () => {
    const files = [...box.files];
    box.value = '';
    // The job they were on when they tapped, even if the office moved them while the camera was open
    const entry = pictureFor || running();
    if (!files.length || !entry || !photos) return;
    toast(files.length === 1 ? 'Adding your picture…' : `Adding ${files.length} pictures…`);
    const added = await photos.add(files, { companyId: S.profile.companyId, uid: S.user.uid, name: workerName(), jobId: entry.estimateLocalId, caption: taskOf(entry) });
    const missed = files.length - added;
    toast([added ? `${added === 1 ? 'Picture' : `${added} pictures`} added to ${jobTitle(jobOf(entry))}.` : '',
      missed ? `${missed === 1 ? 'One picture' : `${missed} pictures`} couldn't be opened. Try taking it with the camera.` : ''].filter(Boolean).join(' '));
  });
});

/** Office and yard time have no job for a picture to go on. */
function picturesHtml(entry) {
  if (!photos || offJob(entry.estimateLocalId)) return '';
  const list = photos.today(entry.estimateLocalId);
  return `<div class="pictures"><button class="plain" id="shot">Take a picture</button><button class="plain" id="pickPictures">Add from phone</button></div>
    ${list.length ? `<div class="shots">${list.map((p, i) => `<img src="data:image/jpeg;base64,${esc(p.small)}" alt="Picture ${i + 1}">`).join('')}</div>
    <p class="muted">${list.length === 1 ? '1 picture' : `${list.length} pictures`} added to this job today.${list.some((p) => !p.sent) ? ' Not all sent to the office yet.' : ''}</p>` : ''}`;
}

const SHORTCUT_WAIT = 6000;
/**
 * Does what was picked by holding down the app's icon, once their punches are here. The copy on the phone can be behind (the
 * office may have clocked them out), so it waits a few seconds for the newest, but not when there's no signal.
 */
async function runShortcut() {
  if (!shortcut || !S.ready) return;
  if (!S.user || S.error || (S.profile !== undefined && !S.profile?.companyId)) { shortcut = ''; return; }
  if (!S.entries || !S.jobs || (!punchesCurrent && navigator.onLine && performance.now() < SHORTCUT_WAIT)) return;
  const what = shortcut;
  shortcut = '';
  const entry = running();
  const lunch = atLunch();
  if (what === 'in') {
    if (entry) { toast(`You're already on the clock at ${jobTitle(jobOf(entry))}.`); return; }
    if (lunch && jobOf(lunch)) { clockIn(jobOf(lunch), draft().lunchTask || ''); return; }
    const last = jobFor(S.entries[0]?.estimateLocalId);
    if (!last) return;
    const answer = await question('Clock in', 'Same job as last time?', [{ label: jobTitle(last), last }, { label: 'A different job' }]);
    if (answer?.last) clockIn(last, '');
  } else if (what === 'lunch' || what === 'out') {
    if (entry) clockOut(entry, what === 'lunch');
    else toast(lunch ? 'You\'re at lunch, so you\'re already off the clock.' : 'You\'re not on the clock.');
  }
}
if (shortcut) setTimeout(runShortcut, SHORTCUT_WAIT + 100);

// ---------------- screens ----------------
function signInHtml() {
  const isNew = S.newLogin;
  return `${installHtml()}<h1>${isNew ? 'Make a login' : 'Clock in to your job'}</h1>
  <p>${isNew ? 'You only do this once. Next you\'ll need the code from the office.' : 'Sign in to start. First time? Make a login.'}</p>
  <form id="login">
    ${isNew ? '<label class="field">Your name<input type="text" id="loginName" maxlength="120" autocomplete="name" required></label>' : ''}
    <label class="field">Email<input type="email" id="loginEmail" maxlength="200" autocomplete="username" required></label>
    <label class="field">Password<input type="password" id="loginPassword" ${isNew ? 'minlength="6" autocomplete="new-password"' : 'autocomplete="current-password"'} required></label>
    ${isNew ? '<p class="muted">At least 6 characters.</p>' : ''}
    <p class="err" id="err" role="alert"></p>
    <button class="big">${isNew ? 'Make my login' : 'Sign in'}</button></form>
  <button class="big plain" id="loginSwitch">${isNew ? 'I already have a login' : 'First time? Make a login'}</button>
  ${isNew ? '' : '<button class="link" id="forgot">Forgot password</button>'}
  ${googleWorks(phone) ? '<button class="big plain" id="signIn">Sign in with Google</button>' : isNew ? '' : '<p class="muted">Used Google to sign in before? Type that same email and tap "Forgot password" to set a password.</p>'}`;
}

const joinHtml = () => `<h1>Join your crew</h1><p>Signed in as ${esc(S.user.email || S.user.displayName)}.</p>
  <form id="join"><label class="field">6-character code from the office
  <input type="text" id="inviteCode" maxlength="8" autocomplete="off" autocapitalize="characters" required></label>
  <button class="big">Join</button><p class="err" id="err" role="alert"></p></form>`;

function weekHtml() {
  const start = weekStart(Date.now());
  const mine = S.entries.filter((e) => e.startedAtMs >= start && e.endedAtMs > 0);
  if (!mine.length) return '<h2>My week</h2><p class="muted">No finished hours yet this week.</p>';
  const title = (id) => jobTitle(jobFor(id));
  return `<h2>My week</h2><table>${mine.map((e) => `<tr><td>${day(e.startedAtMs)}, ${time(e.startedAtMs)} to ${time(e.endedAtMs)}
      <div class="muted">${esc(title(e.estimateLocalId))}${e.breakMinutes ? `, ${e.breakMinutes} min lunch` : ''}</div></td><td>${laborHours(e).toFixed(2)} h</td></tr>`).join('')}
    <tr class="total"><td>Total since Sunday</td><td>${mine.reduce((a, e) => a + laborHours(e), 0).toFixed(2)} h</td></tr></table>`;
}

function onClockHtml(entry) {
  const job = jobOf(entry);
  const d = draft().id === entry.localId ? draft() : {};
  const picked = pickedLunch(entry, Date.now());
  return `<p class="muted">On the clock since ${day(entry.startedAtMs)}, ${time(entry.startedAtMs)}</p>
    <h1>${esc(jobTitle(job))}</h1>${job?.jobAddress ? `<p class="muted">${esc(job.jobAddress)}</p>` : ''}
    <div class="timer" id="timer" role="timer"></div>
    ${picturesHtml(entry)}
    <label class="field">Details: what did you get done?<textarea id="details" rows="4" maxlength="400">${esc(d.details || '')}</textarea></label>
    ${picked ? `<p style="margin-top:12px">You already picked ${picked} minutes of lunch. It comes out when you clock out. <button class="link" id="dropLunch">Take it off</button></p>` : ''}
    <button class="big" id="lunch" ${S.busy ? 'disabled' : ''}>Start lunch</button>
    <button class="big stop" id="out" ${S.busy ? 'disabled' : ''}>${esc(S.busy || 'Clock out')}</button>
    <button class="big plain" id="switch" ${S.busy ? 'disabled' : ''}>Switch job</button>`;
}

function lunchHtml(entry) {
  const job = jobOf(entry);
  return `<p class="muted">Off the clock since ${time(entry.endedAtMs)}</p><h1>At lunch</h1>
    <div class="timer" id="timer" role="timer"></div>
    ${job ? `<button class="big" id="lunchBack" ${S.busy ? 'disabled' : ''}>${esc(S.busy || 'Back from lunch')}</button>
    <p class="muted" style="margin-top:8px">Puts you back on the clock at ${esc(jobTitle(job))}.</p>` : ''}
    <button class="big plain" id="lunchOther" ${S.busy ? 'disabled' : ''}>Back at a different job</button>
    <p class="muted" style="margin-top:12px">Done for the day? You're already clocked out.</p>`;
}

/** The jobs the search box finds: every word typed, in the name, address or client. */
function foundHtml(jobs) {
  const words = S.search.toLowerCase().split(/\s+/).filter(Boolean);
  const found = jobs.filter((j) => { const text = `${jobTitle(j)} ${j.jobAddress || ''} ${j.clientName || ''}`.toLowerCase(); return words.every((w) => text.includes(w)); });
  return found.map((j) => `<button class="plain" data-job="${j.localId}" aria-pressed="${S.pickedJob === j.localId}"><strong>${esc(jobTitle(j))}</strong><small>${esc(j.jobAddress || 'No address on this job')}</small></button>`).join('')
    || `<p class="muted">${jobs.length ? 'No job matches that.' : 'No jobs yet.'} Tap Not in the list to type the address.</p>`;
}
/** What can be picked: everything but the job they're on. */
const jobsToPick = () => S.jobs.filter((j) => j.localId !== running()?.estimateLocalId);

/** The job drop-down. Office, Yard and a job that isn't listed are under it, so they're always one tap. */
function pickHtml() {
  const off = S.busy ? 'disabled' : '';
  const job = jobFor(S.pickedJob);
  const quick = (id, label) => `<button class="plain" data-job="${id}" aria-pressed="${S.pickedJob === id}" ${off}>${label}</button>`;
  return `<button class="plain" id="pick" aria-expanded="${S.picking}" ${off}><span>${job
    ? `<strong>${esc(jobTitle(job))}</strong><small>${esc(job.what ? `${job.what}. Never billed to a customer.` : job.jobAddress || 'No address on this job')}</small>`
    : S.pickedJob === NEW_JOB ? '<strong>A job that isn\'t in the list</strong>' : 'Pick your job'}</span><span aria-hidden="true">${S.picking ? '▴' : '▾'}</span></button>
    ${S.picking ? `<div class="drop"><label>Search by name or address<input type="text" id="jobSearch" maxlength="80" autocomplete="off" enterkeyhint="search" value="${esc(S.search)}"></label>
      <div id="found">${foundHtml(jobsToPick())}</div></div>` : ''}
    <div class="quick">${OFF_JOBS.filter((j) => j.localId !== running()?.estimateLocalId).map((j) => quick(j.localId, j.projectTitle)).join('')}${quick(NEW_JOB, 'Not in the list')}</div>
    <div id="newJob" ${S.pickedJob === NEW_JOB ? '' : 'hidden'}>
      <label class="field">Job address<input type="text" id="newAddress" maxlength="300" autocomplete="off" autocapitalize="words" placeholder="Street, town and state" value="${esc(draft().newAddress || '')}"></label>
      <label class="field">Who is it for? (optional)<input type="text" id="newName" maxlength="120" autocomplete="off" autocapitalize="words" value="${esc(draft().newName || '')}"></label>
      <p class="muted" style="margin-top:8px">It gets saved to the list for next time.</p></div>
    <label class="field">What kind of work? (optional)<select id="task"><option value="">Pick one</option>${TASKS.map((t) => `<option ${draft().task === t ? 'selected' : ''}>${t}</option>`).join('')}</select></label>`;
}

function pickJob(id) {
  Object.assign(S, { pickedJob: id, picking: false, search: '' });
  render();
  // Looked up now so it's on the phone if the signal drops before they clock in
  placeOf(jobFor(id)?.jobAddress, S.company);
  document.getElementById(id === NEW_JOB ? 'newAddress' : 'pick').focus();
}

function switchHtml(entry) {
  return `<h1>Which job are you switching to?</h1>
    <p class="muted">This clocks you out of ${esc(jobTitle(jobOf(entry)))} and into the new job at the same time.</p>
    ${pickHtml()}
    <button class="big" id="switchNow" ${S.busy || !S.pickedJob ? 'disabled' : ''}>${esc(S.busy || 'Switch to this job')}</button>
    <button class="big plain" id="switchBack" ${S.busy ? 'disabled' : ''}>Go back</button>`;
}

function offClockHtml() {
  return `<h1>Which job are you at?</h1>${pickHtml()}
    <button class="big" id="in" ${S.busy || !S.pickedJob ? 'disabled' : ''}>${esc(S.busy || 'Clock in')}</button>
    <p class="muted" style="margin-top:12px">Your location is saved when you clock in and when you clock out, and at no other time.</p>`;
}

function render() {
  document.getElementById('offline').hidden = navigator.onLine;
  document.getElementById('signOutBtn').hidden = !S.user;
  document.getElementById('companyName').textContent = S.company?.name || 'JobSite Clock';
  if (!S.ready) return;
  // Typing in a box shouldn't lose its place when the office's data moves underneath
  const active = ['details', 'newName', 'newAddress', 'jobSearch'].includes(document.activeElement?.id) ? document.activeElement : null;
  const typingIn = active?.id;
  const caret = active ? [active.selectionStart, active.selectionEnd] : null;
  if (document.activeElement?.id === 'inviteCode' && S.profile === null) return;
  // The Install button showing up shouldn't wipe out a login someone is typing
  if (!S.user && [...$app.querySelectorAll('#login input')].some((i) => i.value || i === document.activeElement)) return;
  if (!S.user) $app.innerHTML = signInHtml();
  else if (S.error) $app.innerHTML = `<p class="err">${esc(S.error)}</p><button class="big" id="reload">Try again</button>`;
  else if (S.profile !== undefined && !S.profile?.companyId) $app.innerHTML = joinHtml();
  else if (!S.profile || !S.entries || !S.jobs) $app.innerHTML = `<p class="center">${navigator.onLine ? 'Loading…' : 'Open this once with signal so it can load your jobs.'}</p>`;
  else {
    const entry = running();
    const lunch = atLunch();
    if (!entry) S.switching = false;
    $app.innerHTML = `${lunch ? lunchHtml(lunch) : !entry ? offClockHtml() : S.switching ? switchHtml(entry) : onClockHtml(entry)}
      ${S.unsent ? '<p class="muted" role="status">Saved on this phone. Not sent to the office yet.</p>' : ''}<div class="after">${installHtml()}</div>${weekHtml()}
      <p class="muted" style="margin-top:20px">Forgot to clock in or out, or to punch lunch? Tell the office and they'll fix it.<br>Addresses © <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">OpenStreetMap</a> contributors</p>`;
  }
  if (caret) { const box = document.getElementById(typingIn); box?.focus({ preventScroll: true }); box?.setSelectionRange(...caret); }
  tick();
  runShortcut();
}

function tick() {
  const el = document.getElementById('timer');
  const since = running()?.startedAtMs || atLunch()?.endedAtMs;
  if (!el || !since) return;
  const s = Math.max(0, Math.floor((Date.now() - since) / 1000));
  el.textContent = [Math.floor(s / 3600), Math.floor(s / 60) % 60, s % 60].map((n) => String(n).padStart(2, '0')).join(':');
}
setInterval(tick, 1000);

$app.addEventListener('click', async (ev) => {
  const button = ev.target.closest('button');
  const id = button?.id;
  if (button?.dataset.job) pickJob(button.dataset.job === NEW_JOB ? NEW_JOB : Number(button.dataset.job));
  else if (id === 'signIn') {
    try { await signInWithPopup(auth, new GoogleAuthProvider()); } catch (err) { const e = document.getElementById('err'); if (e) e.textContent = problemText(err); }
  } else if (id === 'loginSwitch') {
    const email = document.getElementById('loginEmail').value;
    S.newLogin = !S.newLogin;
    $app.innerHTML = ''; render();
    document.getElementById('loginEmail').value = email;
  } else if (id === 'forgot') {
    const email = document.getElementById('loginEmail').value.trim();
    const say = (text) => { const e = document.getElementById('err'); if (e) e.textContent = text; };
    if (!email) { say('Type your email first, then tap "Forgot password".'); return; }
    try { await sendPasswordResetEmail(auth, email); say(''); toast('If that email has a login, a reset link is on its way. Check spam too.'); } catch (err) { say(problemText(err)); }
  } else if (id === 'install') { await askToInstall(); render(); }
  else if (id === 'copyLink') {
    try { await navigator.clipboard.writeText(location.origin + location.pathname); toast('Link copied. Paste it in Safari.'); } catch { toast(`Type this in Safari: ${location.host}${location.pathname}`); }
  } else if (id === 'reload') location.reload();
  else if (id === 'in') {
    const job = await pickedJob();
    if (job) clockIn(job, document.getElementById('task').value);
  } else if (id === 'out') { const entry = running(); if (entry) clockOut(entry); }
  else if (id === 'lunch') { const entry = running(); if (entry) clockOut(entry, true); }
  else if (id === 'shot' || id === 'pickPictures') { pictureFor = running(); (id === 'shot' ? shotBox : pickBox).click(); }
  else if (id === 'dropLunch') { saveDraft({ lunch: 0 }); render(); }
  else if (id === 'lunchBack') { const from = atLunch(); if (from && jobOf(from)) clockIn(jobOf(from), draft().lunchTask || ''); }
  else if (id === 'lunchOther') { saveDraft({ lunchId: 0 }); S.pickedJob = null; S.picking = false; render(); window.scrollTo(0, 0); }
  else if (id === 'pick') { S.picking = !S.picking; S.search = ''; render(); }
  else if (id === 'switch') { S.switching = true; S.pickedJob = null; S.picking = false; render(); window.scrollTo(0, 0); }
  else if (id === 'switchBack') { S.switching = false; render(); }
  else if (id === 'switchNow') {
    const entry = running();
    const job = await pickedJob();
    if (entry && job && job.localId === entry.estimateLocalId) toast(`You're already on the clock for ${jobTitle(job)}.`);
    else if (entry && job) switchJob(entry, job, document.getElementById('task').value);
  }
});
$app.addEventListener('change', (ev) => {
  if (ev.target.id === 'newAddress') placeOf(ev.target.value.trim().slice(0, 300), S.company);
  else if (ev.target.id === 'task') saveDraft({ task: ev.target.value });
});
$app.addEventListener('input', (ev) => {
  if (ev.target.id === 'jobSearch') { S.search = ev.target.value; document.getElementById('found').innerHTML = foundHtml(jobsToPick()); }
  else if (ev.target.id === 'details') saveDraft({ details: ev.target.value, id: running()?.localId });
  else if (ev.target.id === 'newName' || ev.target.id === 'newAddress') saveDraft({ [ev.target.id]: ev.target.value });
});
async function logIn(form) {
  const btn = form.querySelector('button');
  const value = (id) => document.getElementById(id)?.value || '';
  const [name, email, password] = [value('loginName').trim(), value('loginEmail').trim(), value('loginPassword')];
  const err = document.getElementById('err');
  if (S.newLogin && !name) { err.textContent = 'Type your name so the office knows whose hours these are.'; return; }
  btn.disabled = true; err.textContent = '';
  try {
    if (S.newLogin) {
      const { user } = await createUserWithEmailAndPassword(auth, email, password);
      await updateProfile(user, { displayName: name });
    } else await signInWithEmailAndPassword(auth, email, password);
  } catch (e) { err.textContent = problemText(e); btn.disabled = false; }
}
$app.addEventListener('submit', async (ev) => {
  if (ev.target.id === 'login') { ev.preventDefault(); logIn(ev.target); return; }
  if (ev.target.id !== 'join') return;
  ev.preventDefault();
  const btn = ev.target.querySelector('button');
  btn.disabled = true;
  try { await joinCompanyWithInvite(db, S.user, document.getElementById('inviteCode').value); listen(S.user); } catch (err) {
    document.getElementById('err').textContent = problemText(err); btn.disabled = false;
  }
});
document.getElementById('signOutBtn').addEventListener('click', () => {
  if ((S.unsent || photos?.unsent()) && !confirm('Some hours or pictures haven\'t been sent to the office yet. Sign out anyway?')) return;
  signOut(auth);
});
window.addEventListener('online', render);
window.addEventListener('offline', render);
watchInstall(render);
onAuthStateChanged(auth, listen);
if ('serviceWorker' in navigator) navigator.serviceWorker.register('sw.js').catch((err) => console.warn(err));
