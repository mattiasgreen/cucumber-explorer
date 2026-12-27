/**
 * Pure MVU state transition function: step(state, msg) -> { state, effects }.
 * Zero DOM, zero I/O, zero clocks/randomness.
 */

import {
  ArtifactItem,
  BaselineModalState,
  BaselineOutcomeState,
  CatalogData,
  CatalogScenario,
  ClientError,
  Effect,
  LogEntry,
  Model,
  ParamDisplayEntry,
  PreviewData,
  ProjectedParameter,
  RecentRunEntry,
  RouteParams,
  RunLifecycle,
  StepResult,
  StepRunStatus,
  VersionInfo,
  failure,
  idleRun,
  loading,
  runningRun,
  success,
} from './model.js';
import { prependRecentRun, stripSecretParams } from './recent-runs.js';
import {
  computeEffectiveStopAtStep,
  findSelectedFeature,
  findSelectedScenario,
  getCatalogData,
  getPreviewData,
  getSecretParamNames,
} from './viewmodel.js';

const MAX_LOG_ENTRIES = 2000;
const MAX_CLIENT_ERRORS = 25;

/**
 * @param {string} type
 * @param {!Object<string, *>=} payload
 * @return {!Effect}
 */
function effect(type, payload) {
  return { type, payload: payload || {} };
}

/**
 * Builds the JSON request body shared by POST /api/preview and POST /api/runs.
 *
 * @param {!Model} state
 * @param {boolean} includeTeardown
 * @return {?Object<string, *>}
 */
export function buildSliceRequestBody(state, includeTeardown) {
  const feature = findSelectedFeature(state);
  const scenario = findSelectedScenario(state);
  if (!feature || !scenario) {
    return null;
  }
  const stopAtStep = computeEffectiveStopAtStep(state, scenario);
  let submittedParams = state.paramValues;
  if (includeTeardown) {
    const preview = getPreviewData(state);
    if (preview) {
      /** @type {!Set<string>} */
      const allowed = new Set(preview.parameters.map((p) => p.name));
      /** @type {!Object<string, *>} */
      const filtered = {};
      for (const key of Object.keys(state.paramValues)) {
        if (allowed.has(key)) {
          filtered[key] = state.paramValues[key];
        }
      }
      submittedParams = filtered;
    }
  }
  /** @type {!Object<string, *>} */
  const body = {
    featureUri: feature.uri,
    scenarioIndex: scenario.index,
    stopAtStep,
    exampleIndex: state.exampleIndex,
    exampleOverrides: state.exampleOverrides,
    dataTableOverrides: state.dataTableOverrides,
    docStringOverrides: state.docStringOverrides,
    paramValues: submittedParams,
  };
  if (includeTeardown) {
    body['teardownEnabled'] = state.teardownEnabled;
    body['resetToBaselineBeforeRun'] = state.resetToBaselineBeforeRun;
  }
  return body;
}

/**
 * @param {!Model} state
 * @return {!Array<!Effect>}
 */
function previewEffects(state) {
  const body = buildSliceRequestBody(state, false);
  if (!body) {
    return [];
  }
  return [effect('FETCH_PREVIEW', { body })];
}

/**
 * @param {!Model} state
 * @return {!Effect}
 */
function syncUrlEffect(state) {
  return effect('SYNC_URL', { secretParamNames: getSecretParamNames(state) });
}

/**
 * @param {!Array<!ClientError>} existing
 * @param {string} source
 * @param {string} message
 * @return {!Array<!ClientError>}
 */
function appendClientError(existing, source, message) {
  const next = existing.concat([{ source, message }]);
  return next.length > MAX_CLIENT_ERRORS ? next.slice(next.length - MAX_CLIENT_ERRORS) : next;
}

/**
 * @param {!Model} state
 * @param {!RouteParams} route
 * @return {!Model}
 */
function applyRoute(state, route) {
  return /** @type {!Model} */ ({
    ...state,
    featureUri: route.featureUri || state.featureUri,
    scenarioIndex: route.scenarioIndex,
    exampleIndex: route.exampleIndex,
    stopAtStep: route.stopAtStep,
    teardownEnabled: route.teardownEnabled,
    searchQuery: route.searchQuery,
    paramValues: { ...route.paramValues },
    exampleOverrides: {},
    dataTableOverrides: {},
    docStringOverrides: {},
  });
}

/**
 * @param {!Model} state
 * @return {!Model}
 */
