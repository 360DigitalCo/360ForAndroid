/* Bridge between the native Android touch pad (TheftPad.java) and TheftCity. The game reads K[e.code] keys, a gamepad
   and pointer-lock mouse look; the native stick and look pad feed the same things through window.TCT, which
   make_games.py merges into readInput(). Buttons arrive as the key presses the game already understands.
   There is no HTML overlay any more: every control on screen is a native Android view. */
(function () {
  'use strict';
  if (window.__tct) return; window.__tct = true;
  var T = window.TCT = { mx: 0, my: 0, cx: 0, cy: 0, sprint: false, jump: false };
  function key(code, down) {
    var ch = code.indexOf('Key') === 0 ? code.slice(3).toLowerCase() : code === 'Space' ? ' ' : code;
    try { window.dispatchEvent(new KeyboardEvent(down ? 'keydown' : 'keyup', { code: code, key: ch, bubbles: true, cancelable: true })); } catch (e) {}
  }
  function tap(code) { key(code, true); setTimeout(function () { key(code, false); }, 70); }

  var css = document.createElement('style');
  // Mobile layout. The native pad (TheftPad.java) owns the corners: stick and RUN bottom left, action buttons bottom
  // right, a row of small buttons along the top. The HUD is moved out of their way; sizes are CSS px (= dp here).
  css.textContent = [
    'html,body{touch-action:none;-webkit-user-select:none;user-select:none;-webkit-touch-callout:none;overscroll-behavior:none}',
    ':root{--sl:env(safe-area-inset-left,0px);--sr:env(safe-area-inset-right,0px);--st:env(safe-area-inset-top,0px)}',
    // a full-screen CSS filter and backdrop blur are expensive on phone GPUs
    'canvas#gl{filter:none}.panel{backdrop-filter:none;-webkit-backdrop-filter:none;background:rgba(13,15,19,.78)}',
    '#hints,#chatlog,#chatin,#players,#rank{display:none!important}',
    // top centre
    '#district{top:calc(var(--st) + 6px);font-size:16px;letter-spacing:.12em}#district small{font-size:9px;letter-spacing:.14em}',
    '#clock{top:calc(var(--st) + 36px);font-size:10px}',
    '#nav{top:calc(var(--st) + 52px);font-size:10px;max-width:150px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}',
    // right column, under the top button row
    '#cash{top:calc(var(--st) + 54px);right:calc(var(--sr) + 24px);font-size:20px;padding:3px 10px}',
    '#stars{top:calc(var(--st) + 86px);right:calc(var(--sr) + 24px);font-size:16px}',
    '#hp{top:calc(var(--st) + 112px);right:calc(var(--sr) + 24px);width:110px;height:7px}',
    '#weapon{top:calc(var(--st) + 124px);right:calc(var(--sr) + 24px);font-size:10px;width:160px}',
    // left column: minimap with the mission beside it
    '#mmwrap{left:calc(var(--sl) + 24px);top:calc(var(--st) + 54px);bottom:auto;width:92px;height:92px}#mm{width:92px;height:92px}',
    '#mission{left:calc(var(--sl) + 124px);top:calc(var(--st) + 54px);max-width:calc(50vw - 205px);padding:6px 10px;font-size:10px;line-height:1.45}#mission h3{font-size:15px}',
    // bottom centre
    '#speed{left:50%;right:auto;bottom:4px;transform:translateX(-50%);text-align:center}#speed b{font-size:38px}#speed span{font-size:9px}',
    '#prompt{bottom:58px;font-size:11px;padding:5px 12px;max-width:40vw;text-align:center}',
    '#bark{bottom:92px;font-size:12px;max-width:40vw}',
    '#toast{top:40%;font-size:26px}',
    '#wasted{font-size:14vw}',
    '#dialog{width:min(560px,48vw);bottom:2vh}#dialog b{font-size:20px}#dialog span{font-size:13px}',
    // phone and big map: larger touch targets
    '.pbox{width:96vw;height:92vh}',
    '.tabs button{padding:14px 4px;font-size:10px;letter-spacing:.1em}',
    '.row{font-size:12px;padding:8px 10px}.row button{padding:10px 14px;min-height:40px;font-size:11px}',
    '.pbody{padding:10px 12px}',
    // title screen: fits a landscape phone, scrolls if it has to
    '#intro{overflow:auto;padding:calc(var(--st) + 2px) calc(var(--sr) + 10px) 2px calc(var(--sl) + 10px)}',
    '.ibox{margin:auto;gap:7px;padding:2px;width:min(620px,94vw)}',
    '.ibox.two{flex-direction:row;gap:20px;width:min(740px,94vw);align-items:center}.ibox.two>div.ml,.ibox.two>div.mr{flex:1;min-width:0;display:flex;flex-direction:column;gap:6px}',
    '#logo{font-size:54px}.tag{font-size:10px;letter-spacing:.18em}',
    '.ibox input{font-size:16px;min-height:34px}.ibox input[type=checkbox]{min-height:0}',
    '.big{font-size:20px;padding:6px 14px;min-height:38px}',
    '.keys{font-size:10px;line-height:1.55}',
    '.ibox.two .mr{gap:4px}.ibox.two .mr label{font-size:10px;line-height:1.3}.ibox.two .lbl{font-size:8px;letter-spacing:.12em}.ibox.two .mr>button:not(.big){padding:5px;font-size:13px;min-height:30px}.ibox.two .mr input[type=checkbox]{width:16px;height:16px}',
    '#loading{font-size:24px}'
  ].join('');
  document.head.appendChild(css);

  // the keyboard cheat-sheet on the title screen does not apply on a phone
  try {
    var kk = document.querySelector('#intro .keys');
    if (kk) kk.innerHTML = '<b>LEFT STICK</b> DRIVE / WALK &nbsp; <b>DRAG RIGHT SIDE</b> LOOK &nbsp; <b>RUN</b> SPRINT &nbsp; <b>JUMP</b> HANDBRAKE / JUMP<br><b>ENTER</b> STEAL / ENTER / EXIT &nbsp; <b>ACT</b> START MISSION &nbsp; <b>FIRE</b> / <b>AIM</b> / <b>GUN</b> WEAPONS<br><b>PHONE</b> STORY, GARAGE, ARMORY, TRAVEL &nbsp; <b>MAP</b> &nbsp; <b>PAUSE</b> &nbsp; <b>RESCUE</b> IF STUCK';
  } catch (e) {}
  // two columns so the whole title screen fits a landscape phone: logo and controls left, the form right
  try {
    var ib = document.querySelector('#intro .ibox');
    if (ib && ib.children.length >= 9) {
      var c = [].slice.call(ib.children), L = document.createElement('div'), R = document.createElement('div');
      L.className = 'ml'; R.className = 'mr';
      [c[0], c[7], c[8]].forEach(function (x) { L.appendChild(x); });
      c.slice(1, 7).forEach(function (x) { R.appendChild(x); });
      ib.appendChild(L); ib.appendChild(R); ib.classList.add('two');
    }
  } catch (e) {}

  function setHold(name, on) {
    if (name === 'fire') { try { CMB.fire = on; } catch (e) {} }
    else if (name === 'aim') { try { CMB.aim = on; } catch (e) {} }
    else if (name === 'sprint') T.sprint = on;
  }

  // Called from Java. set(): stick position (-1..1, down is positive) and the look drag since the last call, in CSS px.
  window.TCTN = {
    set: function (mx, my, dx, dy) {
      T.mx = Math.abs(mx) < .1 ? 0 : mx; T.my = Math.abs(my) < .1 ? 0 : my;
      var sens = (typeof G !== 'undefined' && G.sens) || 1;
      T.cx += dx * .0034 * sens; T.cy += dy * .0034 * sens;
    },
    key: function (code, down) { if (code === 'Space') T.jump = down; key(code, down); },
    tap: tap,
    hold: setHold,
    weapon: function () { try { cycleWeapon(1); } catch (e) {} },
    started: function () { try { return !!G.started; } catch (e) { return false; } }
  };
})();
