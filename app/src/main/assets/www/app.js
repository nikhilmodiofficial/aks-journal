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
