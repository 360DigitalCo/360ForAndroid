/* Touch controls for the Space Glider games. Every game reads window keydown/keyup (e.key), so the pad just sends
   those events: a floating stick for the arrow keys, FIRE (Space), DASH (K), PAUSE (P) and OK (Enter). */
(function () {
  'use strict';
  if (window.__gt) return; window.__gt = true;
  var held = {};
  function key(k, down) {
    if (!!held[k] === down) return;
    held[k] = down;
    var ev;
    try { ev = new KeyboardEvent(down ? 'keydown' : 'keyup', { key: k, bubbles: true, cancelable: true }); } catch (e) { return; }
    document.dispatchEvent(ev);
  }
  function tap(k) { key(k, true); setTimeout(function () { key(k, false); }, 60); }

  var css = document.createElement('style');
  css.textContent =
    'html,body{touch-action:none;-webkit-user-select:none;user-select:none;-webkit-touch-callout:none;overscroll-behavior:none}' +
    '#gt{position:fixed;inset:0;z-index:2147483000;pointer-events:none;font-family:system-ui,sans-serif}' +
    '#gt .zone{position:absolute;left:0;bottom:0;width:46%;height:70%;pointer-events:auto;touch-action:none}' +
    '#gt .base{position:absolute;width:120px;height:120px;margin:-60px 0 0 -60px;border-radius:50%;border:2px solid #ffffff55;background:#ffffff14;display:none}' +
    '#gt .knob{position:absolute;left:50%;top:50%;width:52px;height:52px;margin:-26px 0 0 -26px;border-radius:50%;background:#ffffff66;border:2px solid #fff}' +
    '#gt .hint{position:absolute;left:5%;bottom:9%;width:110px;height:110px;border-radius:50%;border:2px dashed #ffffff30;display:flex;align-items:center;justify-content:center;color:#ffffff55;font-size:11px;letter-spacing:.1em}' +
    '#gt .btn{position:absolute;pointer-events:auto;touch-action:none;border-radius:50%;display:flex;align-items:center;justify-content:center;color:#fff;font-weight:700;letter-spacing:.06em;border:2px solid #ffffff66;background:#ffffff1c;-webkit-backdrop-filter:blur(2px);backdrop-filter:blur(2px)}' +
    '#gt .btn.on{background:#ffffff55}' +
    '#gt .fire{right:4%;bottom:9%;width:96px;height:96px;font-size:14px;background:#ff4d6d44;border-color:#ff8fa3}' +
    '#gt .dash{right:calc(4% + 108px);bottom:5%;width:64px;height:64px;font-size:11px;background:#38bdf844;border-color:#7dd3fc}' +
    '#gt .small{bottom:8px;width:52px;height:30px;border-radius:15px;font-size:10px}' +
    '#gt .back{left:calc(50% - 86px)}#gt .ok{left:calc(50% - 26px)}#gt .pause{left:calc(50% + 34px)}' +
    '@media (max-height:420px){#gt .fire{width:80px;height:80px}#gt .dash{width:56px;height:56px;right:calc(4% + 92px)}}';
  document.head.appendChild(css);

  var root = document.createElement('div'); root.id = 'gt';
  root.innerHTML = '<div class="hint">MOVE</div><div class="zone"><div class="base"><div class="knob"></div></div></div>' +
    '<div class="btn fire" data-k=" ">FIRE</div><div class="btn dash" data-k="k">DASH</div>' +
    '<div class="btn small back" data-k="Escape">BACK</div><div class="btn small pause" data-k="p">PAUSE</div><div class="btn small ok" data-k="Enter">OK</div>';
  document.body.appendChild(root);
  ['contextmenu', 'selectstart', 'dragstart'].forEach(function (t) { root.addEventListener(t, function (e) { e.preventDefault(); }); });

  /* floating stick */
  var zone = root.querySelector('.zone'), base = root.querySelector('.base'), knob = root.querySelector('.knob'), hint = root.querySelector('.hint');
  var sid = null, ox = 0, oy = 0, R = 52, DEAD = 0.28;
  function stick(x, y) {
    var dx = x - ox, dy = y - oy, d = Math.hypot(dx, dy), m = Math.min(d, R);
    var nx = d ? dx / d : 0, ny = d ? dy / d : 0;
    knob.style.transform = 'translate(' + nx * m + 'px,' + ny * m + 'px)';
    var f = m / R, ax = nx * f, ay = ny * f;
    key('ArrowLeft', ax < -DEAD); key('ArrowRight', ax > DEAD);
    key('ArrowUp', ay < -DEAD); key('ArrowDown', ay > DEAD);
  }
  function release() { sid = null; base.style.display = 'none'; hint.style.opacity = 1; ['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown'].forEach(function (k) { key(k, false); }); }
  zone.addEventListener('pointerdown', function (e) {
    if (sid !== null) return;
    sid = e.pointerId; ox = e.clientX; oy = e.clientY;
    var zr = zone.getBoundingClientRect(); base.style.left = (ox - zr.left) + 'px'; base.style.top = (oy - zr.top) + 'px'; base.style.display = 'block'; hint.style.opacity = 0;
    try { zone.setPointerCapture(sid); } catch (_) { }
    stick(ox, oy); e.preventDefault();
  });
  zone.addEventListener('pointermove', function (e) { if (e.pointerId === sid) { stick(e.clientX, e.clientY); e.preventDefault(); } });
  ['pointerup', 'pointercancel', 'lostpointercapture'].forEach(function (t) { zone.addEventListener(t, function (e) { if (e.pointerId === sid) release(); }); });

  /* buttons: FIRE/DASH are held, PAUSE/OK are taps */
  Array.prototype.forEach.call(root.querySelectorAll('.btn'), function (b) {
    var k = b.getAttribute('data-k'), hold = (k === ' ' || k === 'k'), pid = null;
    b.addEventListener('pointerdown', function (e) {
      if (pid !== null) return; pid = e.pointerId; b.classList.add('on');
      try { b.setPointerCapture(pid); } catch (_) { }
      if (hold) key(k, true); else tap(k);
      e.preventDefault();
    });
    ['pointerup', 'pointercancel', 'lostpointercapture'].forEach(function (t) {
      b.addEventListener(t, function (e) { if (e.pointerId !== pid) return; pid = null; b.classList.remove('on'); if (hold) key(k, false); });
    });
  });

  /* never leave a key stuck when the page is hidden */
  document.addEventListener('visibilitychange', function () { if (document.hidden) { release(); key(' ', false); key('k', false); } });
})();
