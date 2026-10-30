===== app/src/main/assets/www/index.html (b9f647522b712d5e475fd969c94054dedc691ee6) =====
<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
  <meta name="color-scheme" content="light dark">
  <meta name="theme-color" content="#EEEEDA">
  <meta http-equiv="Content-Security-Policy" content="default-src 'self'; script-src 'self' 'wasm-unsafe-eval'; style-src 'self'; img-src 'self' data: blob:; media-src 'self' blob:; connect-src 'self'; worker-src 'self' blob:; object-src 'none'; frame-src 'none'; base-uri 'none'; form-action 'none'">
  <title>Aks Journal</title>
  <link rel="stylesheet" href="styles.css">
  <script defer src="app.js"></script>
</head>
<body>
  <div class="app-frame">
    <header class="topbar">
      <button class="brand" id="home-brand" type="button" aria-label="Aks Journal home">aks<span>.</span></button>
      <div class="topbar-right">
        <span class="privacy-state"><span class="privacy-mark" aria-hidden="true"></span> On this device</span>
        <button class="icon-button" id="lock-shortcut" type="button" aria-label="Privacy settings" title="Privacy settings">
          <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="5" y="10" width="14" height="10" rx="2"/><path d="M8 10V7a4 4 0 0 1 8 0v3M12 14v2"/></svg>
        </button>
      </div>
    </header>

    <main id="main-content" tabindex="-1">
      <section class="screen active" id="screen-today" aria-labelledby="today-heading">
        <div class="today-intro">
          <p class="date-line" id="today-date">Today</p>
          <h1 id="today-heading">A little space<br>to think.</h1>
          <p class="intro-copy">A private place for the things you want to remember.</p>
        </div>

        <section class="capture-panel" aria-label="Create a journal entry">
          <div class="capture-prompt">What’s on your mind?</div>
          <textarea id="quick-note" rows="3" maxlength="40000" placeholder="Start anywhere. It doesn’t have to make sense yet…" aria-label="Write a quick journal entry"></textarea>
          <div class="capture-actions">
            <button class="button button-primary" id="save-quick-note" type="button">
              <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 12h14M13 6l6 6-6 6"/></svg>
              Save thought
            </button>
            <button class="button button-secondary" id="open-editor" type="button">Open editor</button>
          </div>
        </section>

        <div class="voice-row">
          <button class="voice-action" id="today-record" type="button">
            <span class="voice-icon"><svg viewBox="0 0 24 24" aria-hidden="true"><rect x="9" y="3" width="6" height="12" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3m-4 0h8"/></svg></span>
            <span><strong>Record a thought</strong><small>Keep your original voice note</small></span>
          </button>
          <button class="voice-action" id="today-dictate" type="button">
            <span class="voice-icon voice-icon-soft"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 7h16M4 12h10M4 17h13"/><path d="m17 10 3 2-3 2"/></svg></span>
            <span><strong>Speak to write</strong><small>Use your phone’s offline voice engine</small></span>
          </button>
        </div>

        <section class="recent-section">
          <div class="section-heading">
            <div><p class="section-kicker">A record of your days</p><h2>Recently</h2></div>
            <button class="text-button" id="see-all" type="button">View journal <span aria-hidden="true">↗</span></button>
          </div>
          <div id="recent-list" class="entry-list" aria-live="polite"></div>
          <div class="empty-state" id="today-empty">
            <span class="empty-rule"></span>
            <p>Your journal starts with one thought.</p>
          </div>
        </section>
      </section>

      <section class="screen" id="screen-journal" aria-labelledby="journal-heading" hidden>
        <div class="page-intro">
          <p class="section-kicker">Your personal archive</p>
          <h1 id="journal-heading">Journal</h1>
          <p class="intro-copy">Every entry stays yours, on this device.</p>
        </div>
        <label class="search-field">
          <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="10.8" cy="10.8" r="6.8"/><path d="m16 16 4.5 4.5"/></svg>
          <input id="journal-search" type="search" maxlength="120" placeholder="Find a thought, a word, a day…" autocomplete="off" aria-label="Search journal entries">
          <button id="clear-search" class="clear-search" type="button" aria-label="Clear search" hidden>×</button>
        </label>
        <div class="journal-tools"><span id="journal-count">0 entries</span><button class="text-button" id="journal-export-all" type="button">Export all</button></div>
        <div id="journal-list" class="entry-list full-list" aria-live="polite"></div>
        <div class="empty-state" id="journal-empty" hidden><span class="empty-rule"></span><p>No entries here yet.</p></div>
      </section>

      <section class="screen" id="screen-ask" aria-labelledby="ask-heading" hidden>
        <div class="page-intro">
          <p class="section-kicker">A conversation with your own words</p>
          <h1 id="ask-heading">Ask your journal.</h1>
          <p class="intro-copy">Search your past entries without sending them anywhere.</p>
        </div>
        <form class="ask-form" id="ask-form">
          <label class="sr-only" for="ask-question">What would you like to find?</label>
          <textarea id="ask-question" rows="3" maxlength="240" placeholder="When did I last write about feeling stuck?" required></textarea>
          <div class="ask-submit-row"><span class="local-note"><svg viewBox="0 0 24 24" aria-hidden="true"><rect x="5" y="10" width="14" height="10" rx="2"/><path d="M8 10V7a4 4 0 0 1 8 0v3"/></svg> Searches locally</span><button class="button button-primary" type="submit">Look through my journal</button></div>
        </form>
        <div class="suggestion-list" aria-label="Suggested questions">
          <button type="button" class="suggestion" data-question="What has been on my mind lately?">What has been on my mind lately?</button>
          <button type="button" class="suggestion" data-question="Find entries where I mentioned work or career.">Find entries about work or career.</button>
          <button type="button" class="suggestion" data-question="What was I thinking about last month?">What was I thinking about last month?</button>
        </div>
        <div id="ask-results" class="ask-results" aria-live="polite"></div>
        <p class="quiet-disclaimer">Aks finds relevant passages from your entries. It does not invent memories or claim to know what you meant.</p>
      </section>

      <section class="screen" id="screen-settings" aria-labelledby="settings-heading" hidden>
        <div class="page-intro">
          <p class="section-kicker">Your space, your rules</p>
          <h1 id="settings-heading">Settings</h1>
          <p class="intro-copy">A few thoughtful controls. Nothing more.</p>
        </div>

        <section class="settings-group">
          <h2>Voice</h2>
          <div class="setting-row"><div><strong>Phone speech recognition</strong><small id="native-speech-status">Checking your phone…</small></div><span class="setting-value" id="native-speech-value">—</span></div>
          <div class="setting-row setting-column"><div><strong>Offline speech pack</strong><small id="shruti-status">A compact Hindi, English and Hinglish model.</small></div><div class="inline-actions"><button class="button button-secondary button-small" id="load-shruti" type="button">Install 29.5 MB pack</button><span id="shruti-progress" class="progress-label" hidden></span></div></div>
          <div class="setting-row"><div><strong>Read entries aloud</strong><small id="tts-status">Uses installed offline voices only.</small></div><button class="text-button" id="check-tts" type="button">Check voices</button></div>
        </section>

        <section class="settings-group">
          <div class="section-heading settings-heading"><div><h2>Export reminders</h2><p class="settings-description">A gentle nudge to save a copy. Nothing exports without your tap.</p></div></div>
          <label class="setting-label" for="reminder-frequency">Remind me</label>
          <select class="setting-input" id="reminder-frequency">
            <option value="daily">Every day</option>
            <option value="weekly" selected>Every week</option>
            <option value="biweekly">Every two weeks</option>
          </select>
          <div class="reminder-grid" id="reminder-day-wrap">
            <div><label class="setting-label" for="reminder-day">On</label><select class="setting-input" id="reminder-day"><option value="2">Monday</option><option value="3">Tuesday</option><option value="4">Wednesday</option><option value="5">Thursday</option><option value="6">Friday</option><option value="7">Saturday</option><option value="1">Sunday</option></select></div>
            <div><label class="setting-label" for="reminder-time">At</label><input class="setting-input" id="reminder-time" type="time" value="18:00"></div>
          </div>
          <div class="reminder-actions"><label class="switch-label"><input id="reminder-enabled" type="checkbox"><span class="switch" aria-hidden="true"></span><span>Enable reminder</span></label><button class="button button-primary button-small" id="save-reminder" type="button">Save reminder</button></div>
          <p class="inline-status" id="reminder-status" role="status">No reminder scheduled.</p>
        </section>

        <section class="settings-group">
          <h2>Export & restore</h2>
          <p class="settings-description">Choose a format for all entries, or create a full backup with original recordings.</p>
          <div class="export-grid">
            <button class="export-option" data-export="pdf" type="button"><span class="file-icon">PDF</span><span><strong>All entries as PDF</strong><small>One readable document</small></span></button>
            <button class="export-option" data-export="docx" type="button"><span class="file-icon">DOC</span><span><strong>All entries as Word</strong><small>Editable document</small></span></button>
            <button class="export-option" data-export="txt" type="button"><span class="file-icon">TXT</span><span><strong>All entries as text</strong><small>Plain text, easy to keep</small></span></button>
            <button class="export-option export-option-featured" data-export="zip" type="button"><span class="file-icon">ZIP</span><span><strong>Complete journal backup</strong><small>Entries, settings and original audio</small></span></button>
          </div>
          <button class="button button-secondary full-width" id="import-backup" type="button">Restore from a backup</button>
          <p class="inline-status" id="export-status" role="status">Files are saved only to a location you choose.</p>
        </section>

        <section class="settings-group">
          <h2>Privacy & security</h2>
          <div class="setting-row"><div><strong>App lock</strong><small>Use your phone’s fingerprint or screen lock.</small></div><label class="switch-label compact-switch"><input id="app-lock" type="checkbox"><span class="switch" aria-hidden="true"></span><span class="sr-only">Enable app lock</span></label></div>
          <div class="setting-row"><div><strong>Hide previews in screenshots</strong><small>Prevent screenshots and recent-app previews.</small></div><label class="switch-label compact-switch"><input id="screen-protection" type="checkbox"><span class="switch" aria-hidden="true"></span><span class="sr-only">Enable screen protection</span></label></div>
          <div class="setting-row"><div><strong>Delete all journal data</strong><small>Permanently removes entries and recordings from this app.</small></div><button class="text-button danger-text" id="delete-all" type="button">Delete</button></div>
        </section>

        <section class="settings-group about-group">
          <h2>About Aks</h2>
          <p>Aks is a local-first journal. Your writing and recordings stay inside this app. There are no accounts, ads, analytics, cloud sync or subscription.</p>
          <button class="text-button" id="show-privacy" type="button">Privacy & terms</button>
          <p class="version-label">Aks Journal · Personal edition</p>
        </section>
      </section>

      <section class="screen editor-screen" id="screen-editor" aria-labelledby="editor-title" hidden>
        <div class="editor-topline"><button class="back-button" id="editor-back" type="button"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="m15 18-6-6 6-6"/></svg> Back</button><span id="save-state" class="save-state">Saved on this device</span></div>
        <div class="editor-meta"><span id="editor-date"></span><span id="editor-duration"></span></div>
        <label class="sr-only" for="entry-title">Entry title</label>
        <input class="entry-title-input" id="entry-title" maxlength="160" placeholder="A title, if you need one">
        <label class="sr-only" for="entry-tags">Optional tags, separated by commas</label>
        <input class="entry-tags-input" id="entry-tags" maxlength="240" placeholder="Add a tag, or leave this blank">
        <label class="sr-only" for="entry-body">Journal entry</label>
        <textarea class="entry-body-input" id="entry-body" maxlength="40000" placeholder="Begin wherever you are…"></textarea>
        <div class="editor-tools">
          <button class="tool-button" id="editor-dictate" type="button"><svg viewBox="0 0 24 24" aria-hidden="true"><rect x="9" y="3" width="6" height="12" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3m-4 0h8"/></svg> Speak to write</button>
          <button class="tool-button" id="editor-record" type="button"><svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="7"/><circle cx="12" cy="12" r="2.5" fill="currentColor" stroke="none"/></svg> Record audio</button>
          <button class="tool-button" id="editor-read" type="button"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 10v4h3l5 4V6l-5 4H4zm12-1a5 5 0 0 1 0 6m2-8a8 8 0 0 1 0 10"/></svg> Read aloud</button>
        </div>
        <div class="recording-strip" id="recording-strip" hidden><span class="recording-dot"></span><span id="recording-time">00:00</span><span>Recording your voice</span><button class="text-button danger-text" id="stop-recording" type="button">Stop & save</button></div>
        <div class="audio-preview" id="audio-preview" hidden><div><strong>Original voice note</strong><small id="audio-duration-label">Saved on this device</small></div><div class="audio-actions"><button class="text-button" id="play-audio" type="button">Play</button><button class="text-button" id="transcribe-audio" type="button">Transcribe</button><button class="text-button danger-text" id="remove-audio" type="button">Remove</button></div></div>
        <div class="transcript-state" id="dictation-state" role="status" hidden></div>
        <div class="editor-footer"><span id="word-count">0 words</span><div class="editor-footer-actions"><button class="text-button danger-text" id="delete-entry" type="button" hidden>Delete entry</button><button class="button button-primary" id="finish-entry" type="button">Done</button></div></div>
      </section>

      <section class="screen detail-screen" id="screen-detail" aria-labelledby="detail-title" hidden>
        <div class="editor-topline"><button class="back-button" id="detail-back" type="button"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="m15 18-6-6 6-6"/></svg> Back</button><button class="text-button" id="detail-edit" type="button">Edit</button></div>
        <div class="detail-meta" id="detail-date"></div>
        <h1 id="detail-title"></h1>
        <div class="detail-tags" id="detail-tags" hidden></div>
        <div class="detail-body" id="detail-body"></div>
        <div class="detail-audio" id="detail-audio" hidden><button class="tool-button" id="detail-play-audio" type="button">Play original voice note</button></div>
        <div class="detail-actions">
          <button class="button button-secondary" id="detail-read" type="button">Read aloud</button>
          <button class="button button-primary" id="detail-export" type="button">Export entry</button>
        </div>
      </section>

      <section class="screen policy-screen" id="screen-policy" aria-labelledby="policy-heading" hidden>
        <div class="editor-topline"><button class="back-button" id="policy-back" type="button"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="m15 18-6-6 6-6"/></svg> Back</button></div>
        <p class="section-kicker">A clear promise</p><h1 id="policy-heading">Privacy, plainly.</h1>
        <div class="policy-copy">
          <h2>Your journal belongs to you.</h2><p>Entries and voice recordings are stored in encrypted, app-private files on this device. Aks has no account system, cloud sync, advertising SDK, analytics service or journal upload endpoint.</p>
          <h2>Speech recognition</h2><p>Aks first offers the phone’s on-device speech recogniser. It explicitly requests the on-device Android recogniser and does not silently fall back to a cloud service. The optional Shruti speech pack is downloaded only after you tap Install. After installation, transcription runs locally.</p>
          <h2>Text-to-speech</h2><p>Aks uses installed voices that report no network requirement. If no offline voice is installed for a language, it tells you rather than using an online voice.</p>
          <h2>Exports are your choice.</h2><p>When you export, Android’s document picker asks where to save the file. Exported files are ordinary documents and are no longer protected by Aks’s app-private storage. Choose a destination you trust.</p>
          <h2>Deletion and backups</h2><p>You can delete individual entries or all local data from Settings. A full ZIP backup can include original recordings. Aks cannot recover an entry after deletion unless you previously saved a backup.</p>
          <h2>Terms of use</h2><p>Aks is provided as a personal journaling tool. Speech transcripts can contain mistakes; review them before relying on them. Keep your phone’s screen lock enabled and save backups somewhere safe. The app is provided without a cloud service or human support obligation.</p>
          <h2>Cookies, payments and email</h2><p>Aks has no website cookies, paid plan, refunds, marketing email or newsletter. Cookie consent, refund policy and unsubscribe links therefore do not apply to this offline personal app.</p>
          <h2>Third-party components</h2><p>The optional Shruti speech engine and model are Apache-2.0 licensed. Android system speech and text-to-speech services are supplied by your device manufacturer or installed provider; Aks requests offline capabilities only.</p>
        </div>
      </section>
    </main>

    <nav class="bottom-nav" aria-label="Main navigation">
      <button class="nav-item active" data-screen="today" type="button" aria-current="page"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 10.5 12 4l8 6.5V20H4z"/><path d="M9 20v-6h6v6"/></svg><span>Today</span></button>
      <button class="nav-item" data-screen="journal" type="button"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M6 4h13v16H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z"/><path d="M8 8h7M8 12h8M8 16h5"/></svg><span>Journal</span></button>
      <button class="nav-item" data-screen="ask" type="button"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 5h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-7l-5 3v-3H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z"/><path d="M8 10h8M8 13h5"/></svg><span>Ask</span></button>
      <button class="nav-item" data-screen="settings" type="button"><svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="3"/><path d="m19.4 15 .1.1 1.1 1.8-1.8 1.8-1.9-1.1a7 7 0 0 1-1.5.6L15 20h-6l-.4-1.8a7 7 0 0 1-1.5-.6l-1.9 1.1-1.8-1.8 1.1-1.9a7 7 0 0 1-.6-1.5L2 13v-2l1.8-.4a7 7 0 0 1 .6-1.5L3.3 7.2l1.8-1.8L7 6.5a7 7 0 0 1 1.5-.6L9 4h6l.4 1.9a7 7 0 0 1 1.5.6l1.9-1.1 1.8 1.8-1.1 1.9a7 7 0 0 1 .6 1.5L22 11v2l-1.9.4a7 7 0 0 1-.7 1.6z"/></svg><span>Settings</span></button>
    </nav>
  </div>
  <div class="toast" id="toast" role="status" aria-live="polite" hidden></div>
  <dialog class="export-dialog" id="entry-export-dialog">
    <form method="dialog"><button class="dialog-close" aria-label="Close" value="cancel">×</button></form>
    <p class="section-kicker">Keep a copy</p><h2>Export this entry</h2><p class="dialog-copy">Choose a format. Android will ask where to save it.</p>
    <div class="dialog-options"><button data-entry-export="pdf" type="button">Save as PDF</button><button data-entry-export="docx" type="button">Save as Word</button><button data-entry-export="txt" type="button">Save as text</button><button data-entry-export="audio" type="button" id="export-entry-audio" hidden>Save original audio</button></div>
  </dialog>
  <dialog class="privacy-dialog" id="confirm-dialog">
    <p class="section-kicker">One moment</p><h2 id="confirm-title">Are you sure?</h2><p id="confirm-copy" class="dialog-copy"></p><div class="dialog-actions"><button class="button button-secondary" id="confirm-cancel" type="button">Cancel</button><button class="button button-danger" id="confirm-accept" type="button">Continue</button></div>
  </dialog>
