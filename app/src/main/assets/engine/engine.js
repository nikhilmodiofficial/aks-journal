'use strict';
// Relays strings between the app (aksEngine message channel) and the Shruti worker.
// No DOM, no network beyond the bundled engine and the local model file.
(() => {
  const port = window.aksEngine;
  if (!port) return;
  const send = (msg) => port.postMessage(JSON.stringify(msg));
  const worker = new Worker('shruti-worker.js');
  worker.onmessage = (e) => { if (e.data && e.data.type !== 'progress') send(e.data); };
  worker.onerror = (e) => send({ type: 'error', stage: 'init', message: String(e.message || 'Speech engine failed.') });

  function toFloats(b64) {
    const bin = atob(b64);
    const out = new Float32Array(bin.length >> 1);
    for (let i = 0; i < out.length; i++) {
      let v = bin.charCodeAt(2 * i) | (bin.charCodeAt(2 * i + 1) << 8);
      if (v >= 32768) v -= 65536;
      out[i] = v / 32768;
    }
    return out;
  }

  port.onmessage = (event) => {
    let msg;
    try { msg = JSON.parse(event.data); } catch (_) { return; }
    if (msg.type === 'init') {
      worker.postMessage({ type: 'init', url: '/model/shruti.cact', sha256: msg.sha256, bytes: msg.bytes });
    } else if (msg.type === 'transcribe') {
      const pcm = toFloats(String(msg.pcm || ''));
      worker.postMessage({ type: 'transcribe', id: msg.id, pcm, language: null }, [pcm.buffer]);
    }
  };
  send({ type: 'hello' });
})();
