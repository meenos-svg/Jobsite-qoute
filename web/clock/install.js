// Getting the clock onto the phone's home screen. Android and computers can do it from a button. iPhones have no button for
// it, so they get the steps. Links opened inside Messenger or Facebook can't be installed at all until they're in a real browser.

/** What kind of phone and browser this is. Takes the browser's details so it can be tested. */
export function phoneKind({ ua = '', standalone = false, touchPoints = 0 } = {}) {
  // An iPad says it's a Mac
  const ios = /iPhone|iPad|iPod/.test(ua) || (/Macintosh/.test(ua) && touchPoints > 1);
  const android = /Android/.test(ua);
  const inApp = !standalone && (/FBAN|FBAV|FB_IAB|Messenger|Instagram/i.test(ua) || (android && /; wv\)/.test(ua)));
  return { ios, android, installed: standalone, inApp };
}

export const phone = typeof window === 'undefined' ? phoneKind() : phoneKind({
  ua: navigator.userAgent,
  standalone: navigator.standalone === true || matchMedia('(display-mode: standalone)').matches,
  touchPoints: navigator.maxTouchPoints,
});

/**
 * Google's sign-in window can't report back to a page on an iPhone's home screen, and Google refuses it inside other
 * apps' browsers. Email and password works in all of them.
 */
export const googleWorks = ({ ios, installed, inApp }) => !inApp && !(ios && installed);

let prompt = null;
let installed = phone.installed;

/** Calls back when the browser says the Install button can be used, and after it's installed. */
export function watchInstall(changed) {
  window.addEventListener('beforeinstallprompt', (ev) => { ev.preventDefault(); prompt = ev; changed(); });
  window.addEventListener('appinstalled', () => { prompt = null; installed = true; changed(); });
}

export async function askToInstall() {
  const p = prompt;
  if (!p) return;
  prompt = null; // Each one works once
  await p.prompt();
  await p.userChoice;
}

/** Opens this page in Chrome from inside another Android app. */
const chromeLink = () => `intent://${location.host}${location.pathname}#Intent;scheme=https;package=com.android.chrome;end`;

export function installHtml() {
  if (installed) return '';
  if (phone.inApp) {
    return `<section class="install"><h2>Open this in ${phone.ios ? 'Safari' : 'Chrome'} first</h2>
      <p>You're inside another app, like Messenger. The clock can't be put on your phone from here.</p>
      ${phone.android ? `<a class="btn" href="${chromeLink()}">Open in Chrome</a>` : `<p>Tap the menu (•••) and choose <strong>Open in browser</strong>. Or copy the link and paste it in Safari.</p>
      <button class="plain" id="copyLink">Copy the link</button>`}</section>`;
  }
  if (prompt) {
    return `<section class="install"><h2>Put the clock on your ${phone.android ? 'phone' : 'computer'}</h2>
      <p>It opens like any other app, even with no signal.</p><button id="install">Install app</button></section>`;
  }
  if (phone.ios) {
    return `<section class="install"><h2>Put the clock on your iPhone first</h2><ol>
      <li>Tap <strong>Share</strong> (the square with an arrow). If you don't see it, tap <strong>•••</strong> first.</li>
      <li>Scroll down and tap <strong>Add to Home Screen</strong>. If you don't see it, tap <strong>View More</strong>.</li>
      <li>Leave <strong>Open as Web App</strong> on if it's there, then tap <strong>Add</strong>.</li>
      <li>Open <strong>Clock</strong> from your home screen and sign in there.</li></ol></section>`;
  }
  if (phone.android) {
    return `<section class="install"><h2>Put the clock on your phone</h2>
      <p>Tap the browser's menu (⋮), then <strong>Add to Home screen</strong> or <strong>Install app</strong>.</p></section>`;
  }
  return '';
}