</body>
</html>


===== app/src/main/assets/www/styles.css (8249eff89949a252e0f99f7aa947b644a162c8d7) =====
/* Aks · custom direction: quiet modern editorial · private, composed, reassuring */
/* Aks · Midnight Indigo + Vanilla: calm, low-noise, high-trust */
:root {
  color-scheme: light dark;
  --paper: #EEEEDA;
  --surface: #F7F6E9;
  --surface-strong: #FBFAEF;
  --surface-muted: #E4E3D1;
  --ink: #282B4A;
  --ink-soft: #41445F;
  --muted: #5B5D76;
  --muted-2: #66677C;
  --line: #D4D3C2;
  --line-strong: #87879B;
  --primary: #424663;
  --primary-dark: #282B4A;
  --primary-soft: #E3E2D1;
  --accent: #66677C;
  --on-accent: #EEEEDA;
  --on-danger: #EEEEDA;
  --shadow-switch: 0 1px 3px rgba(40, 43, 74, .16);
  --shadow-dialog: 0 20px 70px rgba(40, 43, 74, .20);
  --scrim: rgba(19, 21, 39, .46);
  --danger: #9B4B40;
  --danger-soft: #F1E3DC;
  --font-ui: system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
  --font-reading: Georgia, "Times New Roman", serif;
  --space-1: 4px;
  --space-2: 8px;
  --space-3: 12px;
  --space-4: 16px;
  --space-5: 20px;
  --space-6: 24px;
  --space-7: 32px;
  --space-8: 40px;
  --space-9: 52px;
  --radius-1: 8px;
  --radius-2: 14px;
  --radius-3: 20px;
  --shadow-soft: 0 8px 28px rgba(40, 43, 74, .06);
  --nav-height: 72px;
}
@media (prefers-color-scheme: dark) {
  :root {
    --paper: #20223A;
    --surface: #282B4A;
    --surface-strong: #303351;
    --surface-muted: #393C59;
    --ink: #EEEEDA;
    --ink-soft: #D5D4C8;
    --muted: #C5C4D5;
    --muted-2: #B5B4C8;
    --line: #484B67;
    --line-strong: #A5A6B8;
    --primary: #D7D6C9;
    --primary-dark: #EEEEDA;
    --primary-soft: #393C59;
    --accent: #C5C4D5;
    --on-accent: #282B4A;
    --on-danger: #282B4A;
    --shadow-switch: 0 1px 3px rgba(0, 0, 0, .28);
    --shadow-dialog: 0 20px 70px rgba(0, 0, 0, .42);
    --scrim: rgba(0, 0, 0, .62);
    --danger: #E6A397;
    --danger-soft: #49343E;
    --shadow-soft: 0 8px 28px rgba(0, 0, 0, .18);
  }
}

