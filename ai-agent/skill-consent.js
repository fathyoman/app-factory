/* A model may suggest a reusable skill; only the owner can save it into Nova's active list. */
(function (root) {
  'use strict';

  function prepare(name, instructions) {
    name = String(name || '').trim();
    instructions = String(instructions || '').trim();
    if (!name || name.length > 40) { return { ok: false, reason: 'اسم المهارة لازم يكون من 1 إلى 40 حرفًا.' }; }
    if (!instructions || instructions.length > 1500) { return { ok: false, reason: 'تعليمات المهارة لازم تكون من 1 إلى 1500 حرف.' }; }
    return { ok: true, name: name, instructions: instructions };
  }

  async function saveApproved(name, instructions, confirm, persist) {
    var draft = prepare(name, instructions);
    if (!draft.ok) { return draft; }
    if (typeof confirm !== 'function' || typeof persist !== 'function') {
      return { ok: false, reason: 'المهارة لا تُحفظ من غير مراجعتك وموافقتك.' };
    }
    var approved = false;
    try { approved = await confirm(draft); } catch (e) { approved = false; }
    if (!approved) { return { ok: false, cancelled: true, reason: 'ما اتحفظتش المهارة.' }; }
    try {
      await persist(draft);
      return { ok: true, name: draft.name };
    } catch (e) {
      return { ok: false, reason: 'فشل حفظ المهارة.' };
    }
  }

  root.NovaSkillConsent = { prepare: prepare, saveApproved: saveApproved };
})(typeof window !== 'undefined' ? window : globalThis);
