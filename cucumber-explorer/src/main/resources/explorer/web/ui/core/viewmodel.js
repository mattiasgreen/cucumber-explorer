/**
 * Pure derived selectors (Bucket 0: Derived Projections) for Cucumber Explorer.
 * Zero DOM, zero I/O, zero mutation of state.
 */

import {
  ArtifactItem,
  BaselineModalState,
  BaselineOutcomeState,
  CatalogData,
  CatalogExampleRow,
  CatalogFeature,
  CatalogParseError,
  CatalogProfile,
  CatalogScenario,
  CatalogStep,
  LogEntry,
  Model,
  PreviewData,
  ProjectedParameter,
  RecentRunEntry,
  StepRunStatus,
  VersionInfo,
} from './model.js';

/**
 * @typedef {{
 *   name: string,
 *   baseValue: string,
 *   value: string,
 *   overridden: boolean
 * }}
 */
export let ExampleColumnVm;

/**
 * @typedef {{
 *   index: number,
 *   background: boolean,
 *   keyword: string,
 *   text: string,
 *   included: boolean,
 *   isStopBoundary: boolean,
 *   runStatus: string,
 *   durationMs: number,
 *   errorMessage: string,
 *   stackTrace: string,
 *   hasDataTable: boolean,
 *   dataTable: !Array<!Array<string>>,
 *   hasDocString: boolean,
 *   docString: string
 * }}
 */
export let StepVm;

/**
 * @typedef {{
 *   name: string,
 *   label: string,
 *   description: string,
 *   type: string,
 *   visibility: string,
 *   required: boolean,
 *   value: *,
 *   options: !Array<string>,
 *   pattern: string,
 *   sourceTag: string,
 *   sourceKind: string,
 *   error: string
 * }}
 */
export let ParameterVm;

/**
 * @typedef {{
 *   uri: string,
 *   name: string,
 *   tags: !Array<string>,
 *   scenarios: !Array<!CatalogScenario>
 * }}
 */
export let FilteredFeatureVm;

/**
 * @typedef {{
 *   kind: string,
 *   isRunning: boolean,
 *   canRun: boolean,
 *   canCancel: boolean,
 *   runId: string,
 *   bannerText: string,
 *   bannerTone: string,
 *   logs: !Array<!LogEntry>,
 *   artifacts: !Array<!ArtifactItem>,
 *   showHandoff: boolean
 * }}
 */
export let RunVm;

/**
 * @typedef {{
 *   catalogStatus: string,
 *   catalogError: string,
 *   searchQuery: string,
 *   filteredFeatures: !Array<!FilteredFeatureVm>,
 *   totalScenarioCount: number,
 *   visibleScenarioCount: number,
 *   parseErrors: !Array<!CatalogParseError>,
 *   profiles: !Array<!CatalogProfile>,
 *   selectedFeature: ?CatalogFeature,
 *   selectedScenario: ?CatalogScenario,
 *   effectiveStopAtStep: number,
 *   steps: !Array<!StepVm>,
 *   exampleRows: !Array<!CatalogExampleRow>,
 *   selectedExampleIndex: number,
 *   exampleColumns: !Array<!ExampleColumnVm>,
 *   previewStatus: string,
 *   previewError: string,
 *   sliceGherkinText: string,
 *   visibleParameters: !Array<!ParameterVm>,
 *   secretParamNames: !Array<string>,
 *   hasValidationErrors: boolean,
 *   teardownEnabled: boolean,
 *   resetToBaselineBeforeRun: boolean,
 *   baselineSupported: boolean,
 *   canResetBaseline: boolean,
 *   baselineModal: ?BaselineModalState,
 *   baselineOutcome: !BaselineOutcomeState,
 *   recentRuns: !Array<!RecentRunEntry>,
 *   run: !RunVm,
 *   versionBadgeText: string,
 *   versionTitle: string,
 *   toast: ?string,
 *   activeBannerError: ?string
 * }}
 */
export let WorkbenchViewModel;

/**
 * Formats a concise provenance badge string.
 *
 * @param {string|!VersionInfo|null} version
 * @return {string}
 */
export function formatVersionBadge(version) {
  if (!version) {
    return 'cucumber-explorer';
  }
  if (typeof version === 'string') {
    return `cucumber-explorer ${version}`;
  }
  const sha = version.gitSha ? ` (${version.gitSha})` : '';
  return `cucumber-explorer ${version.version}${sha}`;
}

/**
 * Returns the parsed CatalogData if loaded, otherwise null.
 *
 * @param {!Model} state
 * @return {?CatalogData}
 */
