import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

import { initialModel } from '../../main/resources/explorer/web/ui/core/model.js';
import { formatUrl, parseUrl } from '../../main/resources/explorer/web/ui/core/router.js';
import { step } from '../../main/resources/explorer/web/ui/core/update.js';
import {
  buildRedactedClientDiagnostics,
  formatVersionBadge,
  viewModel,
} from '../../main/resources/explorer/web/ui/core/viewmodel.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const UI_CORE_DIR = path.resolve(__dirname, '../../main/resources/explorer/web/ui/core');

function sampleCatalog() {
  return {
    features: [
      {
        uri: 'features/orders.feature',
        name: 'Order Lifecycle',
        description: '',
        tags: ['@orders'],
        scenarios: [
          {
            index: 0,
            name: 'Create and pay order',
            description: '',
            ruleName: 'Happy path',
            effectiveTags: ['@orders', '@checkout'],
            steps: [
              {
                index: 1,
                background: true,
                keyword: 'Given ',
                text: 'an authenticated customer',
                rawDataTable: [],
                docString: null,
              },
              {
                index: 2,
                background: false,
                keyword: 'When ',
                text: 'the customer creates an order with items:',
                rawDataTable: [
                  ['sku', 'qty'],
                  ['BOOK-1', '2'],
                ],
                docString: null,
              },
              {
                index: 3,
                background: false,
                keyword: 'And ',
                text: 'attaches delivery notes:',
                rawDataTable: [],
                docString: 'Leave at reception',
              },
            ],
            examples: [],
          },
          {
            index: 1,
            name: 'Checkout with <tier>',
            description: '',
            ruleName: 'Tiers',
            effectiveTags: ['@orders', '@vip'],
            steps: [
              {
                index: 1,
                background: false,
                keyword: 'Given ',
                text: 'a "<tier>" customer in "<region>"',
                rawDataTable: [],
                docString: null,
              },
            ],
            examples: [
              { index: 0, tags: [], values: { tier: 'gold', region: 'EU' } },
              { index: 1, tags: ['@us'], values: { tier: 'platinum', region: 'US' } },
            ],
          },
        ],
      },
    ],
    parseErrors: [
      { uri: 'features/broken.feature', line: 4, column: 2, message: 'Unexpected token' },
    ],
    profiles: [
      {
        id: 'staging-eu',
        name: 'Staging EU',
        description: 'Defaults for EU staging',
        values: {
          env: 'staging',
          dryRun: true,
          regions: ['EU', 'UK'],
          tagsList: ['alpha', 'beta'],
        },
      },
    ],
  };
}

function samplePreview() {
  return {
    gherkinText: 'Feature: Order Lifecycle\n  Scenario: Create and pay order\n    Given an authenticated customer\n',
    activeStepCount: 2,
    parameters: [
      {
        name: 'env',
        label: 'Environment',
        description: 'Target environment',
        type: 'SINGLE_SELECT',
        visibility: 'REQUIRED',
        defaultValue: 'dev',
        options: ['dev', 'staging'],
        pattern: '',
        sourceTag: 'global',
      },
      {
        name: 'dryRun',
        label: 'Dry Run',
        description: '',
        type: 'BOOLEAN',
        visibility: 'OPTIONAL',
        defaultValue: false,
        options: [],
        pattern: '',
        sourceTag: '@orders',
      },
      {
        name: 'regions',
        label: 'Regions',
        description: '',
        type: 'MULTI_SELECT',
        visibility: 'OPTIONAL',
        defaultValue: [],
        options: ['EU', 'UK', 'US'],
        pattern: '',
        sourceTag: 'resolver:region',
      },
      {
        name: 'tagsList',
        label: 'Extra Tags',
        description: '',
        type: 'STRING_LIST',
        visibility: 'OPTIONAL',
        defaultValue: [],
        options: [],
        pattern: '',
        sourceTag: '',
      },
      {
        name: 'apiToken',
        label: 'API Token',
        description: 'Must never leak into URLs',
        type: 'SECRET',
        visibility: 'REQUIRED',
        defaultValue: null,
        options: [],
        pattern: '',
        sourceTag: '@checkout',
      },
      {
        name: 'hiddenInternal',
        label: 'Hidden Internal',
        description: '',
        type: 'STRING',
        visibility: 'HIDDEN',
        defaultValue: 'x',
        options: [],
        pattern: '',
        sourceTag: '',
      },
    ],
    validationErrors: {
      apiToken: 'API Token is required',
    },
  };
}

