/**
 * Humble Shell StoragePort wrapping window.localStorage safely for client-only Recent Runs.
 */

import { RecentRunEntry } from '../core/model.js';
import { parseRecentRuns, serializeRecentRuns } from '../core/recent-runs.js';

export const RECENT_RUNS_STORAGE_KEY = 'cucumber-explorer.recentRuns.v1';

/**
 * Reads and validates persisted Recent Runs from window.localStorage.
 * Recovers cleanly to [] if storage is unavailable or corrupt.
 *
 * @return {!Array<!RecentRunEntry>}
 */
export function loadRecentRuns() {
  try {
    if (!window.localStorage) {
      return [];
    }
    const raw = window.localStorage.getItem(RECENT_RUNS_STORAGE_KEY);
    return parseRecentRuns(raw);
  } catch (ignored) {
    return [];
  }
}

/**
 * Persists Recent Runs to window.localStorage, strictly stripping SECRET parameter keys.
 *
 * @param {!Array<!RecentRunEntry>} entries
 * @param {!Array<string>=} secretParamNames
 */
export function saveRecentRuns(entries, secretParamNames) {
  try {
    if (!window.localStorage) {
      return;
    }
    window.localStorage.setItem(
      RECENT_RUNS_STORAGE_KEY,
      serializeRecentRuns(entries, secretParamNames || [])
    );
  } catch (ignored) {
    // Ignore QuotaExceededError or restricted storage environments.
  }
}
