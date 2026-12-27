/**
 * Humble Renderer + container-level event delegation.
 * Every dynamic value is HTML-escaped. Handlers never mutate the DOM directly —
 * they only dispatch typed messages into the MVU loop.
 */

import {
  ArtifactItem,
  BaselineModalState,
  BaselineOutcomeState,
  CatalogParseError,
  CatalogProfile,
  CatalogScenario,
  LogEntry,
  RecentRunEntry,
} from '../core/model.js';
import {
  ExampleColumnVm,
  FilteredFeatureVm,
  ParameterVm,
  RunVm,
  StepVm,
  WorkbenchViewModel,
} from '../core/viewmodel.js';

export const DOM_IDS = {
  errorBanner: 'errorBanner',
  errorBannerText: 'errorBannerText',
  dismissBannerBtn: 'dismissBannerBtn',
  copyUrlBtn: 'copyUrlBtn',
  catalogSearch: 'catalogSearch',
  catalogCount: 'catalogCount',
  parseErrorsBox: 'parseErrorsBox',
  catalogList: 'catalogList',
  scenarioHeader: 'scenarioHeader',
  examplePicker: 'examplePicker',
  stepsList: 'stepsList',
  slicePreview: 'slicePreview',
  profileBar: 'profileBar',
  paramsForm: 'paramsForm',
  teardownToggle: 'teardownToggle',
  baselineBeforeRunWrap: 'baselineBeforeRunWrap',
  baselineBeforeRunToggle: 'baselineBeforeRunToggle',
  baselineResetBtn: 'baselineResetBtn',
  runBtn: 'runBtn',
  cancelBtn: 'cancelBtn',
  baselineOutcomeCard: 'baselineOutcomeCard',
  baselineBanner: 'baselineBanner',
  baselineArtifactsList: 'baselineArtifactsList',
  baselineLogsList: 'baselineLogsList',
  handoffCard: 'handoffCard',
  runBanner: 'runBanner',
  artifactsList: 'artifactsList',
  logsPanel: 'logsPanel',
  logsCount: 'logsCount',
  logsList: 'logsList',
  recentRunsPanel: 'recentRunsPanel',
  recentRunsCount: 'recentRunsCount',
  recentClearBtn: 'recentClearBtn',
  recentRunsList: 'recentRunsList',
  baselineDialog: 'baselineDialog',
  baselineDialogSource: 'baselineDialogSource',
  baselineDialogParams: 'baselineDialogParams',
  baselineCancelBtn: 'baselineCancelBtn',
  baselineConfirmBtn: 'baselineConfirmBtn',
  versionBadge: 'versionBadge',
  copyDiagnosticsBtn: 'copyDiagnosticsBtn',
  toast: 'toast',
};

/**
 * Escapes untrusted text for safe HTML interpolation.
 *
 * @param {*} value
 * @return {string}
 */
