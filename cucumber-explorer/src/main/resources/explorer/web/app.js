/**
 * Entry ES6 module for Cucumber Explorer Web UI.
 * Re-exports formatVersionBadge and boots the Humble Shell runtime in browsers.
 */

import { formatVersionBadge } from './ui/core/viewmodel.js';
import { bootApp } from './ui/shell/app.js';

export { formatVersionBadge };

if (typeof document !== 'undefined') {
  bootApp();
}