export function getCatalogData(state) {
  if (state.catalog.kind !== 'success' || !state.catalog.data) {
    return null;
  }
  return /** @type {!CatalogData} */ (state.catalog.data);
}

/**
 * Returns the parsed PreviewData if loaded, otherwise null.
 *
 * @param {!Model} state
 * @return {?PreviewData}
 */
export function getPreviewData(state) {
  if (state.preview.kind !== 'success' || !state.preview.data) {
    return null;
  }
  return /** @type {!PreviewData} */ (state.preview.data);
}

/**
 * Returns the list of SECRET parameter names from the active preview projection.
 *
 * @param {!Model} state
 * @return {!Array<string>}
 */
export function getSecretParamNames(state) {
  const preview = getPreviewData(state);
  if (!preview) {
    return [];
  }
  /** @type {!Array<string>} */
  const out = [];
  for (const param of preview.parameters) {
    if (param.type === 'SECRET') {
      out.push(param.name);
    }
  }
  return out;
}

/**
 * Finds the currently selected feature in the loaded catalog.
 *
 * @param {!Model} state
 * @return {?CatalogFeature}
 */
export function findSelectedFeature(state) {
  const catalog = getCatalogData(state);
  if (!catalog || catalog.features.length === 0) {
    return null;
  }
  for (const feature of catalog.features) {
    if (feature.uri === state.featureUri) {
      return feature;
    }
  }
  return catalog.features[0];
}

/**
 * Finds the currently selected scenario in the loaded catalog.
 *
 * @param {!Model} state
 * @return {?CatalogScenario}
 */
export function findSelectedScenario(state) {
  const feature = findSelectedFeature(state);
  if (!feature || feature.scenarios.length === 0) {
    return null;
  }
  for (const sc of feature.scenarios) {
    if (sc.index === state.scenarioIndex) {
      return sc;
    }
  }
  return feature.scenarios[0];
}

/**
 * Computes the effective 1-based stop step for a scenario.
 *
 * @param {!Model} state
 * @param {?CatalogScenario} scenario
 * @return {number}
 */
export function computeEffectiveStopAtStep(state, scenario) {
  if (!scenario || scenario.steps.length === 0) {
    return 1;
  }
  if (state.stopAtStep === null) {
    return scenario.steps.length;
  }
  return Math.max(1, Math.min(state.stopAtStep, scenario.steps.length));
}

/**
 * @param {!CatalogFeature} feature
 * @param {!CatalogScenario} scenario
 * @param {!Array<string>} tokens
 * @return {boolean}
 */
function scenarioMatchesTokens(feature, scenario, tokens) {
  const haystack = [
    feature.name,
    feature.uri,
    scenario.name,
    scenario.ruleName || '',
    ...(feature.tags || []),
    ...(scenario.effectiveTags || []),
  ]
    .join(' ')
    .toLowerCase();

  for (const token of tokens) {
    if (!haystack.includes(token)) {
      return false;
    }
  }
  return true;
}

/**
 * @param {!Array<!CatalogFeature>} features
 * @param {string} searchQuery
 * @return {{ filtered: !Array<!FilteredFeatureVm>, total: number, visible: number }}
 */
function filterCatalogFeatures(features, searchQuery) {
  const tokens = searchQuery
    .trim()
    .toLowerCase()
    .split(/\s+/)
    .filter((t) => t.length > 0);

  /** @type {!Array<!FilteredFeatureVm>} */
  const filtered = [];
  let total = 0;
  let visible = 0;

  for (const feature of features) {
    total += feature.scenarios.length;
    const matching =
      tokens.length === 0
        ? feature.scenarios
        : feature.scenarios.filter((sc) => scenarioMatchesTokens(feature, sc, tokens));
    if (matching.length > 0) {
      visible += matching.length;
      filtered.push({
        uri: feature.uri,
        name: feature.name,
        tags: feature.tags || [],
        scenarios: matching,
      });
    }
  }
  return { filtered, total, visible };
}

/**
 * @param {!Model} state
 * @param {?CatalogScenario} scenario
 * @param {number} stopAt
 * @return {!Array<!StepVm>}
 */
