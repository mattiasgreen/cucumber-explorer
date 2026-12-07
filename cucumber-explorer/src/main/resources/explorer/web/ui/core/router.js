/**
 * Pure URL Router (Bucket 2: Addressable Navigation).
 * Encodes/decodes feature, scenario, example, stopAtStep, teardown, searchQuery,
 * and non-secret Run Parameters into URL query parameters.
 * Strictly excludes SECRET parameters from URLs.
 */

import { Model, RouteParams } from './model.js';

/**
 * Parses a URL query string (with or without leading '?') into RouteParams.
 *
 * @param {string} search
 * @return {!RouteParams}
 */
export function parseUrl(search) {
  const raw = typeof search === 'string' ? search : '';
  const query = raw.startsWith('?') ? raw.slice(1) : raw;
  const params = new URLSearchParams(query);

  const featureUri = params.get('feature') || '';
  const scenarioRaw = params.get('scenario');
  const scenarioParsed = scenarioRaw !== null ? parseInt(scenarioRaw, 10) : 0;
  const scenarioIndex = Number.isInteger(scenarioParsed) && scenarioParsed >= 0 ? scenarioParsed : 0;

  const exampleRaw = params.get('example');
  const exampleParsed = exampleRaw !== null ? parseInt(exampleRaw, 10) : 0;
  const exampleIndex = Number.isInteger(exampleParsed) && exampleParsed >= 0 ? exampleParsed : 0;

  const stepRaw = params.get('step');
  let stopAtStep = null;
  if (stepRaw !== null && stepRaw !== '') {
    const parsedStep = parseInt(stepRaw, 10);
    if (Number.isInteger(parsedStep) && parsedStep >= 1) {
      stopAtStep = parsedStep;
    }
  }

  const teardownEnabled = params.get('teardown') === 'true';
  const searchQuery = params.get('q') || '';

  /** @type {!Object<string, *>} */
  const paramValues = {};
  /** @type {!Object<string, !Array<string>>} */
  const listBuckets = {};

  for (const [key, value] of params.entries()) {
    if (key.startsWith('pb.')) {
      const name = key.slice(3);
      if (name) {
        paramValues[name] = value === 'true';
      }
    } else if (key.startsWith('pl.')) {
      const name = key.slice(3);
      if (name) {
        if (!listBuckets[name]) {
          listBuckets[name] = [];
        }
        listBuckets[name].push(value);
      }
    } else if (key.startsWith('p.')) {
      const name = key.slice(2);
      if (name) {
        paramValues[name] = value;
      }
    }
  }

  for (const name of Object.keys(listBuckets)) {
    paramValues[name] = listBuckets[name];
  }

  return {
    featureUri,
    scenarioIndex,
    exampleIndex,
    stopAtStep,
    teardownEnabled,
    searchQuery,
    paramValues,
  };
}

/**
 * Formats essential navigation state into a URL query string (leading '?' or '').
 * Strictly excludes every parameter name listed in secretParamNames.
 *
 * @param {!Model} state
 * @param {!Array<string>} secretParamNames
 * @return {string}
 */
export function formatUrl(state, secretParamNames) {
  const secretSet = new Set(secretParamNames || []);
  const params = new URLSearchParams();

  if (state.searchQuery) {
    params.set('q', state.searchQuery);
  }
  if (state.featureUri) {
    params.set('feature', state.featureUri);
  }
  if (state.scenarioIndex > 0) {
    params.set('scenario', String(state.scenarioIndex));
  }
  if (state.exampleIndex > 0) {
    params.set('example', String(state.exampleIndex));
  }
  if (state.stopAtStep !== null && state.stopAtStep >= 1) {
    params.set('step', String(state.stopAtStep));
  }
  if (state.teardownEnabled) {
    params.set('teardown', 'true');
  }

  const keys = Object.keys(state.paramValues || {}).sort();
  for (const key of keys) {
    if (secretSet.has(key)) {
      continue;
    }
    const val = state.paramValues[key];
    if (val === null || val === undefined) {
      continue;
    }
    if (typeof val === 'boolean') {
      params.set('pb.' + key, val ? 'true' : 'false');
    } else if (Array.isArray(val)) {
      for (const item of val) {
        const text = String(item);
        if (text !== '') {
          params.append('pl.' + key, text);
        }
      }
    } else if (typeof val === 'string' && val !== '') {
      params.set('p.' + key, val);
    }
  }

  const encoded = params.toString();
  return encoded ? '?' + encoded : '';
}