function reconcileSelectionWithCatalog(state) {
  const feature = findSelectedFeature(state);
  const scenario = findSelectedScenario(state);
  if (!feature || !scenario) {
    return state;
  }
  const maxStep = Math.max(1, scenario.steps.length);
  const clampedStop =
    state.stopAtStep === null ? maxStep : Math.max(1, Math.min(state.stopAtStep, maxStep));
  const maxExample = scenario.examples && scenario.examples.length > 0 ? scenario.examples.length - 1 : 0;
  const clampedExample = Math.max(0, Math.min(state.exampleIndex, maxExample));
  return /** @type {!Model} */ ({
    ...state,
    featureUri: feature.uri,
    scenarioIndex: scenario.index,
    exampleIndex: clampedExample,
    stopAtStep: clampedStop,
  });
}

/**
 * @param {!Model} state
 * @param {number} stepIndex
 * @return {!Array<!Array<string>>}
 */
function getEffectiveDataTable(state, stepIndex) {
  const key = String(stepIndex);
  if (state.dataTableOverrides[key]) {
    return state.dataTableOverrides[key].map((row) => row.slice());
  }
  const scenario = findSelectedScenario(state);
  if (!scenario) {
    return [];
  }
  for (const st of scenario.steps) {
    if (st.index === stepIndex) {
      return (st.rawDataTable || []).map((row) => row.slice());
    }
  }
  return [];
}

/**
 * Coerces URL-hydrated values and seeds defaults from preview parameters.
 *
 * @param {!Object<string, *>} currentValues
 * @param {!Array<!ProjectedParameter>} parameters
 * @return {!Object<string, *>}
 */
function reconcileParamValues(currentValues, parameters) {
  /** @type {!Object<string, *>} */
  const next = { ...currentValues };
  for (const param of parameters) {
    const hasVal = Object.prototype.hasOwnProperty.call(next, param.name);
    if (!hasVal) {
      if (param.defaultValue !== null && param.defaultValue !== undefined) {
        next[param.name] = Array.isArray(param.defaultValue)
          ? param.defaultValue.slice()
          : param.defaultValue;
      }
      continue;
    }
    const raw = next[param.name];
    if (param.type === 'BOOLEAN' && typeof raw === 'string') {
      next[param.name] = raw === 'true';
    } else if (
      (param.type === 'MULTI_SELECT' || param.type === 'STRING_LIST') &&
      typeof raw === 'string'
    ) {
      next[param.name] = raw
        .split(',')
        .map((s) => s.trim())
        .filter((s) => s.length > 0);
    }
  }
  return next;
}

/**
 * @param {*} rawArtifacts
 * @return {!Array<!ArtifactItem>}
 */
function normalizeArtifacts(rawArtifacts) {
  if (!Array.isArray(rawArtifacts)) {
    return [];
  }
  /** @type {!Array<!ArtifactItem>} */
  const out = [];
  for (const item of rawArtifacts) {
    if (!item || typeof item !== 'object') {
      continue;
    }
    const obj = /** @type {!Object<string, *>} */ (item);
    out.push({
      label: String(obj['label'] || ''),
      kind: String(obj['kind'] || 'VALUE'),
      value: String(obj['value'] || ''),
      url: String(obj['url'] || ''),
    });
  }
  return out;
}

/**
 * @param {*} rawLogs
 * @return {!Array<!LogEntry>}
 */
function normalizeLogs(rawLogs) {
  if (!Array.isArray(rawLogs)) {
    return [];
  }
  /** @type {!Array<!LogEntry>} */
  const out = [];
  for (const item of rawLogs) {
    if (!item || typeof item !== 'object') {
      continue;
    }
    const obj = /** @type {!Object<string, *>} */ (item);
    out.push({
      timestamp: String(obj['timestamp'] || ''),
      level: String(obj['level'] || 'INFO'),
      logger: String(obj['logger'] || ''),
      message: String(obj['message'] || ''),
    });
  }
  return out;
}

/**
 * Builds sorted non-secret display entries for the native <dialog> teardown confirmation.
 *
 * @param {!Object<string, *>} params
 * @param {!Array<string>} secretParamNames
 * @return {!Array<!ParamDisplayEntry>}
 */
function buildDisplayEntries(params, secretParamNames) {
  const safe = stripSecretParams(params, secretParamNames);
  /** @type {!Array<!ParamDisplayEntry>} */
  const out = [];
  for (const key of Object.keys(safe).sort()) {
    const val = safe[key];
    if (Array.isArray(val)) {
      if (val.length > 0) {
        out.push({ key, value: val.join(', ') });
      }
    } else {
      const str = String(val);
      if (str !== '') {
        out.push({ key, value: str });
      }
    }
  }
  return out;
}

