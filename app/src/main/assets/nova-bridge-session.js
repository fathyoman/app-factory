/* Installed by native at document start. The capability stays in closures, not on window. */
(function () {
  'use strict';
  if (window !== window.top || location.protocol !== 'file:' || location.host !== '' ||
      (location.pathname !== '/android_asset/www/index.html' && location.pathname !== '/android_asset/www/app.html')) return;

  const session = '__NOVA_SESSION_CAPABILITY__';
  function methods(native, names) {
    const facade = {};
    for (const name of names.split(' ')) {
      if (typeof native[name] === 'function') facade[name] = native[name].bind(native, session);
    }
    return facade;
  }
  function expose(name, names) {
    const native = window['__' + name + 'Native'];
    if (!native) return false;
    const facade = methods(native, names);
    window[name] = facade;
    return window[name] === facade && Object.keys(facade).length === names.split(' ').length;
  }
  const tgReady = expose('NovaTg', 'status start stop send reply');
  const themeReady = expose('NovaTheme', 'current ids list tokens set');
  const brainReady = expose('NovaBrain', 'statusJson ready download booksProbe downloadProbe deleteModel setTier unload ask askBooks askBooksModel facts');
  const bridgeReady = expose('NovaBridge', 'statusJson shizukuPermission doorJson openDevSettings openNotifAccess connectPort connectStart connectPoll pairWith openWirelessDebugging postPairNotification pairOneTap pairStatusJson openAccessibilitySettings pairAuto connectNow forget appsJson permsJson permsPoll grantAll grantPoll revoke labsJson labsRun labsUndo gateRules gateRevoke');

  const android = window.Android;
  let androidReady = false;
  if (android) {
    const gated = methods(android, 'ttsInfo blockedRemoteCount nativeLibInfo allowRemoteContent');
    const owns = Function.call.bind(Object.prototype.hasOwnProperty);
    window.Android = new Proxy(android, {
      get: function (target, key) {
        if (owns(gated, key)) return gated[key];
        const raw = target[key];
        return typeof raw === 'function' ? raw.bind(target) : raw;
      }
    });
    androidReady = window.Android !== android && Object.keys(gated).length === 4;
  }
  // For the startup warning only; this signal grants no native authority.
  if (tgReady && themeReady && brainReady && bridgeReady && androidReady) {
    Object.defineProperty(window, '__novaProtectedBridgesReady', { value: true });
  }
})();
