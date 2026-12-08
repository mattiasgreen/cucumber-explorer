/**
 * Humble Shell application runtime.
 * Holds a single immutable state reference, swaps it on step(state, msg),
 * executes returned Effects via ports, and projects viewModel(state) into the DOM.
 */

import { Effect, Model, RecentRunEntry, initialModel } from '../core/model.js';
import { formatUrl, parseUrl } from '../core/router.js';
import { step } from '../core/update.js';
import { buildRedactedClientDiagnostics, viewModel } from '../core/viewmodel.js';
import {
  fetchCatalog,
  fetchDiagnostics,
  fetchVersion,
  postCancelRun,
  postPreview,
  postTeardown,
  startRunStream,
} from './api.js';
import { bindEvents, renderApp } from './render.js';
import { loadRecentRuns, saveRecentRuns } from './storage.js';

/**
 * Copies text to clipboard using the modern Clipboard API.
 *
 * @param {string} text
 * @return {!Promise<boolean>}
 */
async function copyToClipboard(text) {
  if (!navigator.clipboard || typeof navigator.clipboard.writeText !== 'function') {
    return false;
  }
  try {
    await navigator.clipboard.writeText(text);
    return true;
  } catch (ignored) {
    return false;
  }
}

/**
 * Boots the Cucumber Explorer workbench UI.
 */
