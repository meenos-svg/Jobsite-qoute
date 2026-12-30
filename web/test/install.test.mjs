import test from 'node:test';
import assert from 'node:assert/strict';
import { phoneKind, googleWorks } from '../clock/install.js';

const IPHONE = 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_7 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko)';
const SAFARI = `${IPHONE} Version/26.0 Mobile/15E148 Safari/604.1`;
const ANDROID = 'Mozilla/5.0 (Linux; Android 16; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko)';
const google = (details) => googleWorks(phoneKind(details));

test('Google sign-in is offered only where its window can report back', () => {
  assert.equal(google({ ua: SAFARI }), true);
  assert.equal(google({ ua: SAFARI, standalone: true }), false);
  assert.equal(google({ ua: `${ANDROID} Chrome/143.0.0.0 Mobile Safari/537.36` }), true);
  assert.equal(google({ ua: `${ANDROID} Chrome/143.0.0.0 Mobile Safari/537.36`, standalone: true }), true);
  assert.equal(google({ ua: `${IPHONE} Mobile/15E148 [FBAN/MessengerForiOS;FBAV/530.0]` }), false);
  assert.equal(google({ ua: 'Mozilla/5.0 (Linux; Android 16; Pixel 9; wv) AppleWebKit/537.36 Version/4.0 Chrome/143.0.0.0 Mobile Safari/537.36 [FB_IAB/Orca-Android;FBAV/530.0]' }), false);
});

test('an iPad counts as an iPhone, a Mac does not', () => {
  const mac = 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15';
  assert.equal(phoneKind({ ua: mac, touchPoints: 5 }).ios, true);
  assert.equal(phoneKind({ ua: mac }).ios, false);
});
