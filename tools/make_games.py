#!/usr/bin/env python3
"""Builds the offline copies of the Space Glider games bundled in app/src/main/assets/games.

Usage: python3 tools/make_games.py /path/to/360DigitalCo/360

Each game is taken from the website repo (games/*.html), stripped of the website chrome (sidebar, custom cursor,
site scripts and stylesheets that only exist on 360-search.com) and given touch controls (tools/game-touch.js).
"""
import re, sys, os, json

SRC = sys.argv[1] if len(sys.argv) > 1 else '../360'
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, '..', 'app', 'src', 'main', 'assets', 'games')
GAMES = [
    ('spaceglider',  'games/spaceGlider.html',             'Space Glider',            'The original. Dodge, shoot and upgrade your way through the waves.'),
    ('remastered',   'games/SpaceGlider-Remastered.html',  'Space Glider Remastered', 'Sharper pixels, new upgrades and the online leaderboard.'),
    ('spaceglider2', 'games/SpaceGlider2.html',            'Space Glider 2',          'Campaign, open world and bosses.'),
    ('drift',        'games/360Drift.html',                '360 Drift',               '3D drift racing. Plays in either orientation.'),
    ('theftcity',    'games/TheftCity.html',               'TheftCity',               'Open-world crime sandbox: steal cars, take missions, ride the subway. Heavy: needs a recent phone.'),
]
# games that bring their own touch controls and layout (no pad, no landscape lock)
OWN_TOUCH = {'drift'}
touch = open(os.path.join(HERE, 'game-touch.js'), encoding='utf8').read()
theft_touch = open(os.path.join(HERE, 'theft-touch.js'), encoding='utf8').read()
os.makedirs(OUT, exist_ok=True)
index = []
for slug, path, title, blurb in GAMES:
    own = slug in OWN_TOUCH
    s = open(os.path.join(SRC, path), encoding='utf8').read()
    # site scripts / styles / icons / manifest (absolute or relative paths; the Supabase CDN script stays for leaderboards)
    s = re.sub(r'<script\b[^>]*\bsrc="(?!https?://)[^"]*"[^>]*>\s*</script>', '', s, flags=re.I)
    s = re.sub(r'<link\b[^>]*\bhref="(?!https?://)[^"]*"[^>]*>', '', s, flags=re.I)
    stub = ('<script>(function(){if(window.supabase)return;function ch(){return new Proxy(function(){},{get:function(_,k){if(k==="then")return function(r){r({data:null,error:{message:"offline"}})};return ch()},apply:function(){return ch()}})}'
            'window.supabase={createClient:function(){return ch()}};})();</script>')
    s = re.sub(r'(<script\b[^>]*supabase-js[^>]*></script>)', lambda m: m.group(1) + stub, s, count=1)   # offline: leaderboard/presence calls fail quietly
    s = re.sub(r'<link\b[^>]*fonts\.(?:googleapis|gstatic)\.com[^>]*>', '', s, flags=re.I)   # no Google fonts: the games fall back to system fonts
    three = os.path.join(HERE, 'vendor', 'three.r128.min.js')
    if 'three.js/r128/three.min.js' in s:
        s = re.sub(r'<script src="https://cdnjs\.cloudflare\.com/ajax/libs/three\.js/r128/three\.min\.js"></script>', lambda m: '<script>' + open(three, encoding='utf8').read().replace('</script', '<\\/script') + '</script>', s, count=1)   # offline
    s = re.sub(r'<link\b[^>]*rel="canonical"[^>]*>', '', s, flags=re.I)
    # website chrome that sits in front of the game
    b = re.search(r'<body[^>]*>', s, re.I) if not own else None
    g = re.search(r'<div id="(?:game-wrapper|gw)"', s)
    if b and g and g.start() > b.end():
        s = s[:b.end()] + '\n' + s[g.start():]
    s = re.sub(r'<script[^>]*src="[^"]*mobile-nav[^"]*"[^>]*></script>', '', s)
    # The website file declares pushPresence() twice; the leftover WebSocket version (uses an undefined netChannel)
    # wins over the REST one and throws every second. Drop the leftover.
    s = re.sub(r'function pushPresence\(\) \{\s*if \(!netChannel \|\| !player\) return;.*?\n\}\n', '', s, count=1, flags=re.S)
    if slug == 'drift':
        # steering joystick (analog) in place of the two arrow buttons; the buttons stay in the DOM but hidden
        s = s.replace('#tl{left:14px;bottom:26px}#tr{left:104px;bottom:26px}',
            '#tl,#tr{display:none!important}'
            '#js{position:absolute;left:14px;bottom:26px;width:140px;height:140px;border-radius:50%;pointer-events:auto;touch-action:none;'
            'background:rgba(0,0,0,.28);border:1px solid rgba(255,255,255,.4)}'
            '#js:before{content:"";position:absolute;left:14px;right:14px;top:50%;height:1px;background:rgba(255,255,255,.18)}'
            '#jk{position:absolute;left:50%;top:50%;width:58px;height:58px;margin:-29px 0 0 -29px;border-radius:50%;'
            'background:rgba(255,255,255,.34);border:2px solid rgba(255,255,255,.85);will-change:transform}', 1)
        s = s.replace('<button id="tl">', '<div id="js"><div id="jk"></div></div><button id="tl">', 1)
        s = s.replace('const keys={};const touch={l:0,r:0,g:0,b:0,h:0};', 'const keys={};const touch={l:0,r:0,g:0,b:0,h:0,a:0};', 1)
        s = s.replace('s+=touch.l-touch.r;', 's+=touch.l-touch.r+touch.a;', 1)
        joy = ('(function(){var js=document.getElementById("js"),jk=document.getElementById("jk");if(!js)return;var id=null,R=48;'
               'function mv(e){var r=js.getBoundingClientRect(),dx=e.clientX-(r.left+r.width/2),dy=e.clientY-(r.top+r.height/2),d=Math.hypot(dx,dy);'
               'if(d>R){dx*=R/d;dy*=R/d}jk.style.transform="translate("+dx+"px,"+dy+"px)";'
               'var v=dx/R;touch.a=Math.abs(v)<.08?0:-Math.sign(v)*Math.min(1,(Math.abs(v)-.08)/.8)}'
               'function end(e){if(e.pointerId!==id)return;id=null;touch.a=0;jk.style.transform="";}'
               'js.addEventListener("pointerdown",function(e){e.preventDefault();if(id!==null)return;id=e.pointerId;js.setPointerCapture(id);mv(e)});'
               'js.addEventListener("pointermove",function(e){if(e.pointerId===id)mv(e)});'
               'js.addEventListener("pointerup",end);js.addEventListener("pointercancel",end);})();')
        s = s.replace('bindTouch();\n', 'bindTouch();\n' + joy + '\n', 1)
    if own:
        open(os.path.join(OUT, slug + '.html'), 'w', encoding='utf8').write(s)
        index.append({'slug': slug, 'title': title, 'blurb': blurb, 'bytes': len(s), 'orient': 'any'})
        continue
    meta = '<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover">'
    s = re.sub(r'<meta\s+name="viewport"[^>]*>', '', s, flags=re.I)
    s = s.replace('<head>', '<head>' + meta, 1) if '<head>' in s else meta + s
    fit = '<style>html,body{margin:0;width:100%;height:100%;overflow:hidden;background:#050814}#game-wrapper,#gw{max-width:100vw!important;max-height:100vh!important}</style>'
    s = s.replace('</head>', fit + '</head>', 1)
    # the website's theme script normally sets dark mode and the text colour; do it here
    s = re.sub(r'<body(?![^>]*class=)', '<body class="dark"', s, count=1)
    s = s.replace('</style></head>', 'body{color:#e0e4ff}</style></head>', 1)
    if slug == 'theftcity':
        # merge the stick / look values into the game's own input reader
        a = 'IN.thr=thr;IN.brk=brk;IN.steer=clamp(st,-1,1);'
        assert a in s
        s = s.replace(a, 'const T_=window.TCT;if(T_){if(T_.mx||T_.my){st=T_.mx;mx=T_.mx;mz=-T_.my;if(T_.my<-.2)thr=Math.max(thr,-T_.my);if(T_.my>.2)brk=Math.max(brk,T_.my)}if(T_.sprint)sp=true;if(T_.jump){hb=true;jm=true}IN.camx+=T_.cx;IN.camy+=T_.cy;T_.cx=T_.cy=0}' + a, 1)
    s = s.replace('</body>', '<script>' + (theft_touch if slug == 'theftcity' else touch) + '</script></body>', 1)
    open(os.path.join(OUT, slug + '.html'), 'w', encoding='utf8').write(s)
    index.append({'slug': slug, 'title': title, 'blurb': blurb, 'bytes': len(s)})
json.dump(index, open(os.path.join(OUT, 'index.json'), 'w'), indent=1)
print(json.dumps(index, indent=1))