test('ui/core modules contain zero browser/IO globals', () => {
  const files = fs.readdirSync(UI_CORE_DIR).filter((f) => f.endsWith('.js'));
  assert.ok(files.length >= 4);
  for (const file of files) {
    const src = fs.readFileSync(path.join(UI_CORE_DIR, file), 'utf8');
    assert.doesNotMatch(src, /\bwindow\b/, `${file} must not reference window`);
    assert.doesNotMatch(src, /\bdocument\b/, `${file} must not reference document`);
    assert.doesNotMatch(src, /\bfetch\b/, `${file} must not reference fetch`);
    assert.doesNotMatch(src, /\blocalStorage\b/, `${file} must not reference localStorage`);
  }
});

test('router formatUrl strictly excludes SECRET parameters and round-trips all non-secret state', () => {
  let state = initialModel();
  state = {
    ...state,
    featureUri: 'features/orders.feature',
    scenarioIndex: 1,
    exampleIndex: 1,
    stopAtStep: 2,
    teardownEnabled: true,
    searchQuery: '@vip',
    paramValues: {
      env: 'staging',
      dryRun: true,
      regions: ['EU', 'US'],
      tagsList: ['a', 'b'],
      apiToken: 'super-secret-token-123',
    },
  };

  const url = formatUrl(state, ['apiToken']);
  assert.ok(!url.includes('apiToken'), 'URL must never contain secret parameter name');
  assert.ok(!url.includes('super-secret-token-123'), 'URL must never contain secret parameter value');

  const parsed = parseUrl(url);
  assert.equal(parsed.featureUri, 'features/orders.feature');
  assert.equal(parsed.scenarioIndex, 1);
  assert.equal(parsed.exampleIndex, 1);
  assert.equal(parsed.stopAtStep, 2);
  assert.equal(parsed.teardownEnabled, true);
  assert.equal(parsed.searchQuery, '@vip');
  assert.equal(parsed.paramValues['env'], 'staging');
  assert.equal(parsed.paramValues['dryRun'], true);
  assert.deepEqual(parsed.paramValues['regions'], ['EU', 'US']);
  assert.deepEqual(parsed.paramValues['tagsList'], ['a', 'b']);
  assert.equal(parsed.paramValues['apiToken'], undefined);
});

test('catalog load, search filter, parseErrors, and parameter visibility projection', () => {
  let res = step(initialModel(), { type: 'INIT', route: parseUrl('') });
  assert.deepEqual(
    res.effects.map((e) => e.type),
    ['FETCH_CATALOG', 'FETCH_VERSION']
  );

  res = step(res.state, { type: 'CATALOG_LOADED', data: sampleCatalog() });
  assert.equal(res.state.featureUri, 'features/orders.feature');
  assert.equal(res.state.scenarioIndex, 0);
  assert.equal(res.state.stopAtStep, 3);
  assert.ok(res.effects.some((e) => e.type === 'FETCH_PREVIEW'));

  res = step(res.state, { type: 'PREVIEW_LOADED', data: samplePreview() });
  const vm = viewModel(res.state);
  assert.equal(vm.parseErrors.length, 1);
  assert.equal(vm.visibleParameters.length, 5);
  assert.ok(vm.visibleParameters.every((p) => p.name !== 'hiddenInternal'));
  assert.deepEqual(vm.secretParamNames, ['apiToken']);
  assert.equal(vm.hasValidationErrors, true);

  // Search filter narrows scenarios without mutating catalog
  res = step(res.state, { type: 'SET_SEARCH_QUERY', query: '@vip' });
  const filteredVm = viewModel(res.state);
  assert.equal(filteredVm.totalScenarioCount, 2);
  assert.equal(filteredVm.visibleScenarioCount, 1);
  assert.equal(filteredVm.filteredFeatures[0].scenarios[0].name, 'Checkout with <tier>');
});