export function escapeHtml(value) {
  return String(value === null || value === undefined ? '' : value)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

/**
 * Validates that a link URL uses a safe http(s) or relative scheme.
 *
 * @param {string} rawUrl
 * @return {string}
 */
function sanitizeHref(rawUrl) {
  const trimmed = String(rawUrl || '').trim();
  if (
    trimmed.startsWith('https://') ||
    trimmed.startsWith('http://') ||
    trimmed.startsWith('/') ||
    trimmed.startsWith('./')
  ) {
    return trimmed;
  }
  return '#';
}

/**
 * @param {string} id
 * @return {?Element}
 */
function byId(id) {
  return document.getElementById(id);
}

/**
 * Captures active input focus/selection if inside container, executes updateFn,
 * then restores focus/selection to the matching [data-testid] element.
 *
 * @param {!Element} container
 * @param {function(): void} updateFn
 */
function withFocusPreserved(container, updateFn) {
  const active = document.activeElement;
  let savedTestId = null;
  let selStart = null;
  let selEnd = null;
  if (active && container.contains(active)) {
    savedTestId = active.getAttribute('data-testid');
    if (active instanceof HTMLInputElement || active instanceof HTMLTextAreaElement) {
      try {
        selStart = active.selectionStart;
        selEnd = active.selectionEnd;
      } catch (ignored) {
        // Non-text input types (e.g., checkbox) do not support selectionStart.
      }
    }
  }
  updateFn();
  if (savedTestId) {
    const escaped = savedTestId.replace(/"/g, '\\"');
    const restored = container.querySelector(`[data-testid="${escaped}"]`);
    if (restored instanceof HTMLElement) {
      restored.focus();
      if (
        (restored instanceof HTMLInputElement || restored instanceof HTMLTextAreaElement) &&
        selStart !== null &&
        selEnd !== null
      ) {
        try {
          restored.setSelectionRange(selStart, selEnd);
        } catch (ignored) {
          // Ignore if selection range cannot be applied.
        }
      }
    }
  }
}

/**
 * @param {!Array<!CatalogParseError>} parseErrors
 * @return {string}
 */
function renderParseErrorsHtml(parseErrors) {
  if (parseErrors.length === 0) {
    return '';
  }
  const items = parseErrors
    .map(
      (err) =>
        `<li class="parse-error-item"><code>${escapeHtml(err.uri)}:${err.line}:${err.column}</code> — ${escapeHtml(err.message)}</li>`
    )
    .join('');
  return `<div class="parse-errors-card" role="alert" data-testid="parse-errors">
    <div class="parse-errors-title">Catalog Parse Errors (${parseErrors.length})</div>
    <ul class="parse-errors-list">${items}</ul>
  </div>`;
}

/**
 * @param {!WorkbenchViewModel} vm
 * @return {string}
 */
function renderCatalogHtml(vm) {
  if (vm.catalogStatus === 'loading' || vm.catalogStatus === 'not_asked') {
    return '<div class="empty-state">Loading feature catalog...</div>';
  }
  if (vm.catalogStatus === 'failure') {
    return `<div class="empty-state error-text">Failed to load catalog: ${escapeHtml(vm.catalogError)}</div>`;
  }
  if (vm.filteredFeatures.length === 0) {
    return '<div class="empty-state">No matching scenarios.</div>';
  }

  return vm.filteredFeatures
    .map((/** @type {!FilteredFeatureVm} */ feature) => {
      let currentRule = '';
      const scenariosHtml = feature.scenarios
        .map((/** @type {!CatalogScenario} */ sc) => {
          let ruleHeader = '';
          if (sc.ruleName && sc.ruleName !== currentRule) {
            currentRule = sc.ruleName;
            ruleHeader = `<div class="rule-header" data-testid="rule-header">${escapeHtml(sc.ruleName)}</div>`;
          } else if (!sc.ruleName) {
            currentRule = '';
          }
          const isActive =
            vm.selectedFeature !== null &&
            vm.selectedScenario !== null &&
            feature.uri === vm.selectedFeature.uri &&
            sc.index === vm.selectedScenario.index;
          const tagsHtml = (sc.effectiveTags || [])
            .map((tag) => `<span class="tag">${escapeHtml(tag)}</span>`)
            .join('');
          return `${ruleHeader}
            <button type="button"
              class="scenario-item ${isActive ? 'active' : ''}"
              aria-current="${isActive ? 'true' : 'false'}"
              data-action="select-scenario"
              data-uri="${escapeHtml(feature.uri)}"
              data-idx="${sc.index}"
              data-testid="scenario-item-${escapeHtml(feature.uri)}-${sc.index}">
              <span class="scenario-name">${escapeHtml(sc.name)}</span>
              <span class="tag-row">
                <span class="tag tag-neutral">${sc.steps.length} steps</span>
                ${tagsHtml}
              </span>
            </button>`;
        })
        .join('');

      return `<div class="feature-group" data-testid="feature-group">
        <div class="feature-title">${escapeHtml(feature.name)}</div>
        ${scenariosHtml}
      </div>`;
    })
    .join('');
}

/**
 * @param {!WorkbenchViewModel} vm
 * @return {string}
 */
function renderScenarioHeaderHtml(vm) {
  if (!vm.selectedFeature || !vm.selectedScenario) {
    return '<div class="empty-state">Select a scenario from the catalog.</div>';
  }
  const f = vm.selectedFeature;
  const sc = vm.selectedScenario;
  const tagsHtml = (sc.effectiveTags || [])
    .map((tag) => `<span class="tag">${escapeHtml(tag)}</span>`)
    .join('');
  const ruleBadge = sc.ruleName
    ? `<span class="rule-pill" data-testid="scenario-rule">Rule: ${escapeHtml(sc.ruleName)}</span>`
    : '';
  return `<div class="scenario-header-inner">
    <div class="scenario-uri">${escapeHtml(f.uri)}</div>
    <h1 class="scenario-title" data-testid="scenario-title">${escapeHtml(sc.name)}</h1>
    <div class="tag-row">${ruleBadge}${tagsHtml}</div>
  </div>`;
}

/**
 * @param {!WorkbenchViewModel} vm
 * @return {string}
 */
function renderExamplePickerHtml(vm) {
  if (vm.exampleRows.length === 0) {
    return '';
  }
  const optionsHtml = vm.exampleRows
    .map((row) => {
      const summary = Object.entries(row.values || {})
        .map(([k, v]) => `${k}=${v}`)
        .join(', ');
      const selected = row.index === vm.selectedExampleIndex ? 'selected' : '';
      return `<option value="${row.index}" ${selected}>Row ${row.index + 1}: ${escapeHtml(summary)}</option>`;
    })
    .join('');

  const overridesHtml = vm.exampleColumns
    .map(
      (/** @type {!ExampleColumnVm} */ col) => `
      <label class="example-col-field">
        <span class="example-col-label">${escapeHtml(col.name)}${col.overridden ? ' <span class="override-dot" title="Overridden">*</span>' : ''}</span>
        <input type="text"
          class="text-input ${col.overridden ? 'input-overridden' : ''}"
          value="${escapeHtml(col.value)}"
          data-action="edit-example-col"
          data-col="${escapeHtml(col.name)}"
          data-testid="example-override-${escapeHtml(col.name)}" />
      </label>`
    )
    .join('');

  return `<div class="card" data-testid="example-picker-card">
    <h2 class="card-heading">Scenario Outline Examples</h2>
    <label class="sr-only" for="exampleSelect">Select Examples Row</label>
    <select id="exampleSelect" class="select-input" data-action="select-example" data-testid="example-select">
      ${optionsHtml}
    </select>
    <div class="example-overrides-grid">${overridesHtml}</div>
  </div>`;
}

/**
 * @param {!StepVm} step
 * @return {string}
 */
function renderStepDataTableHtml(step) {
  if (!step.hasDataTable) {
    return '';
  }
  const headerRow = step.dataTable[0] || [];
  const bodyRows = step.dataTable.slice(1);
  const thHtml = headerRow.map((cell) => `<th>${escapeHtml(cell)}</th>`).join('');
  const bodyHtml = bodyRows
    .map((row, bIdx) => {
      const rowIndex = bIdx + 1;
      const cellsHtml = row
        .map(
          (cell, colIndex) => `
          <td>
            <input type="text"
              class="table-cell-input"
              aria-label="Step ${step.index} row ${rowIndex} column ${colIndex + 1}"
              value="${escapeHtml(cell)}"
              data-action="edit-dt-cell"
              data-step="${step.index}"
              data-row="${rowIndex}"
              data-col="${colIndex}"
              data-testid="dt-cell-${step.index}-${rowIndex}-${colIndex}" />
          </td>`
        )
        .join('');
      return `<tr>
        ${cellsHtml}
        <td class="table-action-cell">
          <button type="button"
            class="btn btn-icon"
            title="Remove row"
            aria-label="Remove row ${rowIndex} from step ${step.index}"
            data-action="remove-dt-row"
            data-step="${step.index}"
            data-row="${rowIndex}"
            data-testid="dt-remove-row-${step.index}-${rowIndex}">&times;</button>
        </td>
      </tr>`;
    })
    .join('');

  return `<div class="datatable-editor" data-testid="datatable-editor-${step.index}">
    <table class="data-table">
      <thead><tr>${thHtml}<th class="table-action-col"><span class="sr-only">Actions</span></th></tr></thead>
      <tbody>${bodyHtml}</tbody>
    </table>
    <button type="button"
      class="btn btn-subtle"
      data-action="add-dt-row"
      data-step="${step.index}"
      data-testid="dt-add-row-${step.index}">+ Add Row</button>
  </div>`;
}

/**
 * @param {!StepVm} step
 * @return {string}
 */
function renderStepDocStringHtml(step) {
  if (!step.hasDocString) {
    return '';
  }
  return `<div class="docstring-editor">
    <label class="sr-only" for="docstring-${step.index}">Step ${step.index} DocString</label>
    <textarea id="docstring-${step.index}"
      class="docstring-textarea"
      rows="4"
      data-action="edit-docstring"
      data-step="${step.index}"
      data-testid="docstring-${step.index}">${escapeHtml(step.docString)}</textarea>
  </div>`;
}

/**
 * @param {!WorkbenchViewModel} vm
 * @return {string}
 */
function renderStepsHtml(vm) {
  if (vm.steps.length === 0) {
    return '<div class="empty-state">No steps in selected scenario.</div>';
  }
  return vm.steps
    .map((/** @type {!StepVm} */ st) => {
      const statusClass = st.runStatus ? `status-${st.runStatus}` : '';
      let meta = '';
      if (st.runStatus === 'RUNNING') {
        meta = 'running...';
      } else if (st.runStatus) {
        meta = `${st.runStatus} (${st.durationMs}ms)`;
      } else if (st.isStopBoundary) {
        meta = 'STOP HERE';
      }

      const errorHtml = st.errorMessage
        ? `<div class="step-error-box" data-testid="step-error-${st.index}">
            <div class="field-error">${escapeHtml(st.errorMessage)}</div>
            ${
              st.stackTrace
                ? `<details class="stacktrace-details" data-testid="step-stacktrace-${st.index}">
                    <summary>Stack trace</summary>
                    <pre class="stacktrace-pre">${escapeHtml(st.stackTrace)}</pre>
                  </details>`
                : ''
            }
          </div>`
        : '';

      return `<div class="step-row ${st.included ? 'included' : 'excluded'} ${st.isStopBoundary ? 'stop-boundary' : ''} ${statusClass}"
        data-step="${st.index}"
        data-testid="step-row-${st.index}">
        <button type="button"
          class="step-num"
          title="Stop slice at step ${st.index}"
          aria-label="Set stop boundary at step ${st.index}"
          aria-pressed="${st.isStopBoundary ? 'true' : 'false'}"
          data-action="set-stop-step"
          data-step="${st.index}"
          data-testid="step-stop-btn-${st.index}">${st.index}</button>
        <div class="step-body">
          <div class="step-line" data-action="set-stop-step" data-step="${st.index}">
            ${st.background ? '<span class="step-bg-badge" data-testid="bg-badge">BG</span>' : ''}
            <span class="step-kw">${escapeHtml(st.keyword)}</span>
            <span class="step-text">${escapeHtml(st.text)}</span>
          </div>
          ${renderStepDataTableHtml(st)}
          ${renderStepDocStringHtml(st)}
          ${errorHtml}
        </div>
        <span class="step-meta" data-testid="step-meta-${st.index}">${escapeHtml(meta)}</span>
      </div>`;
    })
    .join('');
}

/**
 * @param {!Array<!CatalogProfile>} profiles
 * @return {string}
 */
function renderProfilesHtml(profiles) {
  if (profiles.length === 0) {
    return '<div class="muted-note">No profiles configured.</div>';
  }
  return profiles
    .map(
      (pr) =>
        `<button type="button"
          class="btn"
          title="${escapeHtml(pr.description)}"
          data-action="apply-profile"
          data-profile="${escapeHtml(pr.id)}"
          data-testid="profile-btn-${escapeHtml(pr.id)}">${escapeHtml(pr.name)}</button>`
    )
    .join('');
}

/**
 * @param {!ParameterVm} param
 * @return {string}
 */
function renderParamControlHtml(param) {
  const invalidClass = param.error ? 'invalid' : '';
  const inputId = `param-input-${param.name}`;
  const testId = `param-input-${param.name}`;

  if (param.type === 'SINGLE_SELECT') {
    const strVal = String(param.value || '');
    const optionsHtml = param.options
      .map(
        (opt) =>
          `<option value="${escapeHtml(opt)}" ${opt === strVal ? 'selected' : ''}>${escapeHtml(opt)}</option>`
      )
      .join('');
    return `<select id="${escapeHtml(inputId)}"
      class="select-input ${invalidClass}"
      data-action="param-select"
      data-param="${escapeHtml(param.name)}"
      data-testid="${escapeHtml(testId)}">${optionsHtml}</select>`;
  }

  if (param.type === 'MULTI_SELECT') {
    const selected = Array.isArray(param.value) ? param.value : [];
    const pills = param.options
      .map(
        (opt) => `
        <label class="checkbox-pill">
          <input type="checkbox"
            value="${escapeHtml(opt)}"
            ${selected.includes(opt) ? 'checked' : ''}
            data-action="param-multi"
            data-param="${escapeHtml(param.name)}"
            data-testid="param-multi-${escapeHtml(param.name)}-${escapeHtml(opt)}" />
          <span>${escapeHtml(opt)}</span>
        </label>`
      )
      .join('');
    return `<div class="checkbox-group" role="group" aria-labelledby="param-label-${escapeHtml(param.name)}" data-testid="${escapeHtml(testId)}">${pills}</div>`;
  }

  if (param.type === 'BOOLEAN') {
    const checked = Boolean(param.value);
    return `<label class="checkbox-pill">
      <input id="${escapeHtml(inputId)}"
        type="checkbox"
        ${checked ? 'checked' : ''}
        data-action="param-bool"
        data-param="${escapeHtml(param.name)}"
        data-testid="${escapeHtml(testId)}" />
      <span>${checked ? 'Enabled' : 'Disabled'}</span>
    </label>`;
  }

  if (param.type === 'STRING_LIST') {
    const listText = Array.isArray(param.value) ? param.value.join(', ') : String(param.value || '');
    return `<input id="${escapeHtml(inputId)}"
      type="text"
      class="text-input ${invalidClass}"
      value="${escapeHtml(listText)}"
      placeholder="Comma-separated values"
      data-action="param-list"
      data-param="${escapeHtml(param.name)}"
      data-testid="${escapeHtml(testId)}" />`;
  }

  const inputType = param.type === 'SECRET' ? 'password' : 'text';
  const placeholder = param.required ? 'Required...' : 'Optional';
  return `<input id="${escapeHtml(inputId)}"
    type="${inputType}"
    class="text-input ${invalidClass}"
    value="${escapeHtml(param.value)}"
    placeholder="${placeholder}"
    autocomplete="off"
    data-action="param-text"
    data-param="${escapeHtml(param.name)}"
    data-testid="${escapeHtml(testId)}" />`;
}

/**
 * @param {!WorkbenchViewModel} vm
 * @return {string}
 */
function renderParamsFormHtml(vm) {
  if (vm.previewStatus === 'failure') {
    return `<div class="field-error">Preview error: ${escapeHtml(vm.previewError)}</div>`;
  }
  if (vm.visibleParameters.length === 0) {
    return '<div class="muted-note">No run parameters required for this slice.</div>';
  }
  return vm.visibleParameters
    .map((/** @type {!ParameterVm} */ param) => {
      const badgeHtml = param.sourceTag
        ? `<span class="src-badge ${escapeHtml(param.sourceKind)}">${escapeHtml(param.sourceTag)}</span>`
        : '';
      const descHtml = param.description
        ? `<div class="param-desc">${escapeHtml(param.description)}</div>`
        : '';
      const errHtml = param.error
        ? `<div class="field-error" data-testid="param-error-${escapeHtml(param.name)}">${escapeHtml(param.error)}</div>`
        : '';
      const labelHtml =
        param.type === 'MULTI_SELECT'
          ? `<span class="param-label" id="param-label-${escapeHtml(param.name)}">
            ${escapeHtml(param.label)}${param.required ? '<span class="req-star" aria-label="required">*</span>' : ''}
          </span>`
          : `<label class="param-label" for="param-input-${escapeHtml(param.name)}">
            ${escapeHtml(param.label)}${param.required ? '<span class="req-star" aria-label="required">*</span>' : ''}
          </label>`;
      return `<div class="param-field" data-testid="param-field-${escapeHtml(param.name)}">
        <div class="param-header">
          ${labelHtml}
          ${badgeHtml}
        </div>
        ${descHtml}
        ${renderParamControlHtml(param)}
        ${errHtml}
      </div>`;
    })
    .join('');
}

/**
 * @param {!Array<!ArtifactItem>} artifacts
 * @return {string}
 */
function renderArtifactsHtml(artifacts) {
  if (artifacts.length === 0) {
    return '<div class="muted-note" data-testid="no-artifacts">No artifacts recorded yet.</div>';
  }
  return artifacts
    .map((art, idx) => {
      if (art.kind === 'LINK') {
        const href = sanitizeHref(art.url);
        return `<div class="artifact-row" data-testid="artifact-row-${idx}">
          <span class="artifact-label">${escapeHtml(art.label)}</span>
          <a class="artifact-link"
            href="${escapeHtml(href)}"
            target="_blank"
            rel="noopener noreferrer"
            data-testid="artifact-link-${idx}">${escapeHtml(art.url)} &#x2197;</a>
        </div>`;
      }
      return `<div class="artifact-row" data-testid="artifact-row-${idx}">
        <span class="artifact-label">${escapeHtml(art.label)}</span>
        <span class="artifact-val-wrap">
          <span class="artifact-val" data-testid="artifact-val-${idx}">${escapeHtml(art.value)}</span>
          <button type="button"
            class="btn btn-subtle"
            data-action="copy-text"
            data-copy-text="${escapeHtml(art.value)}"
            data-copy-label="${escapeHtml(art.label)}"
            data-testid="artifact-copy-${idx}">Copy</button>
        </span>
      </div>`;
    })
    .join('');
}

/**
 * @param {!Array<!LogEntry>} logs
 * @return {string}
 */
function renderLogsHtml(logs) {
  if (logs.length === 0) {
    return '<div class="muted-note">No log lines recorded.</div>';
  }
  return logs
    .map(
      (entry) =>
        `<div class="log-line log-level-${escapeHtml(entry.level)}">
          <span class="log-level">${escapeHtml(entry.level)}</span>
          ${entry.logger ? `<span class="log-logger">${escapeHtml(entry.logger)}</span>` : ''}
          <span class="log-msg">${escapeHtml(entry.message)}</span>
        </div>`
    )
    .join('');
}

/**
 * Renders the full ViewModel deterministically into the DOM.
 *
 * @param {!WorkbenchViewModel} vm
 */
export function renderApp(vm) {
  const banner = byId(DOM_IDS.errorBanner);
  const bannerText = byId(DOM_IDS.errorBannerText);
  if (banner && bannerText) {
    if (vm.activeBannerError) {
      banner.removeAttribute('hidden');
      bannerText.textContent = vm.activeBannerError;
    } else {
      banner.setAttribute('hidden', '');
      bannerText.textContent = '';
    }
  }

  const searchInput = byId(DOM_IDS.catalogSearch);
  if (searchInput instanceof HTMLInputElement && searchInput.value !== vm.searchQuery) {
    searchInput.value = vm.searchQuery;
  }

  const countEl = byId(DOM_IDS.catalogCount);
  if (countEl) {
    countEl.textContent =
      vm.totalScenarioCount > 0
        ? `${vm.visibleScenarioCount} / ${vm.totalScenarioCount}`
        : '';
  }

  const parseErrorsBox = byId(DOM_IDS.parseErrorsBox);
  if (parseErrorsBox) {
    parseErrorsBox.innerHTML = renderParseErrorsHtml(vm.parseErrors);
  }

  const catalogList = byId(DOM_IDS.catalogList);
  if (catalogList) {
    withFocusPreserved(catalogList, () => {
      catalogList.innerHTML = renderCatalogHtml(vm);
    });
  }

  const scenarioHeader = byId(DOM_IDS.scenarioHeader);
  if (scenarioHeader) {
    scenarioHeader.innerHTML = renderScenarioHeaderHtml(vm);
  }

  const examplePicker = byId(DOM_IDS.examplePicker);
  if (examplePicker) {
    withFocusPreserved(examplePicker, () => {
      examplePicker.innerHTML = renderExamplePickerHtml(vm);
    });
  }

  const stepsList = byId(DOM_IDS.stepsList);
  if (stepsList) {
    withFocusPreserved(stepsList, () => {
      stepsList.innerHTML = renderStepsHtml(vm);
    });
  }

  const slicePreview = byId(DOM_IDS.slicePreview);
  if (slicePreview) {
    slicePreview.textContent = vm.sliceGherkinText;
  }

  const profileBar = byId(DOM_IDS.profileBar);
  if (profileBar) {
    withFocusPreserved(profileBar, () => {
      profileBar.innerHTML = renderProfilesHtml(vm.profiles);
    });
  }

  const paramsForm = byId(DOM_IDS.paramsForm);
  if (paramsForm) {
    withFocusPreserved(paramsForm, () => {
      paramsForm.innerHTML = renderParamsFormHtml(vm);
    });
  }

  const teardownToggle = byId(DOM_IDS.teardownToggle);
  if (teardownToggle instanceof HTMLInputElement) {
    teardownToggle.checked = vm.teardownEnabled;
  }

  const baselineBeforeRunWrap = byId(DOM_IDS.baselineBeforeRunWrap);
  const baselineBeforeRunToggle = byId(DOM_IDS.baselineBeforeRunToggle);
  if (baselineBeforeRunWrap && baselineBeforeRunToggle instanceof HTMLInputElement) {
    if (vm.baselineSupported) {
      baselineBeforeRunWrap.removeAttribute('hidden');
      baselineBeforeRunToggle.checked = vm.resetToBaselineBeforeRun;
    } else {
      baselineBeforeRunWrap.setAttribute('hidden', '');
      baselineBeforeRunToggle.checked = false;
    }
  }

  const runBtn = byId(DOM_IDS.runBtn);
  if (runBtn instanceof HTMLButtonElement) {
    runBtn.textContent = vm.run.isRunning
      ? 'Running...'
      : `Run Slice (1..${vm.effectiveStopAtStep})`;
    runBtn.disabled = !vm.run.canRun;
  }

  const cancelBtn = byId(DOM_IDS.cancelBtn);
  if (cancelBtn instanceof HTMLButtonElement) {
    if (vm.run.isRunning) {
      cancelBtn.removeAttribute('hidden');
      cancelBtn.disabled = !vm.run.canCancel;
    } else {
      cancelBtn.setAttribute('hidden', '');
    }
  }

  const baselineResetBtn = byId(DOM_IDS.baselineResetBtn);
  if (baselineResetBtn instanceof HTMLButtonElement) {
    if (vm.baselineSupported) {
      baselineResetBtn.removeAttribute('hidden');
      baselineResetBtn.disabled = !vm.canResetBaseline;
      baselineResetBtn.textContent =
        vm.baselineOutcome.kind === 'running' ? 'Resetting...' : 'Reset to Baseline';
    } else {
      baselineResetBtn.setAttribute('hidden', '');
    }
  }

  renderBaselineOutcome(vm.baselineOutcome);
  renderRunOutputs(vm.run);
  renderRecentRuns(vm.recentRuns, vm.baselineSupported, vm.canResetBaseline);
  renderBaselineDialog(vm.baselineModal);

  const versionBadge = byId(DOM_IDS.versionBadge);
  if (versionBadge) {
    versionBadge.textContent = vm.versionBadgeText;
    versionBadge.setAttribute('title', vm.versionTitle);
  }

  const toastEl = byId(DOM_IDS.toast);
  if (toastEl) {
    if (vm.toast) {
      toastEl.textContent = vm.toast;
      toastEl.classList.add('show');
    } else {
      toastEl.classList.remove('show');
    }
  }
}

/**
 * @param {!BaselineOutcomeState} outcome
 */
function renderBaselineOutcome(outcome) {
  const card = byId(DOM_IDS.baselineOutcomeCard);
  const banner = byId(DOM_IDS.baselineBanner);
  const artifactsEl = byId(DOM_IDS.baselineArtifactsList);
  const logsEl = byId(DOM_IDS.baselineLogsList);
  if (!card || !banner || !artifactsEl || !logsEl) {
    return;
  }
  if (outcome.kind === 'idle') {
    card.setAttribute('hidden', '');
    return;
  }
  card.removeAttribute('hidden');
  let tone = 'running';
  let text = 'Converging to Baseline...';
  if (outcome.kind === 'succeeded') {
    tone = 'passed';
    text = 'Baseline Reset SUCCEEDED';
  } else if (outcome.kind === 'failed') {
    tone = 'failed';
    text = outcome.error ? `Baseline Reset FAILED — ${outcome.error}` : 'Baseline Reset FAILED';
  }
  banner.innerHTML = `<div class="run-banner tone-${escapeHtml(tone)}">${escapeHtml(text)}</div>`;
  artifactsEl.innerHTML = outcome.artifacts.length > 0 ? renderArtifactsHtml(outcome.artifacts) : '';
  if (outcome.logs.length > 0) {
    logsEl.removeAttribute('hidden');
    logsEl.innerHTML = renderLogsHtml(outcome.logs);
  } else {
    logsEl.setAttribute('hidden', '');
    logsEl.innerHTML = '';
  }
}

/**
 * @param {!Array<!RecentRunEntry>} entries
 * @param {boolean} baselineSupported
 * @param {boolean} canResetBaseline
 */
function renderRecentRuns(entries, baselineSupported, canResetBaseline) {
  const countEl = byId(DOM_IDS.recentRunsCount);
  const clearBtn = byId(DOM_IDS.recentClearBtn);
  const listEl = byId(DOM_IDS.recentRunsList);
  if (!countEl || !clearBtn || !listEl) {
    return;
  }
  countEl.textContent = String(entries.length);
  if (entries.length > 0) {
    clearBtn.removeAttribute('hidden');
  } else {
    clearBtn.setAttribute('hidden', '');
  }
  if (entries.length === 0) {
    listEl.innerHTML = '<div class="muted-note">No recent runs in this browser yet.</div>';
    return;
  }
  listEl.innerHTML = entries
    .map((entry) => {
      const linksHtml = (entry.artifacts || [])
        .filter((art) => art.kind === 'LINK' && art.url)
        .map(
          (art) =>
            `<a class="artifact-link" href="${escapeHtml(sanitizeHref(art.url))}" target="_blank" rel="noopener noreferrer">${escapeHtml(art.label || art.url)} &#x2197;</a>`
        )
        .join('');
      const baselineBtnHtml = baselineSupported
        ? `<button type="button"
            class="btn btn-subtle btn-danger"
            ${canResetBaseline ? '' : 'disabled'}
            data-action="recent-baseline"
            data-run-id="${escapeHtml(entry.id)}"
            data-testid="recent-baseline-btn">Reset Baseline</button>`
        : '';
      return `<div class="recent-run-item" data-testid="recent-run-item">
        <div class="recent-run-header">
          <span class="recent-run-title">${escapeHtml(entry.scenarioName)}</span>
          <span class="recent-run-status status-${escapeHtml(entry.status)}">${escapeHtml(entry.status)}</span>
        </div>
        <div class="recent-run-meta">Slice 1..${entry.stopAtStep}${entry.timestamp ? ` · ${escapeHtml(entry.timestamp)}` : ''}</div>
        ${linksHtml ? `<div class="recent-run-links">${linksHtml}</div>` : ''}
        <div class="recent-run-actions">
          <button type="button"
            class="btn btn-subtle"
            data-action="recent-load"
            data-run-id="${escapeHtml(entry.id)}"
            data-testid="recent-load-btn">Load</button>
          ${baselineBtnHtml}
        </div>
      </div>`;
    })
    .join('');
}

/**
 * @param {?BaselineModalState} modal
 */
function renderBaselineDialog(modal) {
  const dialog = byId(DOM_IDS.baselineDialog);
  const sourceEl = byId(DOM_IDS.baselineDialogSource);
  const paramsEl = byId(DOM_IDS.baselineDialogParams);
  if (!(dialog instanceof HTMLDialogElement) || !sourceEl || !paramsEl) {
    return;
  }
  if (!modal) {
    if (dialog.open) {
      dialog.close();
    }
    return;
  }
  sourceEl.textContent = `Parameters from: ${modal.sourceLabel}`;
  if (modal.displayEntries.length === 0) {
    paramsEl.innerHTML = '<div class="muted-note">No non-secret parameters set.</div>';
  } else {
    paramsEl.innerHTML = modal.displayEntries
      .map(
        (entry) => `<div class="dialog-param-row">
          <span class="dialog-param-key">${escapeHtml(entry.key)}</span>
          <span class="dialog-param-val">${escapeHtml(entry.value)}</span>
        </div>`
      )
      .join('');
  }
  if (!dialog.open) {
    dialog.showModal();
  }
}

/**
 * @param {!RunVm} run
 */
function renderRunOutputs(run) {
  const handoffCard = byId(DOM_IDS.handoffCard);
  const runBanner = byId(DOM_IDS.runBanner);
  const artifactsList = byId(DOM_IDS.artifactsList);
  const logsPanel = byId(DOM_IDS.logsPanel);
  const logsCount = byId(DOM_IDS.logsCount);
  const logsList = byId(DOM_IDS.logsList);

  if (handoffCard && runBanner && artifactsList) {
    if (!run.showHandoff) {
      handoffCard.setAttribute('hidden', '');
    } else {
      handoffCard.removeAttribute('hidden');
      runBanner.innerHTML = `<div class="run-banner tone-${escapeHtml(run.bannerTone)}" data-testid="run-banner">${escapeHtml(run.bannerText)}</div>`;
      artifactsList.innerHTML = renderArtifactsHtml(run.artifacts);
    }
  }

  if (logsPanel && logsCount && logsList) {
    if (!run.showHandoff) {
      logsPanel.setAttribute('hidden', '');
    } else {
      logsPanel.removeAttribute('hidden');
      logsCount.textContent = String(run.logs.length);
      logsList.innerHTML = renderLogsHtml(run.logs);
    }
  }
}

/**
 * Binds container-level event delegation. Handlers only dispatch messages.
 *
 * @param {function(!Object<string, *>): void} dispatch
 */
export function bindEvents(dispatch) {
  document.addEventListener('click', (event) => {
    if (!(event.target instanceof Element)) {
      return;
    }
    const target = event.target.closest('[data-action], button[id]');
    if (!target) {
      return;
    }
    const id = target.id;
    if (id === DOM_IDS.copyUrlBtn) {
      dispatch({ type: 'COPY_SHARE_URL' });
      return;
    }
    if (id === DOM_IDS.runBtn) {
      dispatch({ type: 'START_RUN' });
      return;
    }
    if (id === DOM_IDS.cancelBtn) {
      dispatch({ type: 'CANCEL_RUN' });
      return;
    }
    if (id === DOM_IDS.baselineResetBtn) {
      dispatch({ type: 'OPEN_BASELINE_MODAL' });
      return;
    }
    if (id === DOM_IDS.baselineCancelBtn) {
      dispatch({ type: 'CLOSE_BASELINE_MODAL' });
      return;
    }
    if (id === DOM_IDS.baselineConfirmBtn) {
      dispatch({ type: 'CONFIRM_BASELINE' });
      return;
    }
    if (id === DOM_IDS.recentClearBtn) {
      dispatch({ type: 'CLEAR_RECENT_RUNS' });
      return;
    }
    if (id === DOM_IDS.copyDiagnosticsBtn) {
      dispatch({ type: 'COPY_DIAGNOSTICS' });
      return;
    }
    if (id === DOM_IDS.dismissBannerBtn) {
      dispatch({ type: 'DISMISS_BANNER' });
      return;
    }

    const action = target.getAttribute('data-action');
    if (action === 'select-scenario') {
      dispatch({
        type: 'SELECT_SCENARIO',
        featureUri: target.getAttribute('data-uri') || '',
        scenarioIndex: parseInt(target.getAttribute('data-idx') || '0', 10) || 0,
      });
    } else if (action === 'set-stop-step') {
      dispatch({
        type: 'SET_STOP_STEP',
        stepIndex: parseInt(target.getAttribute('data-step') || '1', 10) || 1,
      });
    } else if (action === 'add-dt-row') {
      dispatch({
        type: 'ADD_DATATABLE_ROW',
        stepIndex: parseInt(target.getAttribute('data-step') || '0', 10) || 0,
      });
    } else if (action === 'remove-dt-row') {
      dispatch({
        type: 'REMOVE_DATATABLE_ROW',
        stepIndex: parseInt(target.getAttribute('data-step') || '0', 10) || 0,
        rowIndex: parseInt(target.getAttribute('data-row') || '0', 10) || 0,
      });
    } else if (action === 'apply-profile') {
      dispatch({
        type: 'APPLY_PROFILE',
        profileId: target.getAttribute('data-profile') || '',
      });
    } else if (action === 'copy-text') {
      dispatch({
        type: 'COPY_TEXT',
        text: target.getAttribute('data-copy-text') || '',
        label: target.getAttribute('data-copy-label') || 'Value',
      });
    } else if (action === 'recent-load') {
      dispatch({
        type: 'LOAD_RECENT_RUN',
        id: target.getAttribute('data-run-id') || '',
      });
    } else if (action === 'recent-baseline') {
      dispatch({
        type: 'BASELINE_RECENT_RUN',
        id: target.getAttribute('data-run-id') || '',
      });
    }
  });

  const dialog = byId(DOM_IDS.baselineDialog);
  if (dialog instanceof HTMLDialogElement) {
    dialog.addEventListener('cancel', (event) => {
      event.preventDefault();
      dispatch({ type: 'CLOSE_BASELINE_MODAL' });
    });
  }

  document.addEventListener('change', (event) => {
    const target = event.target;
    if (!(target instanceof HTMLElement)) {
      return;
    }
    if (target.id === DOM_IDS.teardownToggle && target instanceof HTMLInputElement) {
      dispatch({ type: 'SET_TEARDOWN', enabled: target.checked });
      return;
    }
    if (target.id === DOM_IDS.baselineBeforeRunToggle && target instanceof HTMLInputElement) {
      dispatch({ type: 'SET_RESET_BASELINE_BEFORE_RUN', enabled: target.checked });
      return;
    }
    const action = target.getAttribute('data-action');
    if (action === 'select-example' && target instanceof HTMLSelectElement) {
      dispatch({
        type: 'SELECT_EXAMPLE',
        exampleIndex: parseInt(target.value, 10) || 0,
      });
    } else if (action === 'param-select' && target instanceof HTMLSelectElement) {
      dispatch({
        type: 'SET_PARAM_VALUE',
        name: target.getAttribute('data-param') || '',
        value: target.value,
        refreshPreview: true,
      });
    } else if (action === 'param-bool' && target instanceof HTMLInputElement) {
      dispatch({
        type: 'SET_PARAM_VALUE',
        name: target.getAttribute('data-param') || '',
        value: target.checked,
        refreshPreview: true,
      });
    } else if (action === 'param-multi' && target instanceof HTMLInputElement) {
      dispatch({
        type: 'TOGGLE_MULTI_PARAM',
        name: target.getAttribute('data-param') || '',
        option: target.value,
        checked: target.checked,
      });
    } else if (action === 'param-text' && target instanceof HTMLInputElement) {
      dispatch({
        type: 'SET_PARAM_VALUE',
        name: target.getAttribute('data-param') || '',
        value: target.value,
        refreshPreview: true,
      });
    } else if (action === 'param-list' && target instanceof HTMLInputElement) {
      const items = target.value
        .split(',')
        .map((s) => s.trim())
        .filter((s) => s.length > 0);
      dispatch({
        type: 'SET_PARAM_VALUE',
        name: target.getAttribute('data-param') || '',
        value: items,
        refreshPreview: true,
      });
    }
  });

  document.addEventListener('input', (event) => {
    const target = event.target;
    if (!(target instanceof HTMLElement)) {
      return;
    }
    if (target.id === DOM_IDS.catalogSearch && target instanceof HTMLInputElement) {
      dispatch({ type: 'SET_SEARCH_QUERY', query: target.value });
      return;
    }
    const action = target.getAttribute('data-action');
    if (action === 'edit-example-col' && target instanceof HTMLInputElement) {
      dispatch({
        type: 'SET_EXAMPLE_OVERRIDE',
        column: target.getAttribute('data-col') || '',
        value: target.value,
      });
    } else if (action === 'edit-dt-cell' && target instanceof HTMLInputElement) {
      dispatch({
        type: 'EDIT_DATATABLE_CELL',
        stepIndex: parseInt(target.getAttribute('data-step') || '0', 10) || 0,
        rowIndex: parseInt(target.getAttribute('data-row') || '0', 10) || 0,
        colIndex: parseInt(target.getAttribute('data-col') || '0', 10) || 0,
        value: target.value,
      });
    } else if (action === 'edit-docstring' && target instanceof HTMLTextAreaElement) {
      dispatch({
        type: 'EDIT_DOCSTRING',
        stepIndex: parseInt(target.getAttribute('data-step') || '0', 10) || 0,
        value: target.value,
      });
    } else if (action === 'param-text' && target instanceof HTMLInputElement) {
      dispatch({
        type: 'SET_PARAM_VALUE',
        name: target.getAttribute('data-param') || '',
        value: target.value,
        refreshPreview: false,
      });
    } else if (action === 'param-list' && target instanceof HTMLInputElement) {
      const items = target.value
        .split(',')
        .map((s) => s.trim())
        .filter((s) => s.length > 0);
      dispatch({
        type: 'SET_PARAM_VALUE',
        name: target.getAttribute('data-param') || '',
        value: items,
        refreshPreview: false,
      });
    }
  });
}
