/*
 * Shruti local speech worker.
 * Uses the Apache-2.0 WebAssembly engine from Udgam Labs' pinned Shruti example.
 * The model is downloaded by the Android host after explicit user action and
 * is served from app-private storage. This worker never opens an external URL.
 */
'use strict';
importScripts('needle/needle.js');

const SAMPLE_RATE = 16000;
const MODEL_MAGIC = [0x84, 0x2a, 0xe1, 0x05];
let engine = null;
let loaded = false;
const encoder = new TextEncoder();

function send(message) { self.postMessage(message); }
function isModel(bytes) {
  if (!bytes || bytes.length < 1024) return false;
  return MODEL_MAGIC.every((value, index) => bytes[index] === value);
}
async function sha256Hex(bytes) {
  const digest = new Uint8Array(await self.crypto.subtle.digest('SHA-256', bytes));
  return Array.from(digest, (byte) => byte.toString(16).padStart(2, '0')).join('');
}
function engineError() {
  try { return engine.UTF8ToString(engine._needle_last_error()) || 'The speech engine reported an error.'; }
  catch (_) { return 'The speech engine reported an error.'; }
}
function allocate(bytes) {
  const pointer = engine._malloc(Math.max(4, bytes));
  if (!pointer) throw new Error('Not enough memory to process this recording.');
  return pointer;
}
function copyBytes(bytes) {
  const pointer = allocate(bytes.length);
  engine.HEAPU8.set(bytes, pointer);
  return pointer;
}

async function loadModel(message) {
  const modelUrl = new URL(message.url, self.location.href);
  if (modelUrl.origin !== self.location.origin || !modelUrl.pathname.endsWith('/model/shruti.cact')) {
    throw new Error('The local speech model path is not trusted.');
  }
  send({ type: 'progress', loaded: 0, total: message.bytes || 1 });
  const response = await fetch(modelUrl.href, { cache: 'no-store', credentials: 'omit' });
  if (!response.ok) throw new Error('The installed speech model could not be opened.');
  const bytes = new Uint8Array(await response.arrayBuffer());
  if (!isModel(bytes)) throw new Error('The installed file is not a valid Shruti model.');
  if (message.sha256) {
    const actual = await sha256Hex(bytes);
    if (actual !== message.sha256) throw new Error('Speech model checksum verification failed.');
  }
  send({ type: 'progress', loaded: bytes.length, total: bytes.length });
  return bytes;
}

async function startEngine() {
  const wasmUrl = new URL('needle/needle.wasm', self.location.href);
  const response = await fetch(wasmUrl.href, { cache: 'force-cache' });
  if (!response.ok) throw new Error('Could not load the bundled speech engine.');
  return createNeedle({ wasmBinary: await response.arrayBuffer(), print() {}, printErr() {} });
}

async function initialise(message) {
  try {
    if (!loaded) {
      const [modelBytes, module] = await Promise.all([loadModel(message), startEngine()]);
      engine = module;
      const pointer = copyBytes(modelBytes);
      let result;
      try { result = engine._needle_load(pointer, BigInt(modelBytes.length)); }
      finally { engine._free(pointer); modelBytes.fill(0); }
      if (result < 0) throw new Error(engineError());
      if (!(engine._needle_models() & 2)) throw new Error('The file does not contain a speech model.');
      loaded = true;
    }
    send({ type: 'ready', source: 'app-private-storage', saved: true });
  } catch (error) {
    send({ type: 'error', stage: 'init', message: String(error?.message || error) });
  }
}

function transcribe(message) {
  if (!loaded || !engine) throw new Error('Load the local speech engine first.');
  const pcm = message.pcm;
  if (!(pcm instanceof Float32Array) || !pcm.length) throw new Error('The audio data is empty or invalid.');
  const seconds = pcm.length / SAMPLE_RATE;
  if (seconds > 1800) throw new Error('Please keep a single voice note under 30 minutes.');
  const audioPointer = copyBytes(new Uint8Array(pcm.buffer, pcm.byteOffset, pcm.byteLength));
  const languagePointer = message.language ? copyBytes(encoder.encode(`${message.language}\0`)) : 0;
  const capacity = Math.max(1 << 16, Math.ceil(seconds) * 4096 + (1 << 14));
  const outputPointer = allocate(capacity);
  try {
    const start = performance.now();
    const written = engine._needle_transcribe(audioPointer, pcm.length, languagePointer, 0, 0, outputPointer, capacity);
    const elapsed = performance.now() - start;
    if (written < 0) throw new Error(engineError());
    const result = JSON.parse(engine.UTF8ToString(outputPointer));
    send({ type: 'result', id: message.id, text: result.text, language: result.language, seconds, ms: elapsed });
  } finally {
    engine._free(outputPointer);
    engine._free(audioPointer);
    if (languagePointer) engine._free(languagePointer);
  }
}

self.onmessage = (event) => {
  const message = event.data || {};
  if (message.type === 'init') { initialise(message); return; }
  try {
    if (message.type === 'transcribe') transcribe(message);
  } catch (error) {
    send({ type: 'error', stage: message.type, id: message.id, message: String(error?.message || error) });
  }
};