/**
 * Builds a RecentRunEntry snapshot for a completed or cancelled Run (excluding SECRET params).
 *
 * @param {!Model} state
 * @param {string} runId
 * @param {string} status
 * @param {string} timestamp
 * @param {!Array<!ArtifactItem>} artifacts
 * @return {{ nextRecentRuns: !Array<!RecentRunEntry>, secretParamNames: !Array<string> }}
 */
function recordRecentRun(state, runId, status, timestamp, artifacts) {
  const scenario = findSelectedScenario(state);
  const stopAtStep = computeEffectiveStopAtStep(state, scenario);
  const secretParamNames = getSecretParamNames(state);
  /** @type {!RecentRunEntry} */
  const entry = {
    id: runId || `${state.featureUri}#${state.scenarioIndex}@${timestamp}`,
    timestamp,
    featureUri: state.featureUri,
    scenarioIndex: state.scenarioIndex,
    scenarioName: scenario ? scenario.name : state.featureUri,
    exampleIndex: state.exampleIndex,
    stopAtStep,
    status,
    paramValues: stripSecretParams(state.paramValues, secretParamNames),
    artifacts,
  };
  return {
    nextRecentRuns: prependRecentRun(state.recentRuns, entry, secretParamNames),
    secretParamNames,
  };
}

/**
 * @param {!Model} state
 * @param {string} eventName
 * @param {!Object<string, *>} payload
 * @return {!StepResult}
 */
function handleSseEvent(state, eventName, payload) {
  const run = state.run;
  if (eventName === 'run_started') {
    const nextRun = /** @type {!RunLifecycle} */ ({
      ...run,
      kind: 'running',
      runId: String(payload['runId'] || run.runId || ''),
    });
    return { state: /** @type {!Model} */ ({ ...state, run: nextRun }), effects: [] };
  }

  if (eventName === 'step_started') {
    const idx = String(payload['index'] || '');
    if (!idx) {
      return { state, effects: [] };
    }
    /** @type {!StepRunStatus} */
    const stepStatus = { status: 'RUNNING', durationMs: 0, errorMessage: '', stackTrace: '' };
    const nextStatuses = /** @type {!Object<string, !StepRunStatus>} */ ({
      ...run.stepStatuses,
      [idx]: stepStatus,
    });
    return {
      state: /** @type {!Model} */ ({ ...state, run: { ...run, stepStatuses: nextStatuses } }),
      effects: [],
    };
  }

  if (eventName === 'step_finished') {
    const idx = String(payload['index'] || '');
    if (!idx) {
      return { state, effects: [] };
    }
    /** @type {!StepRunStatus} */
    const stepStatus = {
      status: String(payload['status'] || 'FAILED'),
      durationMs: Number(payload['durationMs'] || 0),
      errorMessage: String(payload['errorMessage'] || ''),
      stackTrace: String(payload['stackTrace'] || ''),
    };
    const nextStatuses = /** @type {!Object<string, !StepRunStatus>} */ ({
      ...run.stepStatuses,
      [idx]: stepStatus,
    });
    return {
      state: /** @type {!Model} */ ({ ...state, run: { ...run, stepStatuses: nextStatuses } }),
      effects: [],
    };
  }

  if (eventName === 'log_line') {
    /** @type {!LogEntry} */
    const entry = {
      timestamp: String(payload['timestamp'] || ''),
      level: String(payload['level'] || 'INFO'),
      logger: String(payload['logger'] || ''),
      message: String(payload['message'] || ''),
    };
    const appended = run.logs.concat([entry]);
    const bounded =
      appended.length > MAX_LOG_ENTRIES ? appended.slice(appended.length - MAX_LOG_ENTRIES) : appended;
    return {
      state: /** @type {!Model} */ ({ ...state, run: { ...run, logs: bounded } }),
      effects: [],
    };
  }

  if (eventName === 'run_finished') {
    const passed = Boolean(payload['passed']);
    const artifacts = normalizeArtifacts(payload['artifacts']);
    const runId = String(payload['runId'] || run.runId || '');
    const timestamp = String(payload['timestamp'] || '');
    const nextRun = /** @type {!RunLifecycle} */ ({
      kind: passed ? 'succeeded' : 'failed',
      runId,
      errorMessage: String(payload['errorMessage'] || ''),
      reason: '',
      stepStatuses: run.stepStatuses,
      logs: run.logs,
      artifacts,
    });
    const recorded = recordRecentRun(state, runId, passed ? 'PASSED' : 'FAILED', timestamp, artifacts);
    return {
      state: /** @type {!Model} */ ({ ...state, run: nextRun, recentRuns: recorded.nextRecentRuns }),
      effects: [
        effect('SAVE_RECENT_RUNS', {
          entries: recorded.nextRecentRuns,
          secretParamNames: recorded.secretParamNames,
        }),
      ],
    };
  }

  if (eventName === 'run_cancelled') {
    const artifacts = normalizeArtifacts(payload['artifacts']);
    const runId = String(payload['runId'] || run.runId || '');
    const timestamp = String(payload['timestamp'] || '');
    const nextRun = /** @type {!RunLifecycle} */ ({
      kind: 'cancelled',
      runId,
      errorMessage: '',
      reason: String(payload['reason'] || 'Cancelled'),
      stepStatuses: run.stepStatuses,
      logs: run.logs,
      artifacts,
    });
    const recorded = recordRecentRun(state, runId, 'CANCELLED', timestamp, artifacts);
    return {
      state: /** @type {!Model} */ ({ ...state, run: nextRun, recentRuns: recorded.nextRecentRuns }),
      effects: [
        effect('SAVE_RECENT_RUNS', {
          entries: recorded.nextRecentRuns,
          secretParamNames: recorded.secretParamNames,
        }),
      ],
    };
  }

  return { state, effects: [] };
}

