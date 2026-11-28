# Focus Lock v18 – AI assistant, stage 2

Everything runs on the phone. Only the sentence you type or say goes to Gemini (to pick the right action),
plus receipt photos when you ask it to read one. Reminders, alarms, to-dos, expenses, lists and the ledger
live in a local database and work offline.

## Build and install
1. Push to GitHub (the existing workflow builds the APK) and install.
2. Open **Assistant** (own icon, or the "Ask me anything" bar on the kids' home screen).
3. Tap ⚙: paste a Gemini key (or proxy address + token, see `proxy/worker.js`).
4. Allow what it asks for, when it asks: notifications, exact alarms, alarm screen, contacts, calls,
   SMS, calendar, location. Each permission is only requested when you first use that feature.
5. Re-enable the Focus Lock accessibility service once after updating (new setting: report view ids).

## What it can do
Time: reminders (repeat, snooze), ringing alarms (offline, repeating), timers, to-dos with due pings and
nudges every 3 h until done, 8 AM summary (weather, calendar, tasks).
Money: expenses by text/voice/receipt photo, bank SMS auto-logging and import, budget warnings, who-owes-whom.
Phone: call by name, WhatsApp with message filled in, maps, open apps, QR → UPI app, battery, find my phone.
Information: weather, calendar agenda and new events (the phone's calendar, so Google Calendar if synced).
Lists: shopping and any list, share as text. Backup and restore to any file app.
Parental (needs the Focus Lock PIN, asked privately, valid 5 min): block/unblock app for N minutes,
daily limits, extra time, total screen limit, schedules, screen-time report, Shorts/Reels block or limit
(YouTube Shorts, Instagram Reels, Facebook Reels, Snapchat Spotlight; also Focus Lock settings > "Shorts & Reels").
Music: play now, schedule daily music, stop.
Telegram: optional link to your own bot (create it with @BotFather, paste the token in ⚙, ask "link Telegram",
send the shown /start code). Reminders are copied to Telegram and you can message the assistant from any device.

## Honest limits
- Shorts/Reels detection reads what YouTube/Instagram/Facebook/Snapchat expose to the accessibility service.
  Those names change with app updates. If it misses a screen: Shorts & Reels > Debug mode, swipe through
  Shorts/Reels for a minute, then send the "ID" and "SELECTED" lines from Settings > Check blocking status.
- Not tested on a phone. Not built here (no Android SDK). Send the build log if anything fails.
- Telegram link needs the phone online and shows a small notification. Calls, WhatsApp, maps, apps and
  QR can't open from Telegram (it sends the link or number instead).
- Shared lists share as text for now; live shared lists with other people need the server stage.
- Google Play will probably not accept this app (accessibility, SMS, calls). Share the APK directly.
- Weather: set your contact in `Weather.UA` and `proxy/worker.js` (MET Norway asks for it and for caching).
- The AI sees only the functions that match your sentence (keeps each call cheap); if it says it can't do
  something that is on this list, rephrase with the obvious word (e.g. "weather", "block", "music", "SMS").

## Before you give this to anyone
- The debug signing key in `app/build.gradle.kts` is public (password "android"). Make your own release key.
- Update your privacy text: typed or spoken requests go to Gemini; receipt photos too.
- Never put your Gemini key in an APK for customers; use the proxy.
