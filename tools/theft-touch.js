/* Touch controls for TheftCity. The game reads K[e.code] keys, a gamepad, and pointer-lock mouse look; this overlay
   feeds the same things: a left stick (analog move / throttle+steer), drag-to-look on the right, and buttons that send
   the key presses the game already understands. The stick and look values are merged into readInput() by make_games.py
   through window.TCT. */
(function () {
  'use strict';
  if (window.__tct) return; window.__tct = true;
  var T = window.TCT = { mx: 0, my: 0, cx: 0, cy: 0, sprint: false, jump: false };
  function key(code, down) {
    var ch = code.indexOf('Key') === 0 ? code.slice(3).toLowerCase() : code === 'Space' ? ' ' : code === 'Tab' ? 'Tab' : code === 'Enter' ? 'Enter' : code;
    try { window.dispatchEvent(new KeyboardEvent(down ? 'keydown' : 'keyup', { code: code, key: ch, bubbles: true, cancelable: true })); } catch (e) {}
  }
  function tap(code) { key(code, true); setTimeout(function () { key(code, false); }, 70); }

  var css = document.createElement('style');
  css.textContent =
    'html,body{touch-action:none;-webkit-user-select:none;user-select:none;-webkit-touch-callout:none;overscroll-behavior:none}' +
    '#tct{position:fixed;inset:0;z-index:40;pointer-events:none;font-family:system-ui,sans-serif;display:none}' +
    '#tct.on{display:block}' +
    '#tct .look{position:absolute;right:0;top:0;width:55%;height:100%;pointer-events:auto;touch-action:none}' +
    '#tct .stick{position:absolute;left:3%;bottom:8%;width:150px;height:150px;border-radius:50%;border:2px solid #ffffff55;background:#00000033;pointer-events:auto;touch-action:none}' +
    '#tct .knob{position:absolute;left:50%;top:50%;width:64px;height:64px;margin:-32px 0 0 -32px;border-radius:50%;background:#ffffff55;border:2px solid #fff}' +
    '#tct .b{position:absolute;pointer-events:auto;touch-action:none;border-radius:50%;display:flex;align-items:center;justify-content:center;color:#fff;font-weight:700;font-size:11px;letter-spacing:.06em;border:2px solid #ffffff77;background:#00000055}' +
    '#tct .b.on{background:#ffffff66}' +
    '#tct .s{position:absolute;pointer-events:auto;touch-action:none;border-radius:10px;padding:8px 11px;color:#fff;font-weight:700;font-size:11px;letter-spacing:.06em;border:1px solid #ffffff55;background:#00000066}' +
    '#tct .s.on{background:#ffffff55}';
  document.head.appendChild(css);

  var root = document.createElement('div'); root.id = 'tct';
  root.innerHTML =
    '<div class="look"></div><div class="stick"><div class="knob"></div></div>' +
    '<div class="b" data-hold="fire" style="right:3%;bottom:30%;width:92px;height:92px">FIRE</div>' +
    '<div class="b" data-key="Space" style="right:17%;bottom:8%;width:74px;height:74px">JUMP</div>' +
    '<div class="b" data-key="KeyF" style="right:3%;bottom:8%;width:74px;height:74px">ENTER</div>' +
    '<div class="b" data-key="KeyE" style="right:27%;bottom:26%;width:62px;height:62px">ACT</div>' +
    '<div class="b" data-hold="sprint" style="left:20%;bottom:28%;width:62px;height:62px">RUN</div>' +
    '<div class="b" data-hold="aim" style="right:20%;bottom:44%;width:58px;height:58px">AIM</div>' +
    '<div class="s" data-key="Tab" style="left:3%;top:3%">PHONE</div>' +
    '<div class="s" data-key="KeyM" style="left:calc(3% + 78px);top:3%">MAP</div>' +
    '<div class="s" data-key="KeyC" style="left:calc(3% + 138px);top:3%">CAM</div>' +
    '<div class="s" data-key="KeyH" style="left:calc(3% + 196px);top:3%">HORN</div>' +
    '<div class="s" data-key="KeyR" style="right:3%;top:3%">RESCUE</div>' +
    '<div class="s" data-key="KeyX" style="right:calc(3% + 84px);top:3%">ROLL</div>' +
    '<div class="s" data-fn="weapon" style="right:calc(3% + 148px);top:3%">GUN</div>' +
    '<div class="s" data-key="Enter" style="right:calc(3% + 204px);top:3%">OK</div>';
  document.body.appendChild(root);

  // stick
  var st = root.querySelector('.stick'), kn = root.querySelector('.knob'), sid = null, R = 56;
  function sm(e) {
    var r = st.getBoundingClientRect(), dx = e.clientX - (r.left + r.width / 2), dy = e.clientY - (r.top + r.height / 2), d = Math.hypot(dx, dy);
    if (d > R) { dx *= R / d; dy *= R / d; }
    kn.style.transform = 'translate(' + dx + 'px,' + dy + 'px)';
    var x = dx / R, y = dy / R;
    T.mx = Math.abs(x) < .1 ? 0 : x; T.my = Math.abs(y) < .1 ? 0 : y;
  }
  function se(e) { if (e.pointerId !== sid) return; sid = null; T.mx = T.my = 0; kn.style.transform = ''; }
  st.addEventListener('pointerdown', function (e) { e.preventDefault(); if (sid !== null) return; sid = e.pointerId; st.setPointerCapture(sid); sm(e); });
  st.addEventListener('pointermove', function (e) { if (e.pointerId === sid) sm(e); });
  st.addEventListener('pointerup', se); st.addEventListener('pointercancel', se);

  // drag to look
  var lk = root.querySelector('.look'), lid = null, lx = 0, ly = 0;
  lk.addEventListener('pointerdown', function (e) { e.preventDefault(); if (lid !== null) return; lid = e.pointerId; lk.setPointerCapture(lid); lx = e.clientX; ly = e.clientY; });
  lk.addEventListener('pointermove', function (e) {
    if (e.pointerId !== lid) return;
    var sens = (typeof G !== 'undefined' && G.sens) || 1;
    T.cx += (e.clientX - lx) * .0034 * sens; T.cy += (e.clientY - ly) * .0034 * sens; lx = e.clientX; ly = e.clientY;
  });
  function le(e) { if (e.pointerId === lid) lid = null; }
  lk.addEventListener('pointerup', le); lk.addEventListener('pointercancel', le);

  // buttons
  function setHold(name, on) {
    if (name === 'fire') { try { CMB.fire = on; } catch (e) {} }
    else if (name === 'aim') { try { CMB.aim = on; } catch (e) {} }
    else if (name === 'sprint') T.sprint = on;
  }
  [].forEach.call(root.querySelectorAll('.b,.s'), function (el) {
    var k = el.getAttribute('data-key'), h = el.getAttribute('data-hold'), f = el.getAttribute('data-fn');
    el.addEventListener('pointerdown', function (e) {
      e.preventDefault(); el.classList.add('on');
      try { el.setPointerCapture(e.pointerId); } catch (x) {}
      if (h) setHold(h, true);
      else if (f === 'weapon') { try { cycleWeapon(1); } catch (x) {} }
      else if (k === 'Space') { T.jump = true; key('Space', true); }
      else if (k) tap(k);
    });
    function up() {
      el.classList.remove('on');
      if (h) setHold(h, false);
      else if (k === 'Space') { T.jump = false; key('Space', false); }
    }
    el.addEventListener('pointerup', up); el.addEventListener('pointercancel', up);
  });

  // show the pad once the game is running
  setInterval(function () {
    var on = false;
    try { on = !!G.started; } catch (e) {}
    root.classList.toggle('on', on);
  }, 400);
})();