/**
 * Pure MVU transition function.
 *
 * @param {!Model} state
 * @param {!Object<string, *>} msg
 * @return {!StepResult}
 */
export function step(state, msg) {
  const type = String(msg['type'] || '');

  switch (type) {
    case 'INIT': {
      const route = /** @type {!RouteParams} */ (msg['route']);
      const initialRecent = Array.isArray(msg['recentRuns'])
        ? /** @type {!Array<!RecentRunEntry>} */ (msg['recentRuns'])
        : state.recentRuns;
      const next = /** @type {!Model} */ ({
        ...applyRoute(state, route),
        catalog: loading(),
        version: loading(),
        recentRuns: initialRecent,
      });
      return {
        state: next,
        effects: [effect('FETCH_CATALOG'), effect('FETCH_VERSION')],
      };
    }

    case 'ROUTE_CHANGED': {
      const route = /** @type {!RouteParams} */ (msg['route']);
      const applied = reconcileSelectionWithCatalog(applyRoute(state, route));
      const next = /** @type {!Model} */ ({
        ...applied,
        preview: loading(),
      });
      return { state: next, effects: previewEffects(next) };
    }

    case 'CATALOG_LOADED': {
      const data = /** @type {!CatalogData} */ (msg['data']);
      const withCatalog = /** @type {!Model} */ ({ ...state, catalog: success(data) });
      const reconciled = reconcileSelectionWithCatalog(withCatalog);
      const next = /** @type {!Model} */ ({ ...reconciled, preview: loading() });
      return {
        state: next,
        effects: [...previewEffects(next), syncUrlEffect(next)],
      };
    }

    case 'CATALOG_FAILED': {
      const err = String(msg['error'] || 'Failed to load catalog');
      return {
        state: /** @type {!Model} */ ({
          ...state,
          catalog: failure(err),
          clientErrors: appendClientError(state.clientErrors, 'catalog', err),
          activeBannerError: `Catalog load failed: ${err}`,
        }),
        effects: [],
      };
    }

    case 'VERSION_LOADED': {
      const data = /** @type {!VersionInfo} */ (msg['data']);
      return { state: /** @type {!Model} */ ({ ...state, version: success(data) }), effects: [] };
    }

    case 'VERSION_FAILED': {
      const err = String(msg['error'] || 'Failed to load version');
      return { state: /** @type {!Model} */ ({ ...state, version: failure(err) }), effects: [] };
    }

    case 'SET_SEARCH_QUERY': {
      const query = String(msg['query'] || '');
      const next = /** @type {!Model} */ ({ ...state, searchQuery: query });
      return { state: next, effects: [syncUrlEffect(next)] };
    }

    case 'SELECT_SCENARIO': {
      const featureUri = String(msg['featureUri'] || '');
      const scenarioIndex = Number(msg['scenarioIndex'] || 0);
      const base = /** @type {!Model} */ ({
        ...state,
        featureUri,
        scenarioIndex,
        exampleIndex: 0,
        stopAtStep: null,
        exampleOverrides: {},
        dataTableOverrides: {},
        docStringOverrides: {},
        run: state.run.kind === 'running' ? state.run : idleRun(),
      });
      const reconciled = reconcileSelectionWithCatalog(base);
      const next = /** @type {!Model} */ ({ ...reconciled, preview: loading() });
      return { state: next, effects: [...previewEffects(next), syncUrlEffect(next)] };
    }

    case 'SELECT_EXAMPLE': {
      const exampleIndex = Math.max(0, Number(msg['exampleIndex'] || 0));
      const next = /** @type {!Model} */ ({
        ...state,
        exampleIndex,
        exampleOverrides: {},
        run: state.run.kind === 'running' ? state.run : idleRun(),
        preview: loading(),
      });
      return { state: next, effects: [...previewEffects(next), syncUrlEffect(next)] };
    }

    case 'SET_EXAMPLE_OVERRIDE': {
      const column = String(msg['column'] || '');
      const value = String(msg['value'] || '');
      if (!column) {
        return { state, effects: [] };
      }
      const nextOverrides = { ...state.exampleOverrides };
      const scenario = findSelectedScenario(state);
      let baseValue = null;
      if (scenario && scenario.examples) {
        for (const row of scenario.examples) {
          if (row.index === state.exampleIndex) {
            baseValue = row.values[column];
            break;
          }
        }
      }
      if (baseValue !== null && value === baseValue) {
        delete nextOverrides[column];
      } else {
        nextOverrides[column] = value;
      }
      const next = /** @type {!Model} */ ({ ...state, exampleOverrides: nextOverrides });
      return { state: next, effects: previewEffects(next) };
    }

    case 'SET_STOP_STEP': {
      const requested = Number(msg['stepIndex'] || 1);
      const scenario = findSelectedScenario(state);
      const maxStep = scenario && scenario.steps.length > 0 ? scenario.steps.length : 1;
      const clamped = Math.max(1, Math.min(requested, maxStep));
      const next = /** @type {!Model} */ ({
        ...state,
        stopAtStep: clamped,
        run: state.run.kind === 'running' ? state.run : idleRun(),
      });
      return { state: next, effects: [...previewEffects(next), syncUrlEffect(next)] };
    }

    case 'EDIT_DATATABLE_CELL': {
      const stepIndex = Number(msg['stepIndex'] || 0);
      const rowIndex = Number(msg['rowIndex'] || 0);
      const colIndex = Number(msg['colIndex'] || 0);
      const value = String(msg['value'] || '');
      const table = getEffectiveDataTable(state, stepIndex);
      if (rowIndex < 0 || rowIndex >= table.length || colIndex < 0 || colIndex >= table[rowIndex].length) {
        return { state, effects: [] };
      }
      table[rowIndex][colIndex] = value;
      const nextOverrides = { ...state.dataTableOverrides, [String(stepIndex)]: table };
      const next = /** @type {!Model} */ ({ ...state, dataTableOverrides: nextOverrides });
      return { state: next, effects: previewEffects(next) };
    }

    case 'ADD_DATATABLE_ROW': {
      const stepIndex = Number(msg['stepIndex'] || 0);
      const table = getEffectiveDataTable(state, stepIndex);
      if (table.length === 0) {
        return { state, effects: [] };
      }
      const colCount = table[0].length;
      /** @type {!Array<string>} */
      const newRow = [];
      for (let i = 0; i < colCount; i++) {
        newRow.push('');
      }
      table.push(newRow);
      const nextOverrides = { ...state.dataTableOverrides, [String(stepIndex)]: table };
      const next = /** @type {!Model} */ ({ ...state, dataTableOverrides: nextOverrides });
      return { state: next, effects: previewEffects(next) };
    }

    case 'REMOVE_DATATABLE_ROW': {
      const stepIndex = Number(msg['stepIndex'] || 0);
      const rowIndex = Number(msg['rowIndex'] || 0);
      const table = getEffectiveDataTable(state, stepIndex);
      // Preserve header row (index 0) and keep at least 1 row
      if (rowIndex <= 0 || rowIndex >= table.length || table.length <= 1) {
        return { state, effects: [] };
      }
      table.splice(rowIndex, 1);
      const nextOverrides = { ...state.dataTableOverrides, [String(stepIndex)]: table };
      const next = /** @type {!Model} */ ({ ...state, dataTableOverrides: nextOverrides });
      return { state: next, effects: previewEffects(next) };
    }

    case 'EDIT_DOCSTRING': {
      const stepIndex = Number(msg['stepIndex'] || 0);
      const value = String(msg['value'] || '');
      const nextOverrides = { ...state.docStringOverrides, [String(stepIndex)]: value };
      const next = /** @type {!Model} */ ({ ...state, docStringOverrides: nextOverrides });
      return { state: next, effects: previewEffects(next) };
    }

    case 'SET_PARAM_VALUE': {
      const name = String(msg['name'] || '');
      if (!name) {
        return { state, effects: [] };
      }
      const value = msg['value'];
      const refresh = Boolean(msg['refreshPreview']);
      const nextParams = { ...state.paramValues, [name]: value };
      const next = /** @type {!Model} */ ({ ...state, paramValues: nextParams });
      const effects = [syncUrlEffect(next)];
      if (refresh) {
        effects.push(...previewEffects(next));
      }
      return { state: next, effects };
    }

    case 'TOGGLE_MULTI_PARAM': {
      const name = String(msg['name'] || '');
      const option = String(msg['option'] || '');
      const checked = Boolean(msg['checked']);
      if (!name || !option) {
        return { state, effects: [] };
      }
      const existing = Array.isArray(state.paramValues[name])
        ? /** @type {!Array<string>} */ (state.paramValues[name]).slice()
        : [];
      const filtered = existing.filter((item) => item !== option);
      if (checked) {
        filtered.push(option);
      }
      const nextParams = { ...state.paramValues, [name]: filtered };
      const next = /** @type {!Model} */ ({ ...state, paramValues: nextParams });
      return { state: next, effects: [...previewEffects(next), syncUrlEffect(next)] };
    }

    case 'APPLY_PROFILE': {
      const profileId = String(msg['profileId'] || '');
      const catalog = getCatalogData(state);
      if (!catalog) {
        return { state, effects: [] };
      }
      let matched = null;
      for (const profile of catalog.profiles) {
        if (profile.id === profileId) {
          matched = profile;
          break;
        }
      }
      if (!matched) {
        return { state, effects: [] };
      }
      const nextParams = { ...state.paramValues, ...matched.values };
      const next = /** @type {!Model} */ ({
        ...state,
        paramValues: nextParams,
        toast: `Applied profile: ${matched.name}`,
      });
      return {
        state: next,
        effects: [...previewEffects(next), syncUrlEffect(next), effect('CLEAR_TOAST_DELAYED')],
      };
    }

    case 'SET_TEARDOWN': {
      const enabled = Boolean(msg['enabled']);
      const next = /** @type {!Model} */ ({ ...state, teardownEnabled: enabled });
      return { state: next, effects: [syncUrlEffect(next)] };
    }

    case 'SET_RESET_BASELINE_BEFORE_RUN': {
      const enabled = Boolean(msg['enabled']);
      return {
        state: /** @type {!Model} */ ({ ...state, resetToBaselineBeforeRun: enabled }),
        effects: [],
      };
    }

    case 'PREVIEW_LOADED': {
      const data = /** @type {!PreviewData} */ (msg['data']);
      const nextParams = reconcileParamValues(state.paramValues, data.parameters || []);
      const next = /** @type {!Model} */ ({
        ...state,
        preview: success(data),
        paramValues: nextParams,
      });
      return { state: next, effects: [syncUrlEffect(next)] };
    }

    case 'PREVIEW_FAILED': {
      const err = String(msg['error'] || 'Preview failed');
      return {
        state: /** @type {!Model} */ ({
          ...state,
          preview: failure(err),
          clientErrors: appendClientError(state.clientErrors, 'preview', err),
        }),
        effects: [],
      };
    }

    case 'START_RUN': {
      if (state.run.kind === 'running') {
        return { state, effects: [] };
      }
      const body = buildSliceRequestBody(state, true);
      if (!body) {
        return { state, effects: [] };
      }
      const next = /** @type {!Model} */ ({
        ...state,
        run: runningRun(''),
      });
      return { state: next, effects: [effect('START_RUN_SSE', { body })] };
    }

    case 'RUN_HTTP_ERROR': {
      const err = String(msg['error'] || 'Run request rejected');
      const fieldErrors = /** @type {?Object<string, string>} */ (msg['fieldErrors'] || null);
      let nextPreview = state.preview;
      const existingPreview = getPreviewData(state);
      if (existingPreview && fieldErrors && Object.keys(fieldErrors).length > 0) {
        nextPreview = success({
          ...existingPreview,
          validationErrors: { ...existingPreview.validationErrors, ...fieldErrors },
        });
      }
      const nextRun = /** @type {!RunLifecycle} */ ({
        kind: 'failed',
        runId: '',
        errorMessage: err,
        reason: '',
        stepStatuses: {},
        logs: [],
        artifacts: [],
      });
      return {
        state: /** @type {!Model} */ ({
          ...state,
          preview: nextPreview,
          run: nextRun,
          toast: err,
          clientErrors: appendClientError(state.clientErrors, 'run', err),
        }),
        effects: [effect('CLEAR_TOAST_DELAYED')],
      };
    }

    case 'SSE_EVENT': {
      const eventName = String(msg['eventName'] || '');
      const payload = /** @type {!Object<string, *>} */ (msg['payload'] || {});
      return handleSseEvent(state, eventName, payload);
    }

    case 'RUN_STREAM_CLOSED': {
      if (state.run.kind !== 'running') {
        return { state, effects: [] };
      }
      const err = String(msg['error'] || 'Run stream closed unexpectedly');
      const nextRun = /** @type {!RunLifecycle} */ ({
        ...state.run,
        kind: 'failed',
        errorMessage: err,
      });
      return {
        state: /** @type {!Model} */ ({
          ...state,
          run: nextRun,
          clientErrors: appendClientError(state.clientErrors, 'sse', err),
        }),
        effects: [],
      };
    }

    case 'CANCEL_RUN': {
      if (state.run.kind !== 'running' || !state.run.runId) {
        return { state, effects: [] };
      }
      return {
        state,
        effects: [effect('CANCEL_RUN_HTTP', { runId: state.run.runId })],
      };
    }

    case 'CANCEL_FAILED': {
      const err = String(msg['error'] || 'Cancel failed');
      return {
        state: /** @type {!Model} */ ({
          ...state,
          toast: err,
          clientErrors: appendClientError(state.clientErrors, 'cancel', err),
        }),
        effects: [effect('CLEAR_TOAST_DELAYED')],
      };
    }

    case 'COPY_SHARE_URL': {
      return {
        state,
        effects: [effect('COPY_SHARE_URL', { secretParamNames: getSecretParamNames(state) })],
      };
    }

    case 'COPY_TEXT': {
      return {
        state,
        effects: [
          effect('COPY_TEXT', {
            text: String(msg['text'] || ''),
            label: String(msg['label'] || 'Value'),
          }),
        ],
      };
    }

    case 'COPY_DIAGNOSTICS': {
      return { state, effects: [effect('COPY_DIAGNOSTICS')] };
    }

    case 'SHOW_TOAST': {
      return {
        state: /** @type {!Model} */ ({ ...state, toast: String(msg['message'] || '') }),
        effects: [effect('CLEAR_TOAST_DELAYED')],
      };
    }

    case 'CLEAR_TOAST': {
      return { state: /** @type {!Model} */ ({ ...state, toast: null }), effects: [] };
    }

    case 'CLIENT_ERROR': {
      const source = String(msg['source'] || 'client');
      const message = String(msg['message'] || 'Unexpected error');
      return {
        state: /** @type {!Model} */ ({
          ...state,
          clientErrors: appendClientError(state.clientErrors, source, message),
          activeBannerError: `${source}: ${message}`,
        }),
        effects: [],
      };
    }

    case 'DISMISS_BANNER': {
      return { state: /** @type {!Model} */ ({ ...state, activeBannerError: null }), effects: [] };
    }

    case 'OPEN_BASELINE_MODAL': {
      const catalog = getCatalogData(state);
      if (!catalog || !catalog.baselineSupported || state.baselineOutcome.kind === 'running') {
        return { state, effects: [] };
      }
      const rawParams = msg['params'];
      const params =
        rawParams && typeof rawParams === 'object'
          ? { .../** @type {!Object<string, *>} */ (rawParams) }
          : { ...state.paramValues };
      const sourceLabel = String(msg['sourceLabel'] || 'Current Workbench Parameters');
      /** @type {!BaselineModalState} */
      const modal = {
        params,
        displayEntries: buildDisplayEntries(params, getSecretParamNames(state)),
        sourceLabel,
      };
      return { state: /** @type {!Model} */ ({ ...state, baselineModal: modal }), effects: [] };
    }

    case 'CLOSE_BASELINE_MODAL': {
      if (!state.baselineModal) {
        return { state, effects: [] };
      }
      return { state: /** @type {!Model} */ ({ ...state, baselineModal: null }), effects: [] };
    }

    case 'CONFIRM_BASELINE': {
      if (!state.baselineModal || state.baselineOutcome.kind === 'running') {
        return { state, effects: [] };
      }
      const paramValues = { ...state.baselineModal.params };
      /** @type {!BaselineOutcomeState} */
      const runningOutcome = { kind: 'running', error: '', artifacts: [], logs: [] };
      const next = /** @type {!Model} */ ({
        ...state,
        baselineModal: null,
        baselineOutcome: runningOutcome,
      });
      return { state: next, effects: [effect('POST_BASELINE', { paramValues })] };
    }

    case 'BASELINE_SUCCEEDED': {
      const data = /** @type {!Object<string, *>} */ (msg['data'] || {});
      const status = String(data['status'] || 'SUCCEEDED');
      const succeeded = status === 'SUCCEEDED';
      const error = String(data['error'] || (succeeded ? '' : 'Baseline reset failed'));
      /** @type {!BaselineOutcomeState} */
      const outcome = {
        kind: succeeded ? 'succeeded' : 'failed',
        error,
        artifacts: normalizeArtifacts(data['artifacts']),
        logs: normalizeLogs(data['logs']),
      };
      return {
        state: /** @type {!Model} */ ({
          ...state,
          baselineOutcome: outcome,
          toast: succeeded ? 'Baseline reset succeeded' : `Baseline reset failed: ${error}`,
        }),
        effects: [effect('CLEAR_TOAST_DELAYED')],
      };
    }

    case 'BASELINE_FAILED': {
      const err = String(msg['error'] || 'Baseline reset request failed');
      /** @type {!BaselineOutcomeState} */
      const outcome = { kind: 'failed', error: err, artifacts: [], logs: [] };
      return {
        state: /** @type {!Model} */ ({
          ...state,
          baselineOutcome: outcome,
          toast: err,
          clientErrors: appendClientError(state.clientErrors, 'baseline', err),
        }),
        effects: [effect('CLEAR_TOAST_DELAYED')],
      };
    }

    case 'LOAD_RECENT_RUN': {
      const runId = String(msg['id'] || '');
      const matched = state.recentRuns.find((entry) => entry.id === runId) || null;
      if (!matched) {
        return { state, effects: [] };
      }
      const base = /** @type {!Model} */ ({
        ...state,
        featureUri: matched.featureUri,
        scenarioIndex: matched.scenarioIndex,
        exampleIndex: matched.exampleIndex,
        stopAtStep: matched.stopAtStep,
        exampleOverrides: {},
        dataTableOverrides: {},
        docStringOverrides: {},
        paramValues: { ...matched.paramValues },
        run: state.run.kind === 'running' ? state.run : idleRun(),
        toast: `Loaded recent run: ${matched.scenarioName}`,
      });
      const reconciled = reconcileSelectionWithCatalog(base);
      const next = /** @type {!Model} */ ({ ...reconciled, preview: loading() });
      return {
        state: next,
        effects: [...previewEffects(next), syncUrlEffect(next), effect('CLEAR_TOAST_DELAYED')],
      };
    }

    case 'BASELINE_RECENT_RUN': {
      const catalog = getCatalogData(state);
      if (!catalog || !catalog.baselineSupported || state.baselineOutcome.kind === 'running') {
        return { state, effects: [] };
      }
      const runId = String(msg['id'] || '');
      const matched = state.recentRuns.find((entry) => entry.id === runId) || null;
      if (!matched) {
        return { state, effects: [] };
      }
      const params = { ...matched.paramValues };
      /** @type {!BaselineModalState} */
      const modal = {
        params,
        displayEntries: buildDisplayEntries(params, getSecretParamNames(state)),
        sourceLabel: `${matched.scenarioName} (Slice 1..${matched.stopAtStep})`,
      };
      return { state: /** @type {!Model} */ ({ ...state, baselineModal: modal }), effects: [] };
    }

    case 'CLEAR_RECENT_RUNS': {
      return {
        state: /** @type {!Model} */ ({
          ...state,
          recentRuns: [],
          toast: 'Cleared recent runs',
        }),
        effects: [
          effect('SAVE_RECENT_RUNS', { entries: [], secretParamNames: [] }),
          effect('CLEAR_TOAST_DELAYED'),
        ],
      };
    }

    default:
      return { state, effects: [] };
  }
}