export function bootApp() {
  /** @type {!Model} */
  let state = initialModel();
  /** @type {?AbortController} */
  let previewAbort = null;
  /** @type {?AbortController} */
  let runAbort = null;
  /** @type {?number} */
  let toastTimer = null;

  /**
   * @param {!Object<string, *>} msg
   */
  function dispatch(msg) {
    const result = step(state, msg);
    state = result.state;
    renderApp(viewModel(state));
    for (const eff of result.effects) {
      runEffect(eff);
    }
  }

  /**
   * @param {!Array<string>} secretParamNames
   * @return {string}
   */
  function buildShareableUrl(secretParamNames) {
    const query = formatUrl(state, secretParamNames);
    return `${window.location.origin}${window.location.pathname}${query}`;
  }

  /**
   * @param {!Effect} eff
   */
  function runEffect(eff) {
    const type = eff.type;
    const payload = eff.payload;

    if (type === 'FETCH_CATALOG') {
      fetchCatalog()
        .then((data) => dispatch({ type: 'CATALOG_LOADED', data }))
        .catch((err) =>
          dispatch({
            type: 'CATALOG_FAILED',
            error: err instanceof Error ? err.message : String(err),
          })
        );
      return;
    }

    if (type === 'FETCH_VERSION') {
      fetchVersion()
        .then((data) => dispatch({ type: 'VERSION_LOADED', data }))
        .catch((err) =>
          dispatch({
            type: 'VERSION_FAILED',
            error: err instanceof Error ? err.message : String(err),
          })
        );
      return;
    }

    if (type === 'FETCH_PREVIEW') {
      if (previewAbort) {
        previewAbort.abort();
      }
      const controller = new AbortController();
      previewAbort = controller;
      const body = /** @type {!Object<string, *>} */ (payload['body'] || {});
      postPreview(body, controller.signal)
        .then((data) => {
          if (previewAbort === controller) {
            dispatch({ type: 'PREVIEW_LOADED', data });
          }
        })
        .catch((err) => {
          if (controller.signal.aborted) {
            return;
          }
          dispatch({
            type: 'PREVIEW_FAILED',
            error: err instanceof Error ? err.message : String(err),
          });
        });
      return;
    }

    if (type === 'SYNC_URL') {
      const secrets = /** @type {!Array<string>} */ (payload['secretParamNames'] || []);
      const nextSearch = formatUrl(state, secrets);
      const nextUrl = `${window.location.pathname}${nextSearch}`;
      const currentUrl = `${window.location.pathname}${window.location.search}`;
      if (nextUrl !== currentUrl) {
        window.history.replaceState(null, '', nextUrl);
      }
      return;
    }

    if (type === 'START_RUN_SSE') {
      if (runAbort) {
        runAbort.abort();
      }
      const controller = new AbortController();
      runAbort = controller;
      const body = /** @type {!Object<string, *>} */ (payload['body'] || {});
      startRunStream(body, {
        signal: controller.signal,
        onHttpError: (error, fieldErrors) => {
          if (runAbort === controller) {
            runAbort = null;
          }
          dispatch({ type: 'RUN_HTTP_ERROR', error, fieldErrors });
        },
        onEvent: (eventName, eventPayload) => {
          dispatch({ type: 'SSE_EVENT', eventName, payload: eventPayload });
        },
        onClosed: (error) => {
          if (runAbort === controller) {
            runAbort = null;
          }
          dispatch({ type: 'RUN_STREAM_CLOSED', error });
        },
      });
      return;
    }

    if (type === 'CANCEL_RUN_HTTP') {
      const runId = String(payload['runId'] || '');
      if (!runId) {
        return;
      }
      postCancelRun(runId)
        .then(() => dispatch({ type: 'SHOW_TOAST', message: `Cancelling run ${runId}...` }))
        .catch((err) =>
          dispatch({
            type: 'CANCEL_FAILED',
            error: err instanceof Error ? err.message : String(err),
          })
        );
      return;
    }

    if (type === 'COPY_SHARE_URL') {
      const secrets = /** @type {!Array<string>} */ (payload['secretParamNames'] || []);
      const url = buildShareableUrl(secrets);
      copyToClipboard(url).then((ok) =>
        dispatch({
          type: 'SHOW_TOAST',
          message: ok ? 'Copied shareable URL to clipboard' : 'Could not copy URL to clipboard',
        })
      );
      return;
    }

    if (type === 'COPY_TEXT') {
      const text = String(payload['text'] || '');
      const label = String(payload['label'] || 'Value');
      copyToClipboard(text).then((ok) =>
        dispatch({
          type: 'SHOW_TOAST',
          message: ok ? `Copied ${label}` : `Could not copy ${label}`,
        })
      );
      return;
    }

    if (type === 'COPY_DIAGNOSTICS') {
      const clientSnapshot = buildRedactedClientDiagnostics(state);
      fetchDiagnostics()
        .catch((err) => ({
          serverError: err instanceof Error ? err.message : String(err),
        }))
        .then((serverDiagnostics) => {
          const report = JSON.stringify(
            {
              server: serverDiagnostics,
              client: clientSnapshot,
            },
            null,
            2
          );
          return copyToClipboard(report);
        })
        .then((ok) =>
          dispatch({
            type: 'SHOW_TOAST',
            message: ok
              ? 'Copied anonymized diagnostic report to clipboard'
              : 'Could not copy diagnostic report',
          })
        );
      return;
    }

    if (type === 'POST_TEARDOWN') {
      const paramValues = /** @type {!Object<string, *>} */ (payload['paramValues'] || {});
      postTeardown(paramValues)
        .then((data) => dispatch({ type: 'TEARDOWN_SUCCEEDED', data }))
        .catch((err) =>
          dispatch({
            type: 'TEARDOWN_FAILED',
            error: err instanceof Error ? err.message : String(err),
          })
        );
      return;
    }

    if (type === 'SAVE_RECENT_RUNS') {
      const entries = /** @type {!Array<!RecentRunEntry>} */ (payload['entries'] || []);
      const secrets = /** @type {!Array<string>} */ (payload['secretParamNames'] || []);
      saveRecentRuns(entries, secrets);
      return;
    }

    if (type === 'CLEAR_TOAST_DELAYED') {
      if (toastTimer !== null) {
        window.clearTimeout(toastTimer);
      }
      toastTimer = window.setTimeout(() => {
        toastTimer = null;
        dispatch({ type: 'CLEAR_TOAST' });
      }, 2500);
    }
  }

  bindEvents(dispatch);

  window.addEventListener('popstate', () => {
    dispatch({ type: 'ROUTE_CHANGED', route: parseUrl(window.location.search) });
  });

  window.addEventListener('error', (event) => {
    dispatch({
      type: 'CLIENT_ERROR',
      source: 'window.error',
      message: event.message || 'Uncaught script error',
    });
  });

  window.addEventListener('unhandledrejection', (event) => {
    const reason = event.reason;
    const message = reason instanceof Error ? reason.message : String(reason || 'Unhandled rejection');
    dispatch({
      type: 'CLIENT_ERROR',
      source: 'unhandledrejection',
      message,
    });
  });

  window.addEventListener('beforeunload', () => {
    if (previewAbort) {
      previewAbort.abort();
    }
    if (runAbort) {
      runAbort.abort();
    }
  });

  dispatch({
    type: 'INIT',
    route: parseUrl(window.location.search),
    recentRuns: loadRecentRuns(),
  });
}
