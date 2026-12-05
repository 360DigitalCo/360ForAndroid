# 360_Android
## Games and the page viewer

- **Games** (Tools > Games): Space Glider, Remastered, Space Glider 2 and 360 Drift run from `app/src/main/assets/games/` in a landscape `GameActivity` (Drift in either orientation with its own touch controls, the Space Glider games in landscape with an on-screen stick, FIRE, DASH, BACK, OK and PAUSE). Rebuild the bundled copies from the website repo with `python3 tools/make_games.py /path/to/360DigitalCo/360`.
- **Search result viewer**: opens the page through the same viewer function as the website (CSS and scripts intact) in a WebView. The document icon switches to the old text view, which is also the fallback.
- **Meet** (Tools > Meet): hosts the website's 360 Meet page (WebRTC) with camera and microphone access for 360-search.com only, signed in with your app session.
