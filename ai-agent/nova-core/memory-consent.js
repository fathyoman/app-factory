/* The app, not a model provider, decides whether private memory may leave the phone. */
(function (root) {
  'use strict';

  function allowsPromptMemory(offlineMode, explicitCloudConsent) {
    return offlineMode === true || explicitCloudConsent === true;
  }

  /* The same decision, asked at the moment a request leaves for a provider instead of where the
     context was built. A request that carries nothing remembered needs no consent. One that carries
     memory, a saved profile or a summary needs the owner's explicit cloud consent, and offline mode
     is never permission for a cloud request. */
  function allowsCloudSend(offlineMode, explicitCloudConsent, carriesMemory) {
    if (carriesMemory !== true) { return true; }
    if (offlineMode === true) { return false; }
    return explicitCloudConsent === true;
  }

  root.NovaMemoryConsent = Object.freeze({ allowsPromptMemory: allowsPromptMemory, allowsCloudSend: allowsCloudSend });
})(typeof globalThis !== 'undefined' ? globalThis : this);