test('DataTable cell edit, row add/remove, and DocString edit trigger live preview', () => {
  let res = step(initialModel(), { type: 'CATALOG_LOADED', data: sampleCatalog() });

  // Edit existing DataTable cell
  res = step(res.state, {
    type: 'EDIT_DATATABLE_CELL',
    stepIndex: 2,
    rowIndex: 1,
    colIndex: 1,
    value: '5',
  });
  assert.ok(res.effects.some((e) => e.type === 'FETCH_PREVIEW'));
  assert.deepEqual(res.state.dataTableOverrides['2'], [
    ['sku', 'qty'],
    ['BOOK-1', '5'],
  ]);

  // Add DataTable row
  res = step(res.state, { type: 'ADD_DATATABLE_ROW', stepIndex: 2 });
  assert.ok(res.effects.some((e) => e.type === 'FETCH_PREVIEW'));
  assert.equal(res.state.dataTableOverrides['2'].length, 3);
  assert.deepEqual(res.state.dataTableOverrides['2'][2], ['', '']);

  // Remove header row (index 0) is rejected
  const beforeHeaderRemove = res.state;
  res = step(res.state, { type: 'REMOVE_DATATABLE_ROW', stepIndex: 2, rowIndex: 0 });
  assert.equal(res.state, beforeHeaderRemove);

  // Remove data row 2 succeeds
  res = step(res.state, { type: 'REMOVE_DATATABLE_ROW', stepIndex: 2, rowIndex: 2 });
  assert.equal(res.state.dataTableOverrides['2'].length, 2);

  // DocString edit
  res = step(res.state, {
    type: 'EDIT_DOCSTRING',
    stepIndex: 3,
    value: 'Call on arrival',
  });
  assert.ok(res.effects.some((e) => e.type === 'FETCH_PREVIEW'));
  assert.equal(res.state.docStringOverrides['3'], 'Call on arrival');
  assert.equal(viewModel(res.state).steps[2].docString, 'Call on arrival');
});

test('Scenario Outline example selection and inline column overrides', () => {
  let res = step(initialModel(), { type: 'CATALOG_LOADED', data: sampleCatalog() });
  res = step(res.state, {
    type: 'SELECT_SCENARIO',
    featureUri: 'features/orders.feature',
    scenarioIndex: 1,
  });
  res = step(res.state, { type: 'SELECT_EXAMPLE', exampleIndex: 1 });
  assert.equal(res.state.exampleIndex, 1);

  res = step(res.state, { type: 'SET_EXAMPLE_OVERRIDE', column: 'region', value: 'APAC' });
  assert.equal(res.state.exampleOverrides['region'], 'APAC');
  const cols = viewModel(res.state).exampleColumns;
  const regionCol = cols.find((c) => c.name === 'region');
  assert.equal(regionCol.value, 'APAC');
  assert.equal(regionCol.overridden, true);

  // Resetting back to base value clears override
  res = step(res.state, { type: 'SET_EXAMPLE_OVERRIDE', column: 'region', value: 'US' });
  assert.equal(res.state.exampleOverrides['region'], undefined);
});

test('Profile pre-fill merges values, shows toast, and refreshes preview', () => {
  let res = step(initialModel(), { type: 'CATALOG_LOADED', data: sampleCatalog() });
  res = step(res.state, { type: 'APPLY_PROFILE', profileId: 'staging-eu' });
  assert.equal(res.state.paramValues['env'], 'staging');
  assert.equal(res.state.paramValues['dryRun'], true);
  assert.deepEqual(res.state.paramValues['regions'], ['EU', 'UK']);
  assert.equal(res.state.toast, 'Applied profile: Staging EU');
  assert.ok(res.effects.some((e) => e.type === 'FETCH_PREVIEW'));
  assert.ok(res.effects.some((e) => e.type === 'SYNC_URL'));
});