function buildStepVms(state, scenario, stopAt) {
  if (!scenario) {
    return [];
  }
  /** @type {!Array<!StepVm>} */
  const out = [];
  for (const step of scenario.steps) {
    const key = String(step.index);
    const runStatusObj = /** @type {?StepRunStatus} */ (state.run.stepStatuses[key] || null);
    const overrideTable = state.dataTableOverrides[key];
    const baseTable = step.rawDataTable || [];
    const effectiveTable = overrideTable || baseTable;
    const hasDocString = step.docString !== null && step.docString !== undefined;
    const overrideDoc = Object.prototype.hasOwnProperty.call(state.docStringOverrides, key)
      ? state.docStringOverrides[key]
      : null;

    out.push({
      index: step.index,
      background: Boolean(step.background),
      keyword: step.keyword,
      text: step.text,
      included: step.index <= stopAt,
      isStopBoundary: step.index === stopAt,
      runStatus: runStatusObj ? runStatusObj.status : '',
      durationMs: runStatusObj ? runStatusObj.durationMs : 0,
      errorMessage: runStatusObj ? runStatusObj.errorMessage : '',
      stackTrace: runStatusObj ? runStatusObj.stackTrace : '',
      hasDataTable: effectiveTable.length > 0,
      dataTable: effectiveTable,
      hasDocString,
      docString: overrideDoc !== null ? overrideDoc : step.docString || '',
    });
  }
  return out;
}

/**
 * @param {!Model} state
 * @param {?CatalogScenario} scenario
 * @return {!Array<!ExampleColumnVm>}
 */
function buildExampleColumns(state, scenario) {
  if (!scenario || !scenario.examples || scenario.examples.length === 0) {
    return [];
  }
  let selected = scenario.examples[0];
  for (const row of scenario.examples) {
    if (row.index === state.exampleIndex) {
      selected = row;
      break;
    }
  }
  /** @type {!Array<!ExampleColumnVm>} */
  const cols = [];
  const entries = Object.entries(selected.values || {});
  for (const [name, baseVal] of entries) {
    const hasOverride = Object.prototype.hasOwnProperty.call(state.exampleOverrides, name);
    const effectiveVal = hasOverride ? state.exampleOverrides[name] : baseVal;
    cols.push({
      name,
      baseValue: baseVal,
      value: effectiveVal,
      overridden: hasOverride && effectiveVal !== baseVal,
    });
  }
  return cols;
}

/**
 * @param {string} sourceTag
 * @return {string}
 */
function classifySourceTag(sourceTag) {
  if (!sourceTag) {
    return 'default';
  }
  if (sourceTag.startsWith('resolver')) {
    return 'resolver';
  }
  if (sourceTag.startsWith('@') || sourceTag.startsWith('tag')) {
    return 'tag';
  }
  return 'default';
}

/**
 * @param {!Model} state
 * @param {?PreviewData} preview
 * @return {!Array<!ParameterVm>}
 */
function buildVisibleParameters(state, preview) {
  if (!preview) {
    return [];
  }
  const errors = preview.validationErrors || {};
  /** @type {!Array<!ParameterVm>} */
  const out = [];
  for (const param of preview.parameters) {
    if (param.visibility === 'HIDDEN') {
      continue;
    }
    const hasValue = Object.prototype.hasOwnProperty.call(state.paramValues, param.name);
    let value = hasValue ? state.paramValues[param.name] : param.defaultValue;
    if (value === null || value === undefined) {
      if (param.type === 'BOOLEAN') {
        value = false;
      } else if (param.type === 'MULTI_SELECT' || param.type === 'STRING_LIST') {
        value = [];
      } else {
        value = '';
      }
    }
    out.push({
      name: param.name,
      label: param.label || param.name,
      description: param.description || '',
      type: param.type,
      visibility: param.visibility,
      required: param.visibility === 'REQUIRED',
      value,
      options: param.options || [],
      pattern: param.pattern || '',
      sourceTag: param.sourceTag || '',
      sourceKind: classifySourceTag(param.sourceTag || ''),
      error: errors[param.name] || '',
    });
  }
  return out;
}

/**
 * @param {!Model} state
 * @param {?CatalogScenario} scenario
 * @return {!RunVm}
 */
function buildRunVm(state, scenario) {
  const run = state.run;
  const isRunning = run.kind === 'running';
  let bannerText = '';
  let bannerTone = 'idle';
  if (run.kind === 'running') {
    bannerText = run.runId ? `Run ${run.runId}: RUNNING` : 'Starting run...';
    bannerTone = 'running';
  } else if (run.kind === 'succeeded') {
    bannerText = `Run ${run.runId}: PASSED`;
    bannerTone = 'passed';
  } else if (run.kind === 'failed') {
    const suffix = run.errorMessage ? ` — ${run.errorMessage}` : '';
    bannerText = `Run ${run.runId || '(rejected)'}: FAILED${suffix}`;
    bannerTone = 'failed';
  } else if (run.kind === 'cancelled') {
    const suffix = run.reason ? ` — ${run.reason}` : '';
    bannerText = `Run ${run.runId}: CANCELLED${suffix}`;
    bannerTone = 'cancelled';
  }

  return {
    kind: run.kind,
    isRunning,
    canRun: !isRunning && scenario !== null && state.preview.kind === 'success',
    canCancel: isRunning && Boolean(run.runId),
    runId: run.runId,
    bannerText,
    bannerTone,
    logs: run.logs,
    artifacts: run.artifacts,
    showHandoff: run.kind !== 'idle',
  };
}

