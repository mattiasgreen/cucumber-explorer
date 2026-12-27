/**
 * Humble Shell HTTP + SSE transport adapter.
 * Uses relative URLs (./api/...) so both root (/) and subpath deployments work cleanly.
 */

/**
 * @param {!Response} resp
 * @return {!Promise<!Object<string, *>>}
 */
async function parseJsonSafe(resp) {
  const text = await resp.text();
  if (!text) {
    return {};
  }
  try {
    const parsed = JSON.parse(text);
    return parsed && typeof parsed === 'object' ? /** @type {!Object<string, *>} */ (parsed) : {};
  } catch (err) {
    return { error: `Invalid JSON response (${resp.status})` };
  }
}

/**
 * @param {string} url
 * @param {!AbortSignal=} signal
 * @return {!Promise<!Object<string, *>>}
 */
async function getJson(url, signal) {
  const init = signal ? { method: 'GET', signal } : { method: 'GET' };
  const resp = await fetch(url, init);
  const body = await parseJsonSafe(resp);
  if (!resp.ok) {
    throw new Error(String(body['error'] || `HTTP ${resp.status}`));
  }
  return body;
}

/**
 * @return {!Promise<!Object<string, *>>}
 */
export function fetchCatalog() {
  return getJson('./api/catalog');
}

/**
 * @return {!Promise<!Object<string, *>>}
 */
export function fetchVersion() {
  return getJson('./api/version');
}

/**
 * @return {!Promise<!Object<string, *>>}
 */
export function fetchDiagnostics() {
  return getJson('./api/diagnostics');
}

/**
 * @param {!Object<string, *>} body
 * @param {!AbortSignal=} signal
 * @return {!Promise<!Object<string, *>>}
 */
export async function postPreview(body, signal) {
  const resp = await fetch('./api/preview', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
    signal,
  });
  const parsed = await parseJsonSafe(resp);
  if (!resp.ok) {
    throw new Error(String(parsed['error'] || `Preview failed (HTTP ${resp.status})`));
  }
  return parsed;
}

/**
 * @param {string} runId
 * @return {!Promise<!Object<string, *>>}
 */
export async function postCancelRun(runId) {
  const resp = await fetch(`./api/runs/${encodeURIComponent(runId)}/cancel`, {
    method: 'POST',
  });
  const parsed = await parseJsonSafe(resp);
  if (!resp.ok) {
    throw new Error(String(parsed['error'] || `Cancel failed (HTTP ${resp.status})`));
  }
  return parsed;
}

/**
 * Invokes stateless on-demand Baseline convergence via POST ./api/baseline.
 *
 * @param {!Object<string, *>} paramValues
 * @return {!Promise<!Object<string, *>>}
 */
export async function postBaseline(paramValues) {
  const resp = await fetch('./api/baseline', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ paramValues }),
  });
  const parsed = await parseJsonSafe(resp);
  if (!resp.ok) {
    throw new Error(String(parsed['error'] || `Baseline reset failed (HTTP ${resp.status})`));
  }
  return parsed;
}

/**
 * Starts a Run over POST ./api/runs and streams SSE frames via callbacks.
 *
 * @param {!Object<string, *>} body
 * @param {{
 *   signal: !AbortSignal,
 *   onHttpError: function(string, !Object<string, string>): void,
 *   onEvent: function(string, !Object<string, *>): void,
 *   onClosed: function(?string): void
 * }} callbacks
 * @return {!Promise<void>}
 */
export async function startRunStream(body, callbacks) {
  let resp;
  try {
    resp = await fetch('./api/runs', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
      signal: callbacks.signal,
    });
  } catch (err) {
    if (callbacks.signal.aborted) {
      callbacks.onClosed('Run stream aborted');
      return;
    }
    callbacks.onHttpError(err instanceof Error ? err.message : String(err), {});
    return;
  }

  if (!resp.ok) {
    const parsed = await parseJsonSafe(resp);
    const errMsg = String(parsed['error'] || `Run rejected (HTTP ${resp.status})`);
    const rawFieldErrors = parsed['fieldErrors'];
    /** @type {!Object<string, string>} */
    const fieldErrors = {};
    if (rawFieldErrors && typeof rawFieldErrors === 'object') {
      const errObj = /** @type {!Object<string, *>} */ (rawFieldErrors);
      for (const k of Object.keys(errObj)) {
        fieldErrors[k] = String(errObj[k]);
      }
    }
    callbacks.onHttpError(errMsg, fieldErrors);
    return;
  }

  if (!resp.body) {
    callbacks.onClosed('Empty response stream');
    return;
  }

  const reader = resp.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';

  try {
    while (true) {
      const chunk = await reader.read();
      if (chunk.done) {
        break;
      }
      buffer += decoder.decode(chunk.value, { stream: true });
      let sepIndex;
      while ((sepIndex = buffer.indexOf('\n\n')) !== -1) {
        const frame = buffer.slice(0, sepIndex);
        buffer = buffer.slice(sepIndex + 2);
        dispatchSseFrame(frame, callbacks.onEvent);
      }
    }
    if (buffer.trim()) {
      dispatchSseFrame(buffer, callbacks.onEvent);
    }
    callbacks.onClosed(null);
  } catch (err) {
    const message = err instanceof Error ? err.message : String(err);
    callbacks.onClosed(callbacks.signal.aborted ? 'Run stream aborted' : message);
  } finally {
    try {
      reader.releaseLock();
    } catch (ignored) {
      // Already released.
    }
  }
}

/**
 * @param {string} frame
 * @param {function(string, !Object<string, *>): void} onEvent
 */
function dispatchSseFrame(frame, onEvent) {
  let eventName = 'message';
  /** @type {!Array<string>} */
  const dataLines = [];
  const lines = frame.replace(/\r\n/g, '\n').split('\n');
  for (const line of lines) {
    if (line.startsWith(':')) {
      continue;
    }
    if (line.startsWith('event:')) {
      eventName = line.slice(6).trim();
    } else if (line.startsWith('data:')) {
      dataLines.push(line.slice(5).trimStart());
    }
  }
  if (dataLines.length === 0) {
    return;
  }
  const raw = dataLines.join('\n');
  try {
    const parsed = JSON.parse(raw);
    if (parsed && typeof parsed === 'object') {
      onEvent(eventName, /** @type {!Object<string, *>} */ (parsed));
    }
  } catch (ignored) {
    // Ignore malformed frame data.
  }
}