* { box-sizing: border-box; }
html, body { margin: 0; min-height: 100%; overflow-x: clip; background: var(--paper); color: var(--ink); font-family: var(--font-ui); -webkit-tap-highlight-color: transparent; }
body { font-size: 16px; line-height: 1.5; }
button, input, textarea, select { font: inherit; }
button { color: inherit; }
button:focus-visible, input:focus-visible, textarea:focus-visible, select:focus-visible { outline: 2px solid var(--primary); outline-offset: 3px; }
button:disabled { opacity: .45; }
.sr-only { position: absolute; width: 1px; height: 1px; padding: 0; margin: -1px; overflow: hidden; clip: rect(0,0,0,0); white-space: nowrap; border: 0; }
.app-frame { width: min(100%, 720px); min-height: 100dvh; margin-inline: auto; background: var(--paper); padding-bottom: calc(var(--nav-height) + env(safe-area-inset-bottom) + 16px); }
.topbar { min-height: 64px; padding: max(10px, env(safe-area-inset-top)) 22px 10px; display: flex; align-items: center; justify-content: space-between; border-bottom: 1px solid var(--line); }
.brand { border: 0; padding: 0; background: transparent; font-family: var(--font-reading); font-size: 29px; font-weight: 600; letter-spacing: -.08em; line-height: 1; cursor: pointer; }
.brand span { color: var(--accent); }
.topbar-right { display: flex; align-items: center; gap: 14px; }
.privacy-state { display: inline-flex; gap: 8px; align-items: center; color: var(--muted); font-size: 12px; }
.privacy-mark { width: 7px; height: 7px; border-radius: 50%; background: var(--primary); }
.icon-button { width: 48px; height: 48px; display: grid; place-items: center; border: 1px solid var(--line); border-radius: 50%; background: var(--surface); cursor: pointer; }
.icon-button svg, .button svg, .tool-button svg, .search-field svg, .local-note svg, .nav-item svg, .back-button svg { width: 20px; height: 20px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; flex: 0 0 auto; }
#main-content { padding: 0 22px 40px; outline: none; }
.screen { display: none; padding-top: 34px; animation: screen-in .18s ease-out; }
.screen.active { display: block; }
@keyframes screen-in { from { opacity: .72; transform: translateY(3px); } to { opacity: 1; transform: translateY(0); } }
.today-intro { padding: 12px 0 24px; }
.date-line, .section-kicker, .editor-meta, .detail-meta { margin: 0; color: var(--muted); font-size: 12px; line-height: 1.5; }
.date-line { margin-bottom: 14px; }
h1, h2, p { overflow-wrap: break-word; }
h1 { margin: 0; max-width: 17ch; font-family: var(--font-reading); font-size: clamp(38px, 10vw, 54px); font-weight: 400; line-height: 1.06; letter-spacing: -.045em; }
.intro-copy { max-width: 34ch; margin: 14px 0 0; color: var(--muted); font-size: 15px; line-height: 1.55; }
.capture-panel { padding: 20px; background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-2); box-shadow: var(--shadow-soft); }
.capture-prompt { color: var(--ink-soft); font-family: var(--font-reading); font-size: 21px; line-height: 1.3; margin-bottom: 10px; }
#quick-note { width: 100%; min-height: 94px; padding: 0; resize: vertical; border: 0; outline: 0; background: transparent; color: var(--ink); font-size: 16px; line-height: 1.6; }
#quick-note::placeholder, textarea::placeholder, input::placeholder { color: var(--muted-2); opacity: 1; }
.capture-actions { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; padding-top: 14px; border-top: 1px solid var(--line); }
.button { min-height: 48px; display: inline-flex; align-items: center; justify-content: center; gap: 9px; padding: 0 17px; border: 1px solid transparent; border-radius: 999px; font-size: 14px; font-weight: 600; cursor: pointer; transition: background-color .16s ease, border-color .16s ease, color .16s ease; }
.button-primary { color: var(--on-accent); background: var(--primary-dark); }
.button-primary:active { background: var(--primary); }
.button-primary svg { width: 17px; height: 17px; }
.button-secondary { color: var(--ink-soft); background: transparent; border-color: var(--line-strong); }
.button-secondary:active { background: var(--surface-muted); }
.button-danger { color: var(--on-danger); background: var(--danger); }
.button-small { min-height: 42px; padding-inline: 14px; font-size: 13px; }
.full-width { width: 100%; margin-top: 14px; }
.voice-row { display: grid; grid-template-columns: minmax(0,1fr) minmax(0,1fr); gap: 10px; padding: 16px 0 30px; }
.voice-action { min-width: 0; min-height: 70px; display: flex; align-items: center; gap: 11px; padding: 11px; border: 1px solid var(--line); border-radius: var(--radius-1); background: transparent; text-align: left; cursor: pointer; }
.voice-action:active { background: var(--surface); }
.voice-icon { width: 38px; height: 38px; display: grid; flex: 0 0 auto; place-items: center; border-radius: 50%; background: var(--primary-soft); color: var(--primary-dark); }
.voice-icon svg { width: 20px; height: 20px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; }
.voice-icon-soft { background: var(--surface-muted); color: var(--ink-soft); }
.voice-action strong, .voice-action small { display: block; }
.voice-action strong { font-size: 13px; font-weight: 600; line-height: 1.3; }
.voice-action small { margin-top: 4px; color: var(--muted); font-size: 11px; line-height: 1.35; }
.section-heading { display: flex; align-items: end; justify-content: space-between; gap: 14px; margin-bottom: 16px; }
.section-kicker { margin-bottom: 5px; }
.section-heading h2, .settings-group h2 { margin: 0; font-family: var(--font-reading); font-size: 27px; font-weight: 400; line-height: 1.15; letter-spacing: -.025em; }
.text-button { min-height: 48px; padding: 4px 0; border: 0; background: transparent; color: var(--primary); font-size: 13px; font-weight: 600; cursor: pointer; }
.text-button:active { opacity: .7; }
.entry-list { border-top: 1px solid var(--line); }
.entry-item { display: grid; grid-template-columns: 1fr auto; gap: 8px 14px; padding: 16px 0; border-bottom: 1px solid var(--line); }
.entry-open { min-width: 0; padding: 0; border: 0; background: none; text-align: left; cursor: pointer; }
.entry-title { display: block; color: var(--ink); font-family: var(--font-reading); font-size: 19px; line-height: 1.3; font-weight: 400; }
.entry-excerpt { display: -webkit-box; overflow: hidden; margin-top: 5px; color: var(--muted); font-size: 13px; line-height: 1.45; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.entry-date { display: block; margin-top: 8px; color: var(--muted-2); font-size: 11px; }
.entry-side { display: flex; flex-direction: column; align-items: end; justify-content: space-between; gap: 10px; }
.entry-audio-mark { color: var(--accent); font-size: 11px; }
.entry-export { min-height: 48px; min-width: 48px; border: 1px solid var(--line); border-radius: 50%; background: transparent; color: var(--muted); cursor: pointer; }
.entry-export svg { width: 17px; height: 17px; fill: none; stroke: currentColor; stroke-width: 1.7; }
.empty-state { display: flex; align-items: center; gap: 13px; min-height: 80px; color: var(--muted); font-size: 13px; }
.empty-state p { margin: 0; }
.empty-rule { width: 24px; height: 1px; background: var(--accent); }
.page-intro { padding: 12px 0 26px; }
.page-intro h1 { font-size: clamp(37px, 9vw, 48px); }
.search-field { min-height: 52px; display: flex; align-items: center; gap: 11px; padding: 0 14px; border: 1px solid var(--line-strong); border-radius: var(--radius-1); background: var(--surface); color: var(--muted); }
.search-field input { width: 100%; min-width: 0; border: 0; outline: 0; background: transparent; color: var(--ink); font-size: 14px; }
.search-field svg { width: 19px; }
.clear-search { width: 40px; height: 40px; min-width: 40px; border: 0; border-radius: 50%; background: var(--surface-muted); color: var(--muted); font-size: 20px; cursor: pointer; }
.journal-tools { display: flex; justify-content: space-between; align-items: center; padding: 14px 0 10px; color: var(--muted); font-size: 12px; }
.full-list { margin-top: 2px; }
.ask-form { padding: 18px; border: 1px solid var(--line); border-radius: var(--radius-2); background: var(--surface); box-shadow: var(--shadow-soft); }
.ask-form textarea { width: 100%; min-height: 94px; resize: vertical; padding: 0; border: 0; outline: 0; background: transparent; color: var(--ink); font-family: var(--font-reading); font-size: 20px; line-height: 1.5; }
.ask-submit-row { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 10px; padding-top: 15px; border-top: 1px solid var(--line); }
.local-note { display: inline-flex; align-items: center; gap: 6px; color: var(--muted); font-size: 11px; }
.local-note svg { width: 15px; height: 15px; }
.suggestion-list { display: flex; flex-wrap: wrap; gap: 8px; margin: 17px 0 22px; }
.suggestion { min-height: 38px; padding: 7px 12px; border: 1px solid var(--line); border-radius: 999px; background: transparent; color: var(--muted); font-size: 12px; cursor: pointer; }
.suggestion:active { background: var(--surface); }
.ask-results { border-top: 1px solid var(--line); }
.answer-intro { padding: 16px 0 7px; font-family: var(--font-reading); font-size: 20px; }
.answer-hint { margin: 0 0 7px; color: var(--muted); font-size: 12px; }
.ask-result { padding: 15px 0; border-bottom: 1px solid var(--line); }
.ask-result button { display: block; padding: 0; border: 0; background: transparent; color: var(--primary); font-family: var(--font-reading); font-size: 17px; text-align: left; cursor: pointer; }
.ask-result p { margin: 7px 0 0; color: var(--ink-soft); font-size: 14px; line-height: 1.6; }
.ask-result small { display: block; margin-top: 7px; color: var(--muted); font-size: 11px; }
.quiet-disclaimer { margin: 18px 0 0; color: var(--muted-2); font-size: 11px; line-height: 1.5; }
.settings-group { padding: 22px 0; border-top: 1px solid var(--line); }
.settings-group > h2 { margin-bottom: 15px; }
.setting-row { display: flex; justify-content: space-between; align-items: center; gap: 18px; min-height: 68px; padding: 12px 0; border-bottom: 1px solid var(--line); }
.setting-row:last-child { border-bottom: 0; }
.setting-row strong, .setting-row small { display: block; }
.setting-row strong { color: var(--ink); font-size: 14px; font-weight: 600; }
.setting-row small { max-width: 40ch; margin-top: 4px; color: var(--muted); font-size: 12px; line-height: 1.4; }
.setting-value { color: var(--muted); font-size: 12px; }
.setting-column { align-items: flex-start; flex-direction: column; gap: 12px; }
.inline-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; }
.progress-label { color: var(--muted); font-size: 11px; }
.settings-description { max-width: 47ch; margin: 8px 0 17px; color: var(--muted); font-size: 12px; line-height: 1.55; }
.setting-label { display: block; margin: 12px 0 6px; color: var(--ink-soft); font-size: 12px; }
.setting-input { width: 100%; min-height: 48px; padding: 0 12px; border: 1px solid var(--line-strong); border-radius: var(--radius-1); background: var(--surface); color: var(--ink); }
.reminder-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.reminder-actions { display: flex; justify-content: space-between; align-items: center; gap: 10px; padding-top: 16px; }
.switch-label { min-height: 42px; display: inline-flex; align-items: center; gap: 10px; color: var(--ink-soft); font-size: 13px; cursor: pointer; }
.switch-label input { position: absolute; opacity: 0; width: 1px; height: 1px; }
.switch { width: 43px; height: 25px; position: relative; flex: 0 0 auto; border: 1px solid var(--line-strong); border-radius: 99px; background: var(--surface-muted); transition: background-color .16s ease; }
.switch::after { content: ""; position: absolute; width: 17px; height: 17px; top: 3px; left: 3px; border-radius: 50%; background: var(--surface-strong); box-shadow: var(--shadow-switch); transition: transform .16s ease; }
.switch-label input:checked + .switch { background: var(--primary); border-color: var(--primary); }
.switch-label input:checked + .switch::after { transform: translateX(18px); }
.switch-label input:focus-visible + .switch { outline: 2px solid var(--primary); outline-offset: 3px; }
.compact-switch { min-width: 46px; justify-content: end; }
.inline-status { min-height: 18px; margin: 10px 0 0; color: var(--muted); font-size: 11px; }
.export-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 9px; }
.export-option { min-height: 74px; display: flex; align-items: center; gap: 10px; padding: 11px; border: 1px solid var(--line); border-radius: var(--radius-1); background: var(--surface); text-align: left; cursor: pointer; }
.export-option:active { background: var(--surface-muted); }
.export-option strong, .export-option small { display: block; }
.export-option strong { font-size: 12px; font-weight: 600; line-height: 1.35; }
.export-option small { margin-top: 3px; color: var(--muted); font-size: 10px; line-height: 1.3; }
.file-icon { width: 32px; height: 38px; display: grid; flex: 0 0 auto; place-items: center; border: 1px solid var(--line-strong); border-radius: 5px; color: var(--primary); font-size: 9px; font-weight: 700; }
.export-option-featured { border-color: color-mix(in srgb, var(--primary) 42%, var(--line)); background: var(--primary-soft); }
.danger-text { color: var(--danger); }
.about-group p { max-width: 55ch; margin: 10px 0 8px; color: var(--muted); font-size: 13px; line-height: 1.6; }
.version-label { font-size: 11px !important; color: var(--muted-2) !important; }
.editor-screen, .detail-screen, .policy-screen { min-height: 75dvh; }
.editor-topline { display: flex; justify-content: space-between; align-items: center; gap: 10px; margin-bottom: 22px; }
.back-button { min-height: 44px; display: inline-flex; align-items: center; gap: 5px; padding: 0; border: 0; background: transparent; color: var(--ink-soft); font-size: 13px; cursor: pointer; }
.back-button svg { width: 18px; }
.save-state { color: var(--muted); font-size: 11px; }
.editor-meta { display: flex; justify-content: space-between; margin-bottom: 12px; }
.entry-title-input { width: 100%; padding: 0 0 17px; border: 0; border-bottom: 1px solid var(--line-strong); outline: 0; background: transparent; color: var(--ink); font-family: var(--font-reading); font-size: 30px; line-height: 1.2; }
.entry-title-input::placeholder { color: var(--muted-2); }
.entry-tags-input { width: 100%; margin-top: 10px; padding: 7px 0 10px; border: 0; border-bottom: 1px solid var(--line); background: transparent; color: var(--muted); font-size: 13px; }
.entry-tags-input::placeholder { color: var(--muted-2); }
.entry-body-input { width: 100%; min-height: 38dvh; margin-top: 17px; padding: 0; resize: vertical; border: 0; outline: 0; background: transparent; color: var(--ink); font-family: var(--font-reading); font-size: 18px; line-height: 1.75; }
.editor-tools { display: flex; flex-wrap: wrap; gap: 8px; padding: 13px 0; border-top: 1px solid var(--line); border-bottom: 1px solid var(--line); }
.tool-button { min-height: 43px; display: inline-flex; align-items: center; gap: 7px; padding: 0 10px; border: 1px solid var(--line); border-radius: 999px; background: transparent; color: var(--ink-soft); font-size: 12px; cursor: pointer; }
.tool-button svg { width: 17px; height: 17px; }
.recording-strip { min-height: 55px; display: flex; align-items: center; gap: 9px; margin-top: 13px; padding: 7px 11px; border: 1px solid var(--line); border-radius: var(--radius-1); background: var(--surface); color: var(--ink-soft); font-size: 12px; }
.recording-dot { width: 8px; height: 8px; border-radius: 50%; background: var(--danger); }
.recording-strip .text-button { margin-left: auto; }
.audio-preview { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 10px; margin-top: 13px; padding: 13px; border: 1px solid var(--line); border-radius: var(--radius-1); background: var(--surface); }
.audio-preview strong, .audio-preview small { display: block; }
.audio-preview strong { font-size: 12px; }
.audio-preview small { margin-top: 3px; color: var(--muted); font-size: 11px; }
.audio-actions { display: flex; gap: 14px; }
.audio-actions .text-button { font-size: 12px; }
.transcript-state { margin-top: 12px; color: var(--muted); font-size: 12px; }
.editor-footer { display: flex; justify-content: space-between; align-items: center; gap: 10px; margin-top: 20px; color: var(--muted); font-size: 11px; }
.editor-footer-actions { display: flex; align-items: center; gap: 13px; }
.editor-footer-actions .button { min-height: 44px; }
.detail-meta { margin: 20px 0 10px; }
.detail-tags { display: flex; flex-wrap: wrap; gap: 7px; margin-top: 12px; }
.detail-tag { display: inline-flex; align-items: center; min-height: 28px; padding: 3px 10px; border: 1px solid var(--line); border-radius: 99px; color: var(--muted); font-size: 12px; }
.detail-screen h1 { font-size: 35px; }
.detail-body { margin-top: 24px; color: var(--ink-soft); font-family: var(--font-reading); font-size: 18px; line-height: 1.8; white-space: pre-wrap; overflow-wrap: anywhere; }
.detail-audio { margin-top: 24px; padding: 15px 0; border-top: 1px solid var(--line); border-bottom: 1px solid var(--line); }
.detail-actions { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 24px; }
.detail-actions .button { flex: 1; }
.policy-copy { padding-top: 20px; }
.policy-copy h2 { margin: 23px 0 7px; font-family: var(--font-reading); font-size: 21px; font-weight: 400; }
.policy-copy p { margin: 0; color: var(--ink-soft); font-size: 14px; line-height: 1.7; }
.bottom-nav { position: fixed; z-index: 10; bottom: 0; left: 50%; width: min(100%, 720px); min-height: var(--nav-height); display: grid; grid-template-columns: repeat(4, 1fr); padding: 8px 13px calc(8px + env(safe-area-inset-bottom)); border-top: 1px solid var(--line); background: var(--surface); transform: translateX(-50%); }
.nav-item { min-width: 48px; min-height: 52px; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 4px; border: 0; border-radius: var(--radius-1); background: transparent; color: var(--muted); cursor: pointer; }
.nav-item svg { width: 20px; height: 20px; fill: none; stroke: currentColor; stroke-width: 1.65; stroke-linecap: round; stroke-linejoin: round; }
.nav-item span { font-size: 12px; line-height: 1.2; }
.nav-item.active { color: var(--primary-dark); background: var(--primary-soft); }
.toast { position: fixed; z-index: 30; left: 50%; bottom: calc(var(--nav-height) + env(safe-area-inset-bottom) + 14px); width: max-content; max-width: calc(100% - 38px); padding: 12px 16px; border: 1px solid var(--line); border-radius: 999px; background: var(--ink); color: var(--surface); font-size: 12px; text-align: center; transform: translateX(-50%); box-shadow: var(--shadow-soft); }
dialog { width: min(calc(100% - 34px), 420px); padding: 24px; border: 1px solid var(--line); border-radius: var(--radius-2); background: var(--surface); color: var(--ink); box-shadow: var(--shadow-dialog); }
dialog::backdrop { background: var(--scrim); }
dialog h2 { margin: 0; font-family: var(--font-reading); font-size: 29px; font-weight: 400; }
.dialog-copy { margin: 8px 0 17px; color: var(--muted); font-size: 13px; line-height: 1.55; }
.dialog-close { float: right; width: 36px; height: 36px; margin: -8px -8px 0 0; border: 0; border-radius: 50%; background: var(--surface-muted); color: var(--muted); font-size: 22px; cursor: pointer; }
.dialog-options { display: grid; gap: 8px; }
.dialog-options button { min-height: 48px; padding: 0 13px; border: 1px solid var(--line); border-radius: var(--radius-1); background: transparent; color: var(--ink); text-align: left; cursor: pointer; }
.dialog-actions { display: flex; justify-content: flex-end; gap: 10px; margin-top: 20px; }
@media (max-width: 390px) {
  #main-content { padding-inline: 17px; }
  .topbar { padding-inline: 17px; }
  .capture-panel { padding: 16px; }
  .voice-row { grid-template-columns: 1fr; }
  .voice-action { min-height: 64px; }
  .export-grid { grid-template-columns: 1fr; }
  .ask-submit-row { align-items: flex-start; }
}
@media (prefers-reduced-motion: reduce) {
  *, *::before, *::after { animation-duration: .01ms !important; animation-iteration-count: 1 !important; transition-duration: .01ms !important; scroll-behavior: auto !important; }
}
body.focus-mode .app-frame { padding-bottom: calc(20px + env(safe-area-inset-bottom)); }
body.focus-mode .bottom-nav { display: none; }


