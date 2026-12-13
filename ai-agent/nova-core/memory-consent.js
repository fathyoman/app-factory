/* The app, not a model provider, decides whether private memory may leave the phone. */
(function (root) {
  'use strict';

  function allowsPromptMemory(offlineMode, explicitCloudConsent) {
    return offlineMode === true || explicitCloudConsent === true;
  }

  root.NovaMemoryConsent = Object.freeze({ allowsPromptMemory: allowsPromptMemory });
})(typeof globalThis !== 'undefined' ? globalThis : this);