/**
 * Computes the complete derived ViewModel from the current Model.
 *
 * @param {!Model} state
 * @return {!WorkbenchViewModel}
 */
export function viewModel(state) {
  const catalog = getCatalogData(state);
  const preview = getPreviewData(state);
  const features = catalog ? catalog.features : [];
  const filteredResult = filterCatalogFeatures(features, state.searchQuery);
  const selectedFeature = findSelectedFeature(state);
  const selectedScenario = findSelectedScenario(state);
  const stopAt = computeEffectiveStopAtStep(state, selectedScenario);
  const visibleParameters = buildVisibleParameters(state, preview);
  const secretParamNames = getSecretParamNames(state);
  const validationErrors = preview ? preview.validationErrors || {} : {};
  const hasValidationErrors = Object.keys(validationErrors).length > 0;

  const versionData =
    state.version.kind === 'success' && state.version.data
      ? /** @type {!VersionInfo} */ (state.version.data)
      : null;
  const versionBadgeText = formatVersionBadge(versionData);
  const versionTitle = versionData
    ? `Version ${versionData.version} (${versionData.gitSha}) · Built ${versionData.buildTime} · Java ${versionData.javaVersion} · ${versionData.os}`
    : 'Build provenance unavailable';
  const baselineSupported = Boolean(catalog && catalog.baselineSupported);
  const canResetBaseline = baselineSupported && state.baselineOutcome.kind !== 'running';

  return {
    catalogStatus: state.catalog.kind,
    catalogError: state.catalog.error,
    searchQuery: state.searchQuery,
    filteredFeatures: filteredResult.filtered,
    totalScenarioCount: filteredResult.total,
    visibleScenarioCount: filteredResult.visible,
    parseErrors: catalog ? catalog.parseErrors : [],
    profiles: catalog ? catalog.profiles : [],
    selectedFeature,
    selectedScenario,
    effectiveStopAtStep: stopAt,
    steps: buildStepVms(state, selectedScenario, stopAt),
    exampleRows: selectedScenario ? selectedScenario.examples || [] : [],
    selectedExampleIndex: state.exampleIndex,
    exampleColumns: buildExampleColumns(state, selectedScenario),
    previewStatus: state.preview.kind,
    previewError: state.preview.error,
    sliceGherkinText: preview ? preview.gherkinText : '',
    visibleParameters,
    secretParamNames,
    hasValidationErrors,
    teardownEnabled: state.teardownEnabled,
    resetToBaselineBeforeRun: state.resetToBaselineBeforeRun,
    baselineSupported,
    canResetBaseline,
    baselineModal: state.baselineModal,
    baselineOutcome: state.baselineOutcome,
    recentRuns: state.recentRuns,
    run: buildRunVm(state, selectedScenario),
    versionBadgeText,
    versionTitle,
    toast: state.toast,
    activeBannerError: state.activeBannerError,
  };
}

/**
 * Builds a strictly redacted client diagnostic snapshot (zero SECRET values).
 *
 * @param {!Model} state
 * @return {!Object<string, *>}
 */
export function buildRedactedClientDiagnostics(state) {
  const secretSet = new Set(getSecretParamNames(state));
  /** @type {!Object<string, *>} */
  const redactedParams = {};
  const paramValues = state.paramValues || {};
  for (const key of Object.keys(paramValues)) {
    if (secretSet.has(key)) {
      redactedParams[key] = '[REDACTED]';
    } else {
      redactedParams[key] = paramValues[key];
    }
  }
  return {
    featureUri: state.featureUri,
    scenarioIndex: state.scenarioIndex,
    exampleIndex: state.exampleIndex,
    stopAtStep: state.stopAtStep,
    teardownEnabled: state.teardownEnabled,
    searchQuery: state.searchQuery,
    paramValues: redactedParams,
    runState: state.run.kind,
    runId: state.run.runId,
    clientErrors: state.clientErrors,
  };
}