===== app/src/main/assets/www/app.js (2a94a24526393a3fada93c35691e40c5f5215802) =====
'use strict';

(() => {
  const APP_ORIGIN = 'https://appassets.androidplatform.net';
  const MODEL_URL = `${APP_ORIGIN}/model/shruti.cact`;
  const MODEL_SHA256 = 'b189e954aaed4a9fd41acbad3ac05e486381e96325b22a4c695b9ea5153d7065';
  const $ = (id) => document.getElementById(id);
  const ui = {
    screens: ['today', 'journal', 'ask', 'settings', 'editor', 'detail', 'policy'],
    entries: [], currentEntry: null, currentDetail: null,
    currentScreen: 'today', autosaveTimer: null, recorder: null, recordingStream: null,
    recordChunks: [], recordingStartedAt: 0, recordingTicker: null, audioObjectUrl: null,
    shrutiWorker: null, shrutiReady: false, pendingTranscription: null,
    pendingConfirm: null, nativeInfo: {},
  };

  function safeCall(fn, fallback) {
    try { return fn(); } catch (_) { return fallback; }
  }
  function toast(message) {
    const el = $('toast');
    el.textContent = String(message || '');
    el.hidden = false;
    clearTimeout(toast.timer);
    toast.timer = setTimeout(() => { el.hidden = true; }, 2800);
  }
  function nativeAvailable() { return typeof window.AndroidBridge !== 'undefined'; }
  function bridgeInfo() {
    if (!nativeAvailable()) return {};
    return safeCall(() => JSON.parse(AndroidBridge.deviceInfo()), {});
  }
  function makeId() {
    if (window.crypto && typeof crypto.randomUUID === 'function') return crypto.randomUUID();
    return `e${Date.now().toString(36)}${Math.random().toString(36).slice(2, 10)}`;
  }
  function wordCount(value) {
    const text = String(value || '').trim();
    return text ? text.split(/\s+/u).length : 0;
  }
  function dateLabel(timestamp, options = {}) {
    const date = new Date(Number(timestamp) || Date.now());
    return new Intl.DateTimeFormat(undefined, options).format(date);
  }
  function dateTimeLabel(timestamp) {
    return dateLabel(timestamp, { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' });
  }
  function shortDate(timestamp) {
    return dateLabel(timestamp, { day: 'numeric', month: 'short', year: 'numeric' });
  }
  function relativeExcerpt(body, limit = 150) {
    const text = String(body || '').replace(/\s+/gu, ' ').trim();
    return text.length > limit ? `${text.slice(0, limit).trimEnd()}…` : text;
  }
  function normalizedTokens(text) {
    const stop = new Set(['the','and','for','with','that','this','from','have','had','was','were','what','when','where','which','about','into','your','you','are','but','not','then','than','there','their','them','they','been','being','did','does','do','how','why','who','last','some','very','just','मेरे','मुझे','मेरा','मेरी','और','का','की','के','है','हैं','था','थी','थे','में','पर','से','को','यह','वह','क्या','कब','कहाँ','क्यों','कैसे','भी','तो','अब','एक','हो','रहा','रही','रहे']);
    return (String(text || '').toLocaleLowerCase().match(/[\p{L}\p{N}]+/gu) || []).filter((token) => token.length > 1 && !stop.has(token));
  }
  function makeEntry() {
    const now = Date.now();
    return { id: makeId(), title: '', body: '', created_at: now, updated_at: now, mood: '', tags: [], audio_file: '', duration_ms: 0 };
  }
  function readNativeEntries() {
    if (!nativeAvailable()) return [];
    const raw = safeCall(() => AndroidBridge.loadEntries(), '[]');
    return safeCall(() => JSON.parse(raw), []);
  }
  function refreshData() {
    ui.entries = readNativeEntries().sort((a, b) => Number(b.updated_at) - Number(a.updated_at));
    renderRecent();
    renderJournal();
    renderSettings();
  }
  function persistEntry(showSaved = false) {
    if (!ui.currentEntry || !nativeAvailable()) return false;
    const title = $('entry-title').value.trim();
    const body = $('entry-body').value;
    const entry = ui.currentEntry;
    if (!title && !body.trim() && !entry.audio_file) {
      $('save-state').textContent = 'Nothing to save yet';
      return false;
    }
    entry.title = title;
    entry.body = body;
    entry.tags = [...new Set($('entry-tags').value.split(',').map((tag) => tag.trim().slice(0, 40)).filter(Boolean))].slice(0, 20);
    entry.updated_at = Date.now();
    const saved = safeCall(() => JSON.parse(AndroidBridge.saveEntry(JSON.stringify(entry))), null);
    if (!saved || !saved.ok) {
      $('save-state').textContent = 'Could not save';
      return false;
    }
    ui.currentEntry = saved.entry || entry;
    $('save-state').textContent = showSaved ? 'Saved on this device' : 'Saving…';
    if (showSaved) refreshData();
    return true;
  }
  function scheduleAutosave() {
    $('word-count').textContent = `${wordCount($('entry-body').value)} words`;
    $('save-state').textContent = 'Unsaved changes';
    clearTimeout(ui.autosaveTimer);
    ui.autosaveTimer = setTimeout(() => {
      const saved = persistEntry(true);
      if (saved) $('save-state').textContent = 'Saved on this device';
    }, 650);
  }
  function setScreen(name, options = {}) {
    if (!ui.screens.includes(name)) return;
    if (name !== 'editor' && ui.currentScreen === 'editor' && ui.currentEntry) {
      clearTimeout(ui.autosaveTimer);
      persistEntry(true);
    }
    ui.currentScreen = name;
    for (const screen of ui.screens) {
      const el = $(`screen-${screen}`);
      if (!el) continue;
      const active = screen === name;
      el.classList.toggle('active', active);
      el.hidden = !active;
    }
    const focus = ['editor', 'detail', 'policy'].includes(name);
    document.body.classList.toggle('focus-mode', focus);
    document.querySelectorAll('.nav-item').forEach((button) => {
      const active = button.dataset.screen === name;
      button.classList.toggle('active', active);
      if (active) button.setAttribute('aria-current', 'page'); else button.removeAttribute('aria-current');
    });
    if (!focus) document.querySelector('.nav-item.active')?.focus({ preventScroll: true });
    if (!options.keepScroll) window.scrollTo({ top: 0, behavior: 'instant' });
    $('main-content').focus({ preventScroll: true });
  }
  function openEditor(entryId = null) {
    if (ui.currentScreen === 'editor') {
      clearTimeout(ui.autosaveTimer);
      persistEntry(true);
    }
    const existing = entryId ? ui.entries.find((entry) => entry.id === entryId) : null;
    ui.currentEntry = existing ? JSON.parse(JSON.stringify(existing)) : makeEntry();
    $('entry-title').value = ui.currentEntry.title || '';
    $('entry-tags').value = Array.isArray(ui.currentEntry.tags) ? ui.currentEntry.tags.join(', ') : '';
    $('entry-body').value = ui.currentEntry.body || '';
    $('editor-date').textContent = dateTimeLabel(ui.currentEntry.created_at);
    $('editor-duration').textContent = ui.currentEntry.duration_ms ? formatDuration(ui.currentEntry.duration_ms) : '';
    $('save-state').textContent = existing ? 'Saved on this device' : 'New entry';
    $('delete-entry').hidden = !existing;
    $('word-count').textContent = `${wordCount(ui.currentEntry.body)} words`;
    $('recording-strip').hidden = true;
    $('dictation-state').hidden = true;
    setAudioPreview();
    setScreen('editor');
    $('entry-title').focus({ preventScroll: true });
  }
  function goBackFromEditor() {
    clearTimeout(ui.autosaveTimer);
    persistEntry(true);
    stopRecordingIfNeeded();
    setScreen('today');
  }
  function openDetail(entryId) {
    const entry = ui.entries.find((item) => item.id === entryId);
    if (!entry) return;
    ui.currentDetail = entry;
    $('detail-date').textContent = dateTimeLabel(entry.created_at);
    $('detail-title').textContent = entry.title || 'Untitled entry';
    const tags = Array.isArray(entry.tags) ? entry.tags.filter(Boolean) : [];
    const tagBox = $('detail-tags');
    tagBox.replaceChildren();
    tags.forEach((tag) => { const chip = document.createElement('span'); chip.className = 'detail-tag'; chip.textContent = tag; tagBox.appendChild(chip); });
    tagBox.hidden = tags.length === 0;
    $('detail-body').textContent = entry.body || '';
    $('detail-audio').hidden = !entry.audio_file;
    setScreen('detail');
  }
  function formatDuration(ms) {
    const seconds = Math.max(0, Math.floor((Number(ms) || 0) / 1000));
    return `${Math.floor(seconds / 60).toString().padStart(2, '0')}:${(seconds % 60).toString().padStart(2, '0')}`;
  }
  function createEntryItem(entry) {
    const item = document.createElement('article');
    item.className = 'entry-item';
    const open = document.createElement('button');
    open.type = 'button';
    open.className = 'entry-open';
    open.addEventListener('click', () => openDetail(entry.id));
    const title = document.createElement('span');
    title.className = 'entry-title';
    title.textContent = entry.title || relativeExcerpt(entry.body, 54) || 'Untitled entry';
    const excerpt = document.createElement('span');
    excerpt.className = 'entry-excerpt';
    excerpt.textContent = relativeExcerpt(entry.body || 'Voice note', 142);
    const date = document.createElement('span');
    date.className = 'entry-date';
    date.textContent = shortDate(entry.updated_at || entry.created_at);
    open.append(title, excerpt, date);
    const side = document.createElement('div');
    side.className = 'entry-side';
    if (entry.audio_file) {
      const marker = document.createElement('span');
      marker.className = 'entry-audio-mark';
      marker.textContent = 'Voice';
      side.appendChild(marker);
    }
    const exportButton = document.createElement('button');
    exportButton.type = 'button';
    exportButton.className = 'entry-export';
    exportButton.setAttribute('aria-label', `Export ${entry.title || 'journal entry'}`);
    exportButton.title = 'Export this entry';
    const exportSvg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    exportSvg.setAttribute('viewBox', '0 0 24 24');
    const path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
    path.setAttribute('d', 'M12 3v12m-4-4 4 4 4-4M5 17v3h14v-3');
    path.setAttribute('fill', 'none'); path.setAttribute('stroke', 'currentColor'); path.setAttribute('stroke-width', '1.7'); path.setAttribute('stroke-linecap', 'round'); path.setAttribute('stroke-linejoin', 'round');
    exportSvg.appendChild(path); exportButton.appendChild(exportSvg);
    exportButton.addEventListener('click', () => showEntryExport(entry.id));
    side.appendChild(exportButton);
    item.append(open, side);
    return item;
  }
  function renderEntryList(target, entries) {
    target.replaceChildren();
    entries.forEach((entry) => target.appendChild(createEntryItem(entry)));
  }
  function renderRecent() {
    const entries = ui.entries.slice(0, 3);
    renderEntryList($('recent-list'), entries);
    $('today-empty').hidden = entries.length > 0;
  }
  function renderJournal() {
    const query = $('journal-search').value.trim().toLocaleLowerCase();
    const filtered = ui.entries.filter((entry) => !query || `${entry.title || ''} ${entry.body || ''} ${(entry.tags || []).join(' ')}`.toLocaleLowerCase().includes(query));
    renderEntryList($('journal-list'), filtered);
    $('journal-count').textContent = `${filtered.length} ${filtered.length === 1 ? 'entry' : 'entries'}`;
    $('journal-empty').hidden = filtered.length > 0;
    $('clear-search').hidden = !query;
  }
  function renderSettings() {
    const info = ui.nativeInfo || bridgeInfo();
    $('native-speech-value').textContent = info.onDeviceSpeechRecognizer ? 'Available' : 'Not available';
    $('native-speech-status').textContent = info.onDeviceSpeechRecognizer ? 'Your phone exposes an on-device recogniser.' : 'Install the local Shruti pack as a fallback.';
    if (info.hasShrutiModel) {
      $('shruti-status').textContent = 'Installed. Transcription runs locally.';
      $('load-shruti').textContent = 'Load local speech pack';
    } else {
      $('shruti-status').textContent = 'Optional download. Audio is not uploaded.';
      $('load-shruti').textContent = 'Install 29.5 MB pack';
    }
    $('app-lock').checked = Boolean(info.appLockEnabled);
    $('screen-protection').checked = Boolean(info.screenProtectionEnabled);
    const reminder = info.reminder || {};
    $('reminder-enabled').checked = Boolean(reminder.enabled);
    if (reminder.frequency) $('reminder-frequency').value = reminder.frequency;
    if (reminder.weekday) $('reminder-day').value = String(reminder.weekday);
    if (reminder.hour !== undefined && reminder.minute !== undefined) {
      $('reminder-time').value = `${String(reminder.hour).padStart(2, '0')}:${String(reminder.minute).padStart(2, '0')}`;
    }
    $('reminder-status').textContent = reminder.enabled && reminder.nextAt ? `Next reminder ${dateTimeLabel(reminder.nextAt)}.` : 'No reminder scheduled.';
    updateReminderDayVisibility();
  }
  function updateReminderDayVisibility() {
    $('reminder-day-wrap').hidden = $('reminder-frequency').value === 'daily';
  }
  function openAskResult(entryId) { openDetail(entryId); }
  function runJournalSearch(question) {
    const terms = normalizedTokens(question);
    if (!terms.length) { $('ask-results').replaceChildren(); $('ask-results').textContent = 'Add a few words to search your entries.'; return; }
    const now = Date.now();
    const scored = ui.entries.map((entry) => {
      const title = String(entry.title || '').toLocaleLowerCase();
      const body = String(entry.body || '').toLocaleLowerCase();
      const all = `${title} ${body}`;
      let hits = 0;
      let score = 0;
      for (const term of terms) {
        const inTitle = title.includes(term);
        const inBody = body.includes(term);
        if (inTitle || inBody) hits++;
        if (inTitle) score += 4;
        if (inBody) score += Math.min(3, (all.split(term).length - 1));
      }
      if (terms.length && hits === terms.length) score += 2;
      const ageDays = Math.max(0, (now - Number(entry.updated_at || entry.created_at)) / 86400000);
      score += Math.max(0, 1 - ageDays / 365) * .35;
      if (/last month|pichhle mahine|पिछले महीने/u.test(question)) {
        const age = (now - Number(entry.created_at)) / 86400000;
        if (age > 31 || age < 0) score = 0;
      } else if (/last week|pichhle hafte|पिछले हफ्ते/u.test(question)) {
        const age = (now - Number(entry.created_at)) / 86400000;
        if (age > 7 || age < 0) score = 0;
      }
      return { entry, score, hits };
    }).filter((result) => result.score > 0).sort((a, b) => b.score - a.score).slice(0, 5);
    const container = $('ask-results');
    container.replaceChildren();
    const heading = document.createElement('p'); heading.className = 'answer-intro';
    heading.textContent = scored.length ? `I found ${scored.length} ${scored.length === 1 ? 'entry' : 'entries'} worth revisiting.` : 'I couldn’t find a close match.';
    const hint = document.createElement('p'); hint.className = 'answer-hint';
    hint.textContent = scored.length ? 'These are the passages that matched your words. Open an entry to read it in full.' : 'Try a simpler word, a name, or a phrase you remember using.';
    container.append(heading, hint);
    scored.forEach(({ entry }) => {
      const result = document.createElement('article'); result.className = 'ask-result';
      const title = document.createElement('button'); title.type = 'button'; title.textContent = entry.title || 'Untitled entry';
      title.addEventListener('click', () => openAskResult(entry.id));
      const excerpt = document.createElement('p'); excerpt.textContent = relativeExcerpt(entry.body, 220);
      const date = document.createElement('small'); date.textContent = shortDate(entry.created_at);
      result.append(title, excerpt, date); container.appendChild(result);
    });
  }
  function showConfirm(title, copy, action, destructive = false) {
    $('confirm-title').textContent = title;
    $('confirm-copy').textContent = copy;
    $('confirm-accept').textContent = destructive ? 'Delete permanently' : 'Continue';
    $('confirm-accept').classList.toggle('button-danger', destructive);
    $('confirm-accept').classList.toggle('button-primary', !destructive);
    ui.pendingConfirm = action;
    $('confirm-dialog').showModal();
  }
  function showEntryExport(entryId) {
    ui.currentDetail = ui.entries.find((entry) => entry.id === entryId) || ui.currentDetail;
    $('export-entry-audio').hidden = !ui.currentDetail?.audio_file;
    $('entry-export-dialog').showModal();
  }
  function startDeviceDictation(languageTag = 'auto') {
    if (!nativeAvailable()) { toast('Phone speech recognition is available inside the Android app.'); return; }
    if (!ui.currentEntry) openEditor();
    $('dictation-state').hidden = false;
    $('dictation-state').textContent = 'Listening with the phone’s on-device recogniser…';
    AndroidBridge.startDeviceDictation(languageTag);
  }
  function startShrutiWorker() {
    if (ui.shrutiWorker) return ui.shrutiWorker;
    ui.shrutiWorker = new Worker('shruti-worker.js');
    ui.shrutiWorker.addEventListener('message', onShrutiMessage);
    ui.shrutiWorker.addEventListener('error', (event) => {
      $('shruti-status').textContent = 'Speech engine could not start.';
      toast(event.message || 'The local speech engine failed to start.');
    });
    return ui.shrutiWorker;
  }
  function ensureShrutiReady() {
    if (ui.shrutiReady) return Promise.resolve(true);
    if (!ui.nativeInfo.hasShrutiModel) {
      toast('Install the offline speech pack in Settings first.');
      return Promise.resolve(false);
    }
    const worker = startShrutiWorker();
    $('shruti-status').textContent = 'Loading the speech engine…';
    worker.postMessage({ type: 'init', url: MODEL_URL, sha256: MODEL_SHA256, bytes: 30932992 });
    return new Promise((resolve) => {
      ui.pendingEngineResolve = resolve;
      ui.engineTimeout = setTimeout(() => { if (ui.pendingEngineResolve) { ui.pendingEngineResolve(false); ui.pendingEngineResolve = null; } }, 45000);
    });
  }
  function onShrutiMessage(event) {
    const msg = event.data || {};
    if (msg.type === 'progress') {
      const total = msg.total || 1;
      $('shruti-progress').hidden = false;
      $('shruti-progress').textContent = `Loading ${Math.round(msg.loaded / total * 100)}%`;
      return;
    }
    if (msg.type === 'ready') {
      ui.shrutiReady = true;
      $('shruti-status').textContent = 'Ready. Speech is processed on this device.';
      $('shruti-progress').hidden = true;
      if (ui.pendingEngineResolve) { clearTimeout(ui.engineTimeout); ui.pendingEngineResolve(true); ui.pendingEngineResolve = null; }
      return;
    }
    if (msg.type === 'result') {
      if (ui.pendingTranscription && String(ui.pendingTranscription.id) === String(msg.id)) {
        const current = $('entry-body').value.trim();
        const transcript = String(msg.text || '').trim();
        $('entry-body').value = current ? `${current}\n\n${transcript}` : transcript;
        if (ui.currentEntry) {
          ui.currentEntry.audio_file = ui.pendingTranscription.audioFile;
          ui.currentEntry.duration_ms = ui.pendingTranscription.duration;
        }
        scheduleAutosave();
        $('dictation-state').hidden = false;
        $('dictation-state').textContent = `Transcribed locally in ${(Number(msg.ms || 0) / 1000).toFixed(1)} seconds. Please review the wording.`;
        toast('Transcript ready. Please review it.');
        ui.pendingTranscription = null;
      }
      return;
    }
    if (msg.type === 'error') {
      if (msg.stage === 'init' && ui.pendingEngineResolve) { clearTimeout(ui.engineTimeout); ui.pendingEngineResolve(false); ui.pendingEngineResolve = null; }
      $('shruti-status').textContent = `Speech pack error: ${String(msg.message || 'Unknown error')}`;
      $('dictation-state').hidden = false;
      $('dictation-state').textContent = String(msg.message || 'The local transcription failed.');
      ui.pendingTranscription = null;
      toast('Local transcription could not be completed.');
    }
  }
  async function blobToPcm(blob) {
    const AudioContextClass = window.AudioContext || window.webkitAudioContext;
    if (!AudioContextClass) throw new Error('Audio processing is not available in this WebView.');
    const context = new AudioContextClass();
    try {
      const decoded = await context.decodeAudioData(await blob.arrayBuffer());
      const channels = Array.from({ length: decoded.numberOfChannels }, (_, i) => decoded.getChannelData(i));
      const length = decoded.length;
      const mono = new Float32Array(length);
      for (let i = 0; i < length; i++) {
        let sample = 0;
        for (const channel of channels) sample += channel[i] || 0;
        mono[i] = sample / Math.max(1, channels.length);
      }
      const ratio = decoded.sampleRate / 16000;
      const outLength = Math.floor(mono.length / ratio);
      const pcm = new Float32Array(outLength);
      for (let i = 0; i < outLength; i++) {
        const pos = i * ratio;
        const left = Math.floor(pos);
        const fraction = pos - left;
        const right = Math.min(left + 1, mono.length - 1);
        pcm[i] = mono[left] * (1 - fraction) + mono[right] * fraction;
      }
      return pcm;
    } finally {
      await context.close().catch(() => {});
    }
  }
  async function transcribeCurrentAudio() {
    if (!ui.currentEntry?.audio_file || !nativeAvailable()) { toast('There is no saved voice note for this entry.'); return; }
    const ready = await ensureShrutiReady();
    if (!ready) return;
    $('dictation-state').hidden = false;
    $('dictation-state').textContent = 'Preparing your voice note for local transcription…';
    try {
      const base64 = AndroidBridge.getAudioBase64(ui.currentEntry.id);
      if (!base64) throw new Error('The original recording could not be read.');
      const binary = atob(base64);
      const bytes = new Uint8Array(binary.length);
      for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
      const blob = new Blob([bytes], { type: 'audio/webm' });
      bytes.fill(0);
      const pcm = await blobToPcm(blob);
      if (!pcm.length) throw new Error('The voice note is empty.');
      ui.pendingTranscription = { id: ui.currentEntry.id, audioFile: ui.currentEntry.audio_file, duration: ui.currentEntry.duration_ms };
      $('dictation-state').textContent = 'Transcribing locally. Your audio is staying on this device…';
      startShrutiWorker().postMessage({ type: 'transcribe', id: ui.currentEntry.id, pcm }, [pcm.buffer]);
    } catch (error) {
      $('dictation-state').textContent = error.message || 'Could not transcribe the recording.';
      toast('Could not transcribe this recording.');
    }
  }
  function base64FromBlob(blob) {
    return new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onerror = () => reject(new Error('The recording could not be prepared.'));
      reader.onload = () => resolve(String(reader.result).split(',')[1] || '');
      reader.readAsDataURL(blob);
    });
  }
  async function startRecording() {
    if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === 'undefined') {
      toast('Voice recording is not supported by this phone’s WebView.'); return;
    }
    if (!ui.currentEntry) openEditor();
    if (!ui.currentEntry) return;
    try {
      ui.recordingStream = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true } });
      const mime = MediaRecorder.isTypeSupported('audio/webm;codecs=opus') ? 'audio/webm;codecs=opus' : 'audio/webm';
      ui.recorder = new MediaRecorder(ui.recordingStream, { mimeType: mime, audioBitsPerSecond: 64000 });
      ui.recordChunks = [];
      ui.recordingStartedAt = Date.now();
      ui.recorder.addEventListener('dataavailable', (event) => { if (event.data && event.data.size) ui.recordChunks.push(event.data); });
      ui.recorder.addEventListener('stop', async () => {
        clearInterval(ui.recordingTicker);
        ui.recordingStream?.getTracks().forEach((track) => track.stop());
        ui.recordingStream = null;
        $('recording-strip').hidden = true;
        const duration = Date.now() - ui.recordingStartedAt;
        const blob = new Blob(ui.recordChunks, { type: 'audio/webm' });
        ui.recordChunks = [];
        if (!blob.size) { toast('No audio was captured.'); return; }
        if (blob.size > 18 * 1024 * 1024) { toast('This recording is too large to save. Try a shorter note.'); return; }
        try {
          const base64 = await base64FromBlob(blob);
          const result = JSON.parse(AndroidBridge.saveAudio(ui.currentEntry.id, base64));
          if (!result.ok) throw new Error(result.message || 'Recording could not be saved.');
          ui.currentEntry.audio_file = `${ui.currentEntry.id}.enc`;
          ui.currentEntry.duration_ms = duration;
          persistEntry(true);
          setAudioPreview();
          $('dictation-state').hidden = false;
          $('dictation-state').textContent = 'Original voice note saved privately on this device. You can transcribe it with the optional offline speech pack.';
          toast('Voice note saved on this device.');
        } catch (error) { toast(error.message || 'Could not save the voice note.'); }
      }, { once: true });
      ui.recorder.start(1000);
      $('recording-strip').hidden = false;
      $('recording-time').textContent = '00:00';
      $('recording-strip').scrollIntoView({ behavior: 'smooth', block: 'nearest' });
      ui.recordingTicker = setInterval(() => { $('recording-time').textContent = formatDuration(Date.now() - ui.recordingStartedAt); }, 500);
    } catch (error) {
      ui.recordingStream?.getTracks().forEach((track) => track.stop());
      ui.recordingStream = null;
      toast(error.name === 'NotAllowedError' ? 'Microphone permission is needed to record.' : 'Could not start the recording.');
    }
  }
  function stopRecordingIfNeeded() {
    if (ui.recorder && ui.recorder.state !== 'inactive') {
      try { ui.recorder.stop(); } catch (_) {}
    }
  }
  function setAudioPreview() {
    const hasAudio = Boolean(ui.currentEntry?.audio_file);
    $('audio-preview').hidden = !hasAudio;
    if (hasAudio) $('audio-duration-label').textContent = ui.currentEntry.duration_ms ? formatDuration(ui.currentEntry.duration_ms) : 'Original voice note';
  }
  async function playAudioForEntry(entry) {
    if (!entry?.audio_file || !nativeAvailable()) { toast('No original voice note is attached.'); return; }
    try {
      const base64 = AndroidBridge.getAudioBase64(entry.id);
      if (!base64) throw new Error('The voice note could not be read.');
      const binary = atob(base64);
      const bytes = new Uint8Array(binary.length);
      for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
      const blob = new Blob([bytes], { type: 'audio/webm' });
      bytes.fill(0);
      if (ui.audioObjectUrl) URL.revokeObjectURL(ui.audioObjectUrl);
      ui.audioObjectUrl = URL.createObjectURL(blob);
      const audio = new Audio(ui.audioObjectUrl);
      const release = () => {
        if (ui.audioObjectUrl) URL.revokeObjectURL(ui.audioObjectUrl);
        ui.audioObjectUrl = null;
      };
      audio.addEventListener('ended', release, { once: true });
      audio.addEventListener('error', release, { once: true });
      await audio.play();
    } catch (error) { toast(error.message || 'Audio playback failed.'); }
  }
  function exportSingle(entry, format) {
    if (!nativeAvailable()) return toast('Export is available in the Android app.');
    if (format === 'audio') AndroidBridge.exportEntryAudio(entry.id);
    else AndroidBridge.exportJournal(JSON.stringify(entry), format);
  }
  function exportAll(format) {
    if (!nativeAvailable()) return toast('Export is available in the Android app.');
    AndroidBridge.exportAll(format);
    $('export-status').textContent = 'Choose where Android should save your export.';
  }
  function installShruti() {
    if (!nativeAvailable()) return toast('The offline speech pack can be installed in the Android app.');
    if (ui.nativeInfo.hasShrutiModel) {
      ensureShrutiReady().then((ready) => toast(ready ? 'The local speech engine is ready.' : 'Could not load the speech engine.'));
      return;
    }
    $('shruti-progress').hidden = false;
    $('shruti-progress').textContent = 'Starting…';
    $('load-shruti').disabled = true;
    AndroidBridge.downloadShrutiModel();
  }
  function saveReminder() {
    const enabled = $('reminder-enabled').checked;
    const frequency = $('reminder-frequency').value;
    const weekday = Number($('reminder-day').value);
    const [hour, minute] = $('reminder-time').value.split(':').map(Number);
    if (!nativeAvailable()) return toast('Reminders are available in the Android app.');
    const result = safeCall(() => JSON.parse(AndroidBridge.setExportReminder(enabled, frequency, weekday, hour, minute)), { ok: false });
    if (!result.ok) { toast(result.message || 'Could not save the reminder.'); return; }
    ui.nativeInfo = bridgeInfo();
    renderSettings();
    toast(enabled ? 'Export reminder saved.' : 'Export reminder turned off.');
  }
  function deleteAllEntries() {
    if (!nativeAvailable()) return;
    const result = safeCall(() => JSON.parse(AndroidBridge.deleteAllEntries()), { ok: false });
    if (result.ok) {
      ui.currentEntry = null; ui.entries = []; refreshData();
      toast('All journal data has been deleted.'); setScreen('today');
    } else toast('Could not delete journal data.');
  }
  function handleEntryDelete() {
    if (!ui.currentEntry || !nativeAvailable()) return;
    const result = safeCall(() => JSON.parse(AndroidBridge.deleteEntry(ui.currentEntry.id)), { ok: false });
    if (result.ok) { ui.currentEntry = null; refreshData(); toast('Entry deleted.'); setScreen('journal'); }
    else toast('Could not delete this entry.');
  }
  function renderSettingsFromDevice() {
    ui.nativeInfo = bridgeInfo();
    renderSettings();
    if (ui.nativeInfo.hasShrutiModel) $('shruti-status').textContent = 'Speech pack installed. Load when needed.';
    if (nativeAvailable()) {
      const voices = safeCall(() => JSON.parse(AndroidBridge.offlineTtsVoices()), []);
      $('tts-status').textContent = voices.length ? `${voices.length} offline voice(s) installed for Hindi or English.` : 'No Hindi/English offline voice found yet.';
    }
  }
  function wireEvents() {
    document.querySelectorAll('.nav-item').forEach((button) => button.addEventListener('click', () => {
      const name = button.dataset.screen;
      if (name === 'settings') renderSettingsFromDevice();
      setScreen(name);
    }));
    $('home-brand').addEventListener('click', () => setScreen('today'));
    $('lock-shortcut').addEventListener('click', () => { renderSettingsFromDevice(); setScreen('settings'); });
    $('see-all').addEventListener('click', () => setScreen('journal'));
    $('open-editor').addEventListener('click', () => openEditor());
    $('quick-note').addEventListener('keydown', (event) => { if ((event.ctrlKey || event.metaKey) && event.key === 'Enter') $('save-quick-note').click(); });
    $('save-quick-note').addEventListener('click', () => {
      const body = $('quick-note').value.trim();
      if (!body) return toast('Write a thought first.');
      const entry = makeEntry(); entry.body = body;
      const result = safeCall(() => JSON.parse(AndroidBridge.saveEntry(JSON.stringify(entry))), { ok: false });
      if (!result.ok) return toast('Could not save your thought.');
      $('quick-note').value = ''; refreshData(); toast('Saved on this device.');
    });
    $('today-record').addEventListener('click', () => { openEditor(); startRecording(); });
    $('today-dictate').addEventListener('click', () => { openEditor(); setTimeout(() => startDeviceDictation('auto'), 120); });
    $('entry-title').addEventListener('input', scheduleAutosave);
    $('entry-tags').addEventListener('input', scheduleAutosave);
    $('entry-body').addEventListener('input', scheduleAutosave);
    $('editor-back').addEventListener('click', goBackFromEditor);
    $('finish-entry').addEventListener('click', () => { clearTimeout(ui.autosaveTimer); if (persistEntry(true)) { toast('Entry saved.'); setScreen('today'); } else if (!ui.currentEntry?.audio_file) toast('Write or record something before saving.'); else setScreen('today'); });
    $('editor-dictate').addEventListener('click', () => startDeviceDictation('auto'));
    $('editor-record').addEventListener('click', () => ui.recorder && ui.recorder.state !== 'inactive' ? stopRecordingIfNeeded() : startRecording());
    $('stop-recording').addEventListener('click', stopRecordingIfNeeded);
    $('editor-read').addEventListener('click', () => { const body = $('entry-body').value; if (body.trim()) AndroidBridge.speak(body, /[\u0900-\u097F]/u.test(body) ? 'hi-IN' : 'en-IN'); else toast('There is no text to read yet.'); });
    $('play-audio').addEventListener('click', () => playAudioForEntry(ui.currentEntry));
    $('transcribe-audio').addEventListener('click', transcribeCurrentAudio);
    $('remove-audio').addEventListener('click', () => showConfirm('Remove this recording?', 'The original voice note will be deleted from this device. The written entry will remain.', () => {
      if (nativeAvailable()) AndroidBridge.deleteEntryAudio(ui.currentEntry.id);
      ui.currentEntry.audio_file = ''; ui.currentEntry.duration_ms = 0; persistEntry(true); setAudioPreview(); toast('Recording removed.');
    }, true));
    $('delete-entry').addEventListener('click', () => showConfirm('Delete this entry?', 'The entry and its original recording will be permanently removed from this device.', handleEntryDelete, true));
    $('journal-search').addEventListener('input', renderJournal);
    $('clear-search').addEventListener('click', () => { $('journal-search').value = ''; renderJournal(); $('journal-search').focus(); });
    $('journal-export-all').addEventListener('click', () => setScreen('settings'));
    $('ask-form').addEventListener('submit', (event) => { event.preventDefault(); runJournalSearch($('ask-question').value.trim()); });
    document.querySelectorAll('[data-question]').forEach((button) => button.addEventListener('click', () => { $('ask-question').value = button.dataset.question; runJournalSearch(button.dataset.question); }));
    $('detail-back').addEventListener('click', () => setScreen('journal'));
    $('detail-edit').addEventListener('click', () => openEditor(ui.currentDetail?.id));
    $('detail-read').addEventListener('click', () => {
      const body = `${ui.currentDetail?.title || ''}. ${ui.currentDetail?.body || ''}`.trim();
      AndroidBridge.speak(body, /[\u0900-\u097F]/u.test(body) ? 'hi-IN' : 'en-IN');
    });
    $('detail-export').addEventListener('click', () => showEntryExport(ui.currentDetail?.id));
    $('detail-play-audio').addEventListener('click', () => playAudioForEntry(ui.currentDetail));
    $('entry-export-dialog').querySelectorAll('[data-entry-export]').forEach((button) => button.addEventListener('click', () => {
      $('entry-export-dialog').close();
      if (ui.currentDetail) exportSingle(ui.currentDetail, button.dataset.entryExport);
      else if (ui.currentEntry) exportSingle(ui.currentEntry, button.dataset.entryExport);
    }));
    document.querySelectorAll('[data-export]').forEach((button) => button.addEventListener('click', () => exportAll(button.dataset.export)));
    $('reminder-frequency').addEventListener('change', updateReminderDayVisibility);
    $('save-reminder').addEventListener('click', saveReminder);
    $('load-shruti').addEventListener('click', installShruti);
    $('check-tts').addEventListener('click', () => {
      const voices = safeCall(() => JSON.parse(AndroidBridge.offlineTtsVoices()), []);
      $('tts-status').textContent = voices.length ? voices.map((voice) => `${voice.locale}`).join(', ') : 'No offline Hindi or English voice is installed. Check Android Text-to-speech settings.';
    });
    $('app-lock').addEventListener('change', (event) => {
      if (nativeAvailable()) {
        const response = JSON.parse(AndroidBridge.setAppLock(event.target.checked));
        if (!response.ok) { event.target.checked = false; toast(response.message || 'Could not enable app lock.'); }
        else if (!event.target.checked) toast('App lock disabled.');
      }
    });
    $('screen-protection').addEventListener('change', (event) => {
      if (nativeAvailable()) AndroidBridge.setScreenProtection(event.target.checked);
      toast(event.target.checked ? 'Screen protection enabled.' : 'Screen protection disabled.');
    });
    $('delete-all').addEventListener('click', () => showConfirm('Delete every journal?', 'This permanently removes all entries and voice recordings from this app. Export a backup first if you may want them later.', deleteAllEntries, true));
    $('confirm-cancel').addEventListener('click', () => { ui.pendingConfirm = null; $('confirm-dialog').close(); });
    $('confirm-accept').addEventListener('click', () => { const fn = ui.pendingConfirm; ui.pendingConfirm = null; $('confirm-dialog').close(); if (fn) fn(); });
    $('import-backup').addEventListener('click', () => { if (nativeAvailable()) AndroidBridge.importBackup(); });
    $('show-privacy').addEventListener('click', () => setScreen('policy'));
    $('policy-back').addEventListener('click', () => setScreen('settings'));
    $('reminder-frequency').value = 'weekly';
  }

  window.onNativeDictationStarted = () => { $('dictation-state').hidden = false; $('dictation-state').textContent = 'Listening… speak naturally.'; };
  window.onNativeDictationPartial = (text) => { $('dictation-state').hidden = false; $('dictation-state').textContent = String(text || 'Listening…'); };
  window.onNativeDictationWorking = () => { $('dictation-state').hidden = false; $('dictation-state').textContent = 'Finishing the on-device transcript…'; };
  window.onNativeDictationResult = (text) => {
    const transcript = String(text || '').trim();
    if (transcript) {
      const current = $('entry-body').value.trim();
      $('entry-body').value = current ? `${current}\n${transcript}` : transcript;
      scheduleAutosave();
      $('dictation-state').textContent = 'Added from your phone’s on-device recogniser. Review the wording.';
    } else $('dictation-state').textContent = 'No words were recognised. Try again or record a voice note.';
  };
  window.onNativeDictationError = (message) => { $('dictation-state').hidden = false; $('dictation-state').textContent = String(message || 'On-device dictation stopped.'); toast(String(message || 'Dictation stopped.')); };
  window.onNativeTtsError = (message) => toast(String(message || 'No offline voice is available.'));
  window.onNativeTtsStarted = () => toast('Reading with an installed offline voice.');
  window.onShrutiDownloadProgress = (loaded, total) => {
    $('shruti-progress').hidden = false;
    $('shruti-progress').textContent = total ? `${Math.round(loaded / total * 100)}% downloaded` : 'Downloading…';
  };
  window.onShrutiDownloadFinished = (ok, message) => {
    $('load-shruti').disabled = false;
    $('shruti-progress').hidden = true;
    ui.nativeInfo = bridgeInfo();
    if (ok) {
      $('shruti-status').textContent = 'Installed and verified. Load when you need transcription.';
      $('load-shruti').textContent = 'Load local speech pack';
      toast('Offline speech pack installed.');
    } else {
      $('shruti-status').textContent = String(message || 'The speech pack could not be installed.');
      toast(String(message || 'Download failed.'));
    }
  };
  window.onBackupImported = (ok, message) => { if (ok) { refreshData(); toast('Backup restored.'); } else toast(message || 'Backup could not be restored.'); };
  window.onExportFinished = (ok, message) => { $('export-status').textContent = String(message || (ok ? 'Export saved.' : 'Export cancelled.')); if (ok) toast('Export saved to your chosen location.'); };
  window.openExportsFromReminder = () => { renderSettingsFromDevice(); setScreen('settings'); $('export-status').textContent = 'Your reminder is here. Choose an export format and save a copy.'; };
  window.onAppLockResult = (unlocked) => { if (!unlocked) document.body.classList.add('locked-state'); else document.body.classList.remove('locked-state'); };
  window.onAppLockSettingResult = (enabled) => {
    $('app-lock').checked = Boolean(enabled);
    toast(enabled ? 'App lock enabled.' : 'App lock was not enabled.');
  };
  window.refreshDeviceStatus = () => renderSettingsFromDevice();
  window.handleSystemBack = () => {
    if (ui.currentScreen === 'editor') goBackFromEditor();
    else if (ui.currentScreen === 'detail') setScreen('journal');
    else if (ui.currentScreen === 'policy') setScreen('settings');
    else if (ui.currentScreen !== 'today') setScreen('today');
    else if (nativeAvailable()) AndroidBridge.exitApp();
  };

  function init() {
    if (!nativeAvailable()) {
      toast('Aks runs inside its Android app.');
      return;
    }
    ui.nativeInfo = bridgeInfo();
    ui.entries = readNativeEntries().sort((a, b) => Number(b.updated_at) - Number(a.updated_at));
    $('today-date').textContent = dateLabel(Date.now(), { weekday: 'long', day: 'numeric', month: 'long' });
    wireEvents();
    renderRecent();
    renderJournal();
    renderSettingsFromDevice();
    const params = new URLSearchParams(window.location.search);
    if (params.get('open') === 'exports') window.openExportsFromReminder();
    if (ui.nativeInfo.hasShrutiModel) $('shruti-status').textContent = 'Installed. Load when you need transcription.';
  }
  document.addEventListener('DOMContentLoaded', init, { once: true });
})();
