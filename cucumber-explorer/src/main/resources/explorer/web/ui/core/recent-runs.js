/**
 * Pure serialization, parsing, capping, and SECRET-stripping for client-only Recent Runs.
 * Zero DOM, zero I/O, zero clocks/randomness.
 */

import { ArtifactItem, RecentRunEntry } from './model.js';

export const RECENT_RUNS_SCHEMA_VERSION = 1;
export const MAX_RECENT_RUNS = 20;

/**
 * Returns a shallow copy of paramValues excluding every key listed in secretParamNames.
 *
 * @param {!Object<string, *>} paramValues
 * @param {!Array<string>} secretParamNames
 * @return {!Object<string, *>}
 */
export function stripSecretParams(paramValues, secretParamNames) {
  const secretSet = new Set(secretParamNames || []);
  /** @type {!Object<string, *>} */
  const out = {};
  const source = paramValues || {};
  for (const key of Object.keys(source)) {
    if (secretSet.has(key)) {
      continue;
    }
    const val = source[key];
    if (val === null || val === undefined) {
      continue;
    }
    out[key] = Array.isArray(val) ? val.slice() : val;
  }
  return out;
}

/**
 * Prepends a new RecentRunEntry, stripping secrets, deduplicating by id, and capping at 20.
 *
 * @param {!Array<!RecentRunEntry>} existing
 * @param {!RecentRunEntry} entry
 * @param {!Array<string>} secretParamNames
 * @return {!Array<!RecentRunEntry>}
 */
export function prependRecentRun(existing, entry, secretParamNames) {
  /** @type {!RecentRunEntry} */
  const sanitized = {
    id: String(entry.id || ''),
    timestamp: String(entry.timestamp || ''),
    featureUri: String(entry.featureUri || ''),
    scenarioIndex: Math.max(0, Number(entry.scenarioIndex || 0)),
    scenarioName: String(entry.scenarioName || ''),
    exampleIndex: Math.max(0, Number(entry.exampleIndex || 0)),
    stopAtStep: Math.max(1, Number(entry.stopAtStep || 1)),
    status: String(entry.status || 'PASSED'),
    paramValues: stripSecretParams(entry.paramValues || {}, secretParamNames),
    artifacts: Array.isArray(entry.artifacts) ? entry.artifacts.slice() : [],
  };
  const filtered = (existing || []).filter((item) => !sanitized.id || item.id !== sanitized.id);
  return [sanitized].concat(filtered).slice(0, MAX_RECENT_RUNS);
}

/**
 * Serializes RecentRunEntry items into a versioned JSON envelope, strictly excluding secrets.
 *
 * @param {!Array<!RecentRunEntry>} entries
 * @param {!Array<string>=} secretParamNames
 * @return {string}
 */
export function serializeRecentRuns(entries, secretParamNames) {
  const secrets = secretParamNames || [];
  const bounded = (entries || []).slice(0, MAX_RECENT_RUNS).map((entry) => ({
    id: String(entry.id || ''),
    timestamp: String(entry.timestamp || ''),
    featureUri: String(entry.featureUri || ''),
    scenarioIndex: Math.max(0, Number(entry.scenarioIndex || 0)),
    scenarioName: String(entry.scenarioName || ''),
    exampleIndex: Math.max(0, Number(entry.exampleIndex || 0)),
    stopAtStep: Math.max(1, Number(entry.stopAtStep || 1)),
    status: String(entry.status || 'PASSED'),
    paramValues: stripSecretParams(entry.paramValues || {}, secrets),
    artifacts: Array.isArray(entry.artifacts) ? entry.artifacts : [],
  }));
  return JSON.stringify({
    schemaVersion: RECENT_RUNS_SCHEMA_VERSION,
    entries: bounded,
  });
}

/**
 * Parses a raw JSON string from StoragePort into validated RecentRunEntry items.
 * Returns [] cleanly on null, empty, corrupt JSON, or mismatched schemaVersion.
 *
 * @param {?string} rawJson
 * @return {!Array<!RecentRunEntry>}
 */
export function parseRecentRuns(rawJson) {
  if (!rawJson || typeof rawJson !== 'string') {
    return [];
  }
  let parsed;
  try {
    parsed = JSON.parse(rawJson);
  } catch (ignored) {
    return [];
  }
  if (!parsed || typeof parsed !== 'object') {
    return [];
  }
  const envelope = /** @type {!Object<string, *>} */ (parsed);
  if (envelope['schemaVersion'] !== RECENT_RUNS_SCHEMA_VERSION) {
    return [];
  }
  const rawEntries = envelope['entries'];
  if (!Array.isArray(rawEntries)) {
    return [];
  }
  /** @type {!Array<!RecentRunEntry>} */
  const out = [];
  for (const item of rawEntries) {
    if (out.length >= MAX_RECENT_RUNS) {
      break;
    }
    const normalized = normalizeRecentRunEntry(item);
    if (normalized) {
      out.push(normalized);
    }
  }
  return out;
}

/**
 * @param {*} raw
 * @return {?RecentRunEntry}
 */
function normalizeRecentRunEntry(raw) {
  if (!raw || typeof raw !== 'object') {
    return null;
  }
  const obj = /** @type {!Object<string, *>} */ (raw);
  const featureUri = typeof obj['featureUri'] === 'string' ? String(obj['featureUri']) : '';
  const scenarioName = typeof obj['scenarioName'] === 'string' ? String(obj['scenarioName']) : '';
  if (!featureUri || !scenarioName) {
    return null;
  }
  const rawParams = obj['paramValues'];
  /** @type {!Object<string, *>} */
  const paramValues =
    rawParams && typeof rawParams === 'object' && !Array.isArray(rawParams)
      ? { .../** @type {!Object<string, *>} */ (rawParams) }
      : {};
  const rawArtifacts = Array.isArray(obj['artifacts'])
    ? /** @type {!Array<*>} */ (obj['artifacts'])
    : [];
  /** @type {!Array<!ArtifactItem>} */
  const artifacts = [];
  for (const art of rawArtifacts) {
    if (!art || typeof art !== 'object') {
      continue;
    }
    const artObj = /** @type {!Object<string, *>} */ (art);
    artifacts.push({
      label: String(artObj['label'] || ''),
      kind: String(artObj['kind'] || 'VALUE'),
      value: String(artObj['value'] || ''),
      url: String(artObj['url'] || ''),
    });
  }
  const scenarioIndex = Number(obj['scenarioIndex']);
  const exampleIndex = Number(obj['exampleIndex']);
  const stopAtStep = Number(obj['stopAtStep']);
  return {
    id: String(obj['id'] || ''),
    timestamp: String(obj['timestamp'] || ''),
    featureUri,
    scenarioIndex: Number.isInteger(scenarioIndex) && scenarioIndex >= 0 ? scenarioIndex : 0,
    scenarioName,
    exampleIndex: Number.isInteger(exampleIndex) && exampleIndex >= 0 ? exampleIndex : 0,
    stopAtStep: Number.isInteger(stopAtStep) && stopAtStep >= 1 ? stopAtStep : 1,
    status: String(obj['status'] || 'PASSED'),
    paramValues,
    artifacts,
  };
}
