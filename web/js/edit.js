// Office web app — writes. Each write uses exactly the fields the Firestore rules allow and bumps
// clientUpdatedAtMs so the phone apps pick the change up (newest timestamp wins on the phones).
import {
  doc, getDoc, setDoc, updateDoc, deleteDoc, serverTimestamp, writeBatch, deleteField,
} from 'https://www.gstatic.com/firebasejs/10.14.1/firebase-firestore.js';

const EPOCH_2024_MS = 1704067200000;

/** Same scheme as the phone's UniqueIds: time-based with a random part, never collides across devices. */
export function newLocalId() {
  return (Date.now() - EPOCH_2024_MS) * 1024 + Math.floor(Math.random() * 1024);
}

export const WEB_STATUSES = [
  ['draft', 'Draft'],
  ['proposal_sent', 'Sent'],
  ['completed', 'Completed'],
  ['denied', 'Denied'],
];

/**
 * Joins the signed-in Google account to a company with its 6-character invite code — the same
 * two writes the phone app makes (member record + user profile, in one batch). Joins as crew;
 * an admin can promote the person from the phone app (Account → Team).
 */
export async function joinCompanyWithInvite(db, user, rawCode) {
  const code = String(rawCode || '').trim().toUpperCase().replace(/[^A-Z0-9]/g, '');
  if (!/^[A-Z0-9]{6}$/.test(code)) throw new Error('Enter the 6-character invite code (letters and numbers).');
  const inviteSnap = await getDoc(doc(db, 'companyInvites', code));
  if (!inviteSnap.exists()) throw new Error(`Invite code "${code}" wasn't found. Ask your admin for the latest code (Account → Team in the phone app).`);
  const companyId = String(inviteSnap.data().companyId || '').trim();
  if (!companyId) throw new Error('That invite code isn\'t linked to a company.');
  const displayName = (user.displayName || user.email || 'Office').trim().slice(0, 120);
  const email = (user.email || '').trim().slice(0, 200);
  const userRef = doc(db, 'users', user.uid);
  const existing = await getDoc(userRef);
  const existingCreatedAt = existing.exists() ? existing.data().createdAt : null;
  const batch = writeBatch(db);
  batch.set(doc(db, 'companies', companyId, 'members', user.uid), {
    userId: user.uid, companyId, displayName, email, role: 'member', inviteCodeUsed: code,
    joinedAt: serverTimestamp(), updatedAt: serverTimestamp(),
  });
  batch.set(userRef, {
    userId: user.uid, displayName, email, companyId, role: 'member',
    createdAt: existingCreatedAt || serverTimestamp(), updatedAt: serverTimestamp(),
  });
  try {
    await batch.commit();
  } catch (err) {
    if (String(err?.code || '').includes('permission-denied')) {
      throw new Error('That invite code is no longer active. Ask your admin for the latest code.');
    }
    throw err;
  }
  return inviteSnap.data().companyName || '';
}

