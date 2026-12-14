/*
 * nova-db.js — الصفحة بتتكلم مع قاعدة نوفا من غير ما تعرف SQL.
 *
 * كل القرار في مكان واحد: لو القاعدة فيها رسائل، الصفحة بتقرا منها؛ لو لسه فاضية (أول تشغيل
 * أو الترحيل ما خلصش)، بترجع للي موجود في IndexedDB. **مفيش حذف** لأي حاجة في الطبقة القديمة
 * في النسخة دي.
 *
 * الجسر `window.NovaDb` بيرجع نص JSON دايمًا. أي شكل غريب = []، مش استثناء يوقّع الصفحة.
 *
 * واجهة:
 *   NovaDb.available()
 *   NovaDb.importBackup(json)        → Promise<{status, report?}>
 *   NovaDb.conversations(limit)      → [{id,title,updated_at,count}]
 *   NovaDb.messages(convId, limit)   → [{id,role,text,ts}]
 *   NovaDb.search(q, limit)          → [{id,conv_id,role,text,ts}]
 *   NovaDb.count()
 *   NovaDb.shouldUseDb(count)        → bool  (قرار العرض، مختبر)
 */
(function (root) {
  'use strict';

  var POLL_MS = 400;
  var POLL_MAX = 150; /* دقيقة كاملة كحد أقصى للترحيل */

  function bridge() { return (root && root.NovaDb) || null; }

  function available() {
    var b = bridge();
    return !!(b && typeof b.conversations === 'function');
  }

  function list(raw) {
    if (!raw) return [];
    try {
      var v = typeof raw === 'string' ? JSON.parse(raw) : raw;
      return Array.isArray(v) ? v : [];
    } catch (e) {
      return [];
    }
  }

  function conversations(limit) {
    var b = bridge();
    if (!b) return [];
    try { return list(b.conversations(limit || 50)); } catch (e) { return []; }
  }

  function messages(convId, limit, beforeTs) {
    var b = bridge();
    if (!b) return [];
    try { return list(b.messages(convId, limit || 200, beforeTs || 0)); } catch (e) { return []; }
  }

  /* رسائل محادثة بمفتاحها القديم (c0…). هي المسار اللي الصفحة بتقرا بيه. */
  function messagesFor(source, limit) {
    var b = bridge();
    if (!b || !source || typeof b.messagesFor !== 'function') return [];
    try { return list(b.messagesFor(source, limit || 500)); } catch (e) { return []; }
  }

  function search(q, limit) {
    var b = bridge();
    if (!b || !q) return [];
    try { return list(b.search(q, limit || 30)); } catch (e) { return []; }
  }

  function count() {
    var b = bridge();
    if (!b) return 0;
    try { return Number(b.count()) || 0; } catch (e) { return 0; }
  }

  function status() {
    var b = bridge();
    if (!b || typeof b.status !== 'function') return { done: false, running: false };
    try { return JSON.parse(b.status()) || { done: false, running: false }; } catch (e) { return { done: false, running: false }; }
  }

  /* الترحيل شغال في الخلفية في الكوتلن. بنسأل لحد ما يخلص، من غير ما نعلّق الصفحة. */
  function importBackup(json, opts) {
    opts = opts || {};
    var b = bridge();
    if (!b || typeof b.importBackup !== 'function' || !json) {
      return Promise.resolve({ status: 'unavailable' });
    }
    var started;
    try { started = JSON.parse(b.importBackup(json) || '{}'); } catch (e) { return Promise.resolve({ status: 'error' }); }
    if (started.status !== 'started' && started.status !== 'running') {
      return Promise.resolve({ status: started.status || 'unknown', report: started.report });
    }
    var tries = 0;
    return new Promise(function (resolve) {
      function tick() {
        var s = status();
        if (s.done) { resolve({ status: 'done', report: s.report || null }); return; }
        if (++tries > (opts.maxPolls || POLL_MAX)) { resolve({ status: 'timeout' }); return; }
        setTimeout(tick, opts.pollMs || POLL_MS);
      }
      tick();
    });
  }

  /*
   * قرار العرض. القاعدة الجديدة بتبقى المصدر لما يكون فيها رسائل فعلًا؛ صفر رسائل = لسه
   * ما اترحّلتش، فالصفحة تفضل على القديم بدل ما تبان فاضية.
   */
  function shouldUseDb(n) { return (Number(n) || 0) > 0; }

  var api = {
    available: available,
    importBackup: importBackup,
    conversations: conversations,
    messages: messages,
    messagesFor: messagesFor,
    search: search,
    count: count,
    status: status,
    shouldUseDb: shouldUseDb
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  if (root) root.NovaDbClient = api;
})(typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : this));
