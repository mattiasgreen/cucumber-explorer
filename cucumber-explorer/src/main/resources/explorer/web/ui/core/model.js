/**
 * Pure domain types, RemoteData, RunLifecycle, and initial Model for Cucumber Explorer.
 * Zero DOM, zero I/O, zero derived fields.
 */

/**
 * @typedef {{
 *   index: number,
 *   background: boolean,
 *   keyword: string,
 *   text: string,
 *   rawDataTable: !Array<!Array<string>>,
 *   docString: ?string
 * }}
 */
export let CatalogStep;

/**
 * @typedef {{
 *   index: number,
 *   tags: !Array<string>,
 *   values: !Object<string, string>
 * }}
 */
export let CatalogExampleRow;

/**
 * @typedef {{
 *   index: number,
 *   name: string,
 *   description: string,
 *   ruleName: string,
 *   effectiveTags: !Array<string>,
 *   steps: !Array<!CatalogStep>,
 *   examples: !Array<!CatalogExampleRow>
 * }}
 */
export let CatalogScenario;

/**
 * @typedef {{
 *   uri: string,
 *   name: string,
 *   description: string,
 *   tags: !Array<string>,
 *   scenarios: !Array<!CatalogScenario>
 * }}
 */
export let CatalogFeature;

/**
 * @typedef {{
 *   uri: string,
 *   line: number,
 *   column: number,
 *   message: string
 * }}
 */
export let CatalogParseError;

/**
 * @typedef {{
 *   id: string,
 *   name: string,
 *   description: string,
 *   values: !Object<string, *>
 * }}
 */
export let CatalogProfile;

/**
 * @typedef {{
 *   features: !Array<!CatalogFeature>,
 *   parseErrors: !Array<!CatalogParseError>,
 *   profiles: !Array<!CatalogProfile>,
 *   baselineSupported: (boolean|undefined)
 * }}
 */
export let CatalogData;

/**
 * @typedef {{
 *   version: string,
 *   gitSha: string,
 *   buildTime: string,
 *   javaVersion: string,
 *   os: string
 * }}
 */
export let VersionInfo;

/**
 * @typedef {{
 *   name: string,
 *   label: string,
 *   description: string,
 *   type: string,
 *   visibility: string,
 *   defaultValue: *,
 *   options: !Array<string>,
 *   pattern: string,
 *   sourceTag: string
 * }}
 */
export let ProjectedParameter;

/**
 * @typedef {{
 *   gherkinText: string,
 *   activeStepCount: number,
 *   parameters: !Array<!ProjectedParameter>,
 *   validationErrors: !Object<string, string>
 * }}
 */
export let PreviewData;

/**
 * @typedef {{
 *   kind: string,
 *   data: *,
 *   error: string
 * }}
 */
export let RemoteData;

/**
 * @typedef {{
 *   status: string,
 *   durationMs: number,
 *   errorMessage: string,
 *   stackTrace: string
 * }}
 */
export let StepRunStatus;

/**
 * @typedef {{
 *   timestamp: string,
 *   level: string,
 *   logger: string,
 *   message: string
 * }}
 */
export let LogEntry;

/**
 * @typedef {{
 *   label: string,
 *   kind: string,
 *   value: string,
 *   url: string
 * }}
 */
export let ArtifactItem;

/**
 * @typedef {{
 *   kind: string,
 *   runId: string,
 *   errorMessage: string,
 *   reason: string,
 *   stepStatuses: !Object<string, !StepRunStatus>,
 *   logs: !Array<!LogEntry>,
 *   artifacts: !Array<!ArtifactItem>
 * }}
 */
export let RunLifecycle;

/**
 * @typedef {{
 *   source: string,
 *   message: string
 * }}
 */
export let ClientError;

/**
 * @typedef {{
 *   featureUri: string,
 *   scenarioIndex: number,
 *   exampleIndex: number,
 *   stopAtStep: ?number,
 *   teardownEnabled: boolean,
 *   searchQuery: string,
 *   paramValues: !Object<string, *>
 * }}
 */
export let RouteParams;

/**
 * @typedef {{
 *   key: string,
 *   value: string
 * }}
 */
