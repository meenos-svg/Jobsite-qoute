import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

// The page loads Firebase from the web, which node can't, so that import comes out. Nothing tested here uses it.
const src = readFileSync(new URL('../clock/photos.js', import.meta.url), 'utf8').replace(/^import \{[\s\S]*?from '[^']+';/m, '');
const { fit, photoRecord, addedToday } = await import(`data:text/javascript,${encodeURIComponent(src)}`);

const row = { id: 'pho_1', companyId: 'co', uid: 'mike', name: 'Mike', jobId: 7, caption: 'Framing', small: 'abc', width: 1024, height: 768, bytes: 9, atMs: Date.UTC(2026, 11, 31, 17) };

test('pictures shrink to fit and never grow', () => {
  assert.deepEqual(fit(4032, 3024, 1024), [1024, 768]);
  assert.deepEqual(fit(3024, 4032, 1024), [768, 1024]);
  assert.deepEqual(fit(300, 200, 1024), [300, 200]);
});

test('the record has every field the Firestore rules ask for, and no others', () => {
  const rules = readFileSync(new URL('../../firestore.rules', import.meta.url), 'utf8');
  const wanted = rules.match(/match \/jobPhotos\/[\s\S]*?hasAll\(\[([\s\S]*?)\]\)/)[1].match(/\w+/g);
  assert.deepEqual([...Object.keys(photoRecord(row)), 'createdAt', 'updatedAt'].sort(), wanted.sort());
  assert.equal(photoRecord(row).storagePath, 'companies/co/jobs/job_7/photos/pho_1.jpg');
});

test('only my pictures from today on this job are shown', () => {
  const rows = [{ ...row, id: 'b', atMs: row.atMs + 5 }, row, { ...row, uid: 'ann' }, { ...row, jobId: 8 }, { ...row, atMs: row.atMs - 86400000 }];
  assert.deepEqual(addedToday(rows, 'mike', 7, row.atMs).map((r) => r.id), ['pho_1', 'b']);
});