export function makeWriter(db, ctx) {
  const companyPath = () => ['companies', ctx.companyId];
  const actor = () => ({ updatedByUid: ctx.uid(), updatedAt: serverTimestamp() });
  const actorName = () => (ctx.displayName() || 'Office').slice(0, 120);

  async function touchEstimate(est, extra = {}) {
    const now = Date.now();
    const payload = { ...extra, ...actor(), updatedByName: actorName(), clientUpdatedAtMs: now };
    await updateDoc(doc(db, ...companyPath(), 'estimates', est._id), payload);
    return { ...extra, updatedByName: payload.updatedByName, clientUpdatedAtMs: now };
  }

  return {
    /** Project details: title, client, address, scope notes. */
    saveDetails: (est, { projectTitle, clientName, jobAddress, scopeNotes }) => touchEstimate(est, {
      projectTitle: projectTitle.slice(0, 200),
      clientName: clientName.slice(0, 200),
      jobAddress: jobAddress.slice(0, 300),
      scopeNotes: scopeNotes.slice(0, 10000),
    }),

    /** A job marked Completed without going through Won counts as won that day. */
    setStatus: (est, status) => touchEstimate(est, {
      status, ...(status === 'completed' && !(est.approvedAtMs > 0) ? { approvedAtMs: Date.now() } : {}),
    }),

    /** A quote that went stale comes back as a draft, because it has to be sent again. */
    restoreStaleQuote: (est) => touchEstimate(est, { status: 'draft', archived: false, archivedAtMs: null }),

    async setLinePrice(est, item, unitMaterialCost) {
      await updateDoc(doc(db, ...companyPath(), 'estimates', est._id, 'lineItems', item._id), { unitMaterialCost, ...actor() });
      item.unitMaterialCost = unitMaterialCost;
    },

    setArchived: (est, archived) => touchEstimate(est, { archived, archivedAtMs: archived ? Date.now() : null }),

    /** Close out and a quote's saved rates live in the admin-only billing doc (keeps the T&M flag as it is). */
    async setBilling(est, { closedOut, lockedRates }, current = {}) {
      const ref = doc(db, ...companyPath(), 'billing', `job_${est.localId}`);
      const now = Date.now();
      const snap = await getDoc(ref);
      if (!snap.exists()) {
        await setDoc(ref, {
          companyId: ctx.companyId,
          estimateLocalId: est.localId,
          timeAndMaterials: !!current.timeAndMaterials,
          closedOut,
          crewCostPerHour: 0,
          clientUpdatedAtMs: now,
          createdAt: serverTimestamp(),
          ...actor(),
        });
      }
      // The published rules only take lockedRates on an update, so a new doc is made without it first
      await updateDoc(ref, { closedOut, lockedRates, clientUpdatedAtMs: now, ...actor() });
      return { ...current, estimateLocalId: est.localId, closedOut, lockedRates };
    },

    /** Add or update a line item, then bump the estimate so every phone refreshes its items. */
    async saveLineItem(est, item, fields) {
      const clean = {
        category: (fields.category || 'General').trim().slice(0, 80) || 'General',
        itemName: (fields.itemName || 'Line item').trim().slice(0, 200) || 'Line item',
        qty: Math.min(1000000, Math.max(0, Number(fields.qty) || 0)),
        unit: (fields.unit || 'each').trim().slice(0, 40) || 'each',
        wastePct: Math.min(200, Math.max(0, Number(fields.wastePct) || 0)),
        unitMaterialCost: Math.min(10000000, Math.max(0, Number(fields.unitMaterialCost) || 0)),
        laborHours: Math.min(100000, Math.max(0, Number(fields.laborHours) || 0)),
        hiddenInClientProposal: !!fields.hiddenInClientProposal,
      };
      const number = String(fields.matchedSkuCode || '').trim().slice(0, 80);
      let saved;
      if (item) {
        await updateDoc(doc(db, ...companyPath(), 'estimates', est._id, 'lineItems', item._id), { ...clean, matchedSkuCode: number || deleteField(), ...actor() });
        saved = { ...item, ...clean, matchedSkuCode: number || null };
      } else {
        const localId = newLocalId();
        const docId = `li_${localId}`;
        const payload = {
          companyId: ctx.companyId,
          estimateLocalId: est.localId,
          localId,
          ...clean,
          ...(number ? { matchedSkuCode: number } : {}),
          confidence: 'medium',
          needsVerification: false,
          verificationNote: '',
          sortOrder: Math.min(10000, Math.max(0, Number(fields.sortOrder) || 0)),
          createdAt: serverTimestamp(),
          ...actor(),
        };
        await setDoc(doc(db, ...companyPath(), 'estimates', est._id, 'lineItems', docId), payload);
        saved = { _id: docId, ...payload };
      }
      const estPatch = await touchEstimate(est);
      return { item: saved, estPatch };
    },

    async deleteLineItem(est, item) {
      await deleteDoc(doc(db, ...companyPath(), 'estimates', est._id, 'lineItems', item._id));
      return touchEstimate(est);
    },

    /** Approve a change order, decline it, or set it back to pending (admins). */
    async setChangeOrderStatus(co, status, items = co.items || []) {
      const now = Date.now();
      const patch = { status, approved_at_ms: status === 'approved' ? now : null, items, clientUpdatedAtMs: now };
      await updateDoc(doc(db, ...companyPath(), 'changeOrders', co._id), { ...patch, ...actor() });
      return patch;
    },

    async saveChangeOrderText(co, { title, reason }) {
      const now = Date.now();
      const patch = { title: title.trim().slice(0, 200) || 'Change Order', reason_note: reason.slice(0, 2000), clientUpdatedAtMs: now };
      await updateDoc(doc(db, ...companyPath(), 'changeOrders', co._id), { ...patch, ...actor() });
      return patch;
    },

    /** Add or update a client. Renaming also updates the name on that client's linked jobs. */
    async saveClient(client, fields, linkedEstimates = []) {
      const now = Date.now();
      const clean = {
        name: (fields.name || '').trim().slice(0, 150) || 'Client',
        companyName: (fields.companyName || '').trim().slice(0, 150),
        phone: (fields.phone || '').trim().slice(0, 40),
        email: (fields.email || '').trim().slice(0, 200),
        address: (fields.address || '').trim().slice(0, 300),
        notes: (fields.notes || '').slice(0, 5000),
      };
      let saved;
      if (client) {
        await updateDoc(doc(db, ...companyPath(), 'clients', client._id), { ...clean, clientUpdatedAtMs: now, ...actor() });
        saved = { ...client, ...clean, clientUpdatedAtMs: now };
      } else {
        const localId = newLocalId();
        const docId = `cli_${localId}`;
        await setDoc(doc(db, ...companyPath(), 'clients', docId), {
          companyId: ctx.companyId, localId, ...clean, clientUpdatedAtMs: now, createdAt: serverTimestamp(), ...actor(),
        });
        saved = { _id: docId, localId, ...clean, clientUpdatedAtMs: now };
      }
      const estPatches = [];
      if (client && clean.name !== client.name) {
        for (const est of linkedEstimates) {
          estPatches.push([est, await touchEstimate(est, { clientName: clean.name })]);
        }
      }
      return { client: saved, estPatches };
    },

    /** The Office job that hours for meetings and shop time go on, made the first time it's needed. */
    async ensureOffice(localId, projectTitle, approvedAtMs) {
      const ref = doc(db, ...companyPath(), 'estimates', `est_${localId}`);
      if ((await getDoc(ref)).exists()) return;
      await setDoc(ref, {
        companyId: ctx.companyId, localId, clientName: '', projectTitle, jobAddress: '', scopeNotes: '', proposalScopeNarrative: '',
        archived: false, status: 'won_in_progress', approvedAtMs, clientUpdatedAtMs: Date.now(), createdAt: serverTimestamp(), ...actor(),
      });
    },

    /** Hours typed in for a worker (admins). */
    async addLabor(fields) {
      const localId = newLocalId();
      const docId = `lab_${localId}`;
      const entry = {
        companyId: ctx.companyId, localId, ...fields, workerName: fields.workerName.trim().slice(0, 120), note: fields.note.slice(0, 500), clientUpdatedAtMs: Date.now(),
      };
      await setDoc(doc(db, ...companyPath(), 'laborEntries', docId), { ...entry, createdAt: serverTimestamp(), ...actor() });
      return { _id: docId, ...entry };
    },

    async saveLabor(entry, fields) {
      const patch = { ...fields, note: fields.note.slice(0, 500), clientUpdatedAtMs: Date.now() };
      // Still running: leave the end alone, or a clock-out that just came in from their phone would be undone
      if (!(patch.endedAtMs > 0)) delete patch.endedAtMs;
      await updateDoc(doc(db, ...companyPath(), 'laborEntries', entry._id), {
        ...patch, breakMinutes: patch.breakMinutes > 0 ? patch.breakMinutes : deleteField(), ...actor(),
      });
      return patch;
    },

    async deleteLabor(entry) {
      await deleteDoc(doc(db, ...companyPath(), 'laborEntries', entry._id));
    },

    async deleteClient(client) {
      await deleteDoc(doc(db, ...companyPath(), 'clients', client._id));
    },

    /** Record money received on an invoice (amount is added, capped at the invoice total). */
    async recordPayment(inv, amount) {
      const total = Number(inv.total) || 0;
      const paid = Math.min(total, (Number(inv.amountPaid) || 0) + Math.max(0, amount));
      return this.setInvoicePaid(inv, paid);
    },

    async setInvoicePaid(inv, paidAmount) {
      const total = Number(inv.total) || 0;
      const now = Date.now();
      const isPaid = total > 0 && paidAmount >= total - 0.005;
      const patch = {
        amountPaid: Math.round(Math.max(0, paidAmount) * 100) / 100,
        paidAtMs: isPaid ? (inv.paidAtMs > 0 ? inv.paidAtMs : now) : 0,
        clientUpdatedAtMs: now,
      };
      await updateDoc(doc(db, ...companyPath(), 'invoices', inv._id), { ...patch, ...actor() });
      return patch;
    },
  };
}