export let ParamDisplayEntry;

/**
 * @typedef {{
 *   params: !Object<string, *>,
 *   displayEntries: !Array<!ParamDisplayEntry>,
 *   sourceLabel: string
 * }}
 */
export let BaselineModalState;

/**
 * @typedef {{
 *   kind: string,
 *   error: string,
 *   artifacts: !Array<!ArtifactItem>,
 *   logs: !Array<!LogEntry>
 * }}
 */
export let BaselineOutcomeState;

/**
 * @typedef {{
 *   id: string,
 *   timestamp: string,
 *   featureUri: string,
 *   scenarioIndex: number,
 *   scenarioName: string,
 *   exampleIndex: number,
 *   stopAtStep: number,
 *   status: string,
 *   paramValues: !Object<string, *>,
 *   artifacts: !Array<!ArtifactItem>
 * }}
 */
export let RecentRunEntry;

/**
 * @typedef {{
 *   catalog: !RemoteData,
 *   version: !RemoteData,
 *   preview: !RemoteData,
 *   searchQuery: string,
 *   featureUri: string,
 *   scenarioIndex: number,
 *   exampleIndex: number,
 *   stopAtStep: ?number,
 *   teardownEnabled: boolean,
 *   resetToBaselineBeforeRun: boolean,
 *   exampleOverrides: !Object<string, string>,
 *   dataTableOverrides: !Object<string, !Array<!Array<string>>>,
 *   docStringOverrides: !Object<string, string>,
 *   paramValues: !Object<string, *>,
 *   run: !RunLifecycle,
 *   baselineModal: ?BaselineModalState,
 *   baselineOutcome: !BaselineOutcomeState,
 *   recentRuns: !Array<!RecentRunEntry>,
 *   toast: ?string,
 *   clientErrors: !Array<!ClientError>,
 *   activeBannerError: ?string
 * }}
 */
export let Model;

/**
 * @typedef {{
 *   type: string,
 *   payload: !Object<string, *>
 * }}
 */
export let Effect;

/**
 * @typedef {{
 *   state: !Model,
 *   effects: !Array<!Effect>
 * }}
 */
export let StepResult;

/** @return {!RemoteData} */
export function notAsked() {
  return { kind: 'not_asked', data: null, error: '' };
}

/** @return {!RemoteData} */
export function loading() {
  return { kind: 'loading', data: null, error: '' };
}

/**
 * @param {string} error
 * @return {!RemoteData}
 */
export function failure(error) {
  return { kind: 'failure', data: null, error: String(error || 'Unknown error') };
}

/**
 * @param {*} data
 * @return {!RemoteData}
 */
export function success(data) {
  return { kind: 'success', data, error: '' };
}

/** @return {!RunLifecycle} */
export function idleRun() {
  return {
    kind: 'idle',
    runId: '',
    errorMessage: '',
    reason: '',
    stepStatuses: {},
    logs: [],
    artifacts: [],
  };
}

/**
 * @param {string=} runId
 * @return {!RunLifecycle}
 */
export function runningRun(runId) {
  return {
    kind: 'running',
    runId: runId || '',
    errorMessage: '',
    reason: '',
    stepStatuses: {},
    logs: [],
    artifacts: [],
  };
}

/** @return {!BaselineOutcomeState} */
export function idleBaselineOutcome() {
  return {
    kind: 'idle',
    error: '',
    artifacts: [],
    logs: [],
  };
}

/** @return {!Model} */
export function initialModel() {
  return {
    catalog: notAsked(),
    version: notAsked(),
    preview: notAsked(),
    searchQuery: '',
    featureUri: '',
    scenarioIndex: 0,
    exampleIndex: 0,
    stopAtStep: null,
    teardownEnabled: false,
    resetToBaselineBeforeRun: false,
    exampleOverrides: {},
    dataTableOverrides: {},
    docStringOverrides: {},
    paramValues: {},
    run: idleRun(),
    baselineModal: null,
    baselineOutcome: idleBaselineOutcome(),
    recentRuns: [],
    toast: null,
    clientErrors: [],
    activeBannerError: null,
  };
}