test('Mid-run SSE failure preserves step statuses, logs, stack trace, and partial Handoff Card artifacts', () => {
  let res = step(initialModel(), { type: 'CATALOG_LOADED', data: sampleCatalog() });
  res = step(res.state, { type: 'PREVIEW_LOADED', data: samplePreview() });
  res = step(res.state, {
    type: 'SET_PARAM_VALUE',
    name: 'apiToken',
    value: 'secret-xyz',
    refreshPreview: false,
  });

  res = step(res.state, { type: 'START_RUN' });
  assert.equal(res.state.run.kind, 'running');
  assert.ok(res.effects.some((e) => e.type === 'START_RUN_SSE'));

  res = step(res.state, {
    type: 'SSE_EVENT',
    eventName: 'run_started',
    payload: { runId: 'run-42' },
  });
  assert.equal(res.state.run.runId, 'run-42');

  res = step(res.state, {
    type: 'SSE_EVENT',
    eventName: 'step_started',
    payload: { index: 1 },
  });
  res = step(res.state, {
    type: 'SSE_EVENT',
    eventName: 'step_finished',
    payload: { index: 1, status: 'PASSED', durationMs: 14, errorMessage: '', stackTrace: '' },
  });
  res = step(res.state, {
    type: 'SSE_EVENT',
    eventName: 'log_line',
    payload: { timestamp: '2026-01-01T00:00:00Z', level: 'INFO', logger: 'orders', message: 'Created order ORD-9' },
  });
  res = step(res.state, {
    type: 'SSE_EVENT',
    eventName: 'step_finished',
    payload: {
      index: 2,
      status: 'FAILED',
      durationMs: 31,
      errorMessage: 'Payment gateway declined',
      stackTrace: 'java.lang.IllegalStateException: declined\n\tat OrdersSteps.pay(OrdersSteps.java:42)',
    },
  });
  res = step(res.state, {
    type: 'SSE_EVENT',
    eventName: 'run_finished',
    payload: {
      runId: 'run-42',
      passed: false,
      errorMessage: 'Payment gateway declined',
      artifacts: [
        { label: 'Order ID', kind: 'VALUE', value: 'ORD-9' },
        { label: 'Order Admin', kind: 'LINK', url: 'https://admin.example/orders/ORD-9' },
      ],
    },
  });

  const vm = viewModel(res.state);
  assert.equal(vm.run.kind, 'failed');
  assert.equal(vm.run.showHandoff, true);
  assert.equal(vm.run.artifacts.length, 2);
  assert.equal(vm.run.artifacts[0].value, 'ORD-9');
  assert.equal(vm.run.artifacts[1].url, 'https://admin.example/orders/ORD-9');
  assert.equal(vm.run.logs.length, 1);
  assert.equal(vm.steps[0].runStatus, 'PASSED');
  assert.equal(vm.steps[1].runStatus, 'FAILED');
  assert.ok(vm.steps[1].stackTrace.includes('OrdersSteps.java:42'));

  // Diagnostic report redacts SECRET parameters
  const diag = buildRedactedClientDiagnostics(res.state);
  assert.equal(diag.paramValues['apiToken'], '[REDACTED]');
  assert.equal(formatVersionBadge({ version: '1.0.0', gitSha: 'abc1234', buildTime: '', javaVersion: '25', os: 'win' }), 'cucumber-explorer 1.0.0 (abc1234)');
});

test('START_RUN submits only parameters resolved in the active slice preview', () => {
  let res = step(initialModel(), { type: 'CATALOG_LOADED', data: sampleCatalog() });
  res = step(res.state, {
    type: 'SET_PARAM_VALUE',
    name: 'staleFromOtherScenario',
    value: 'should-not-be-submitted',
    refreshPreview: false,
  });
  res = step(res.state, { type: 'PREVIEW_LOADED', data: samplePreview() });
  res = step(res.state, { type: 'START_RUN' });

  const startEff = res.effects.find((e) => e.type === 'START_RUN_SSE');
  assert.ok(startEff);
  const submitted = startEff.payload.body.paramValues;
  assert.equal(submitted['env'], 'dev');
  assert.equal(submitted['staleFromOtherScenario'], undefined);
});
