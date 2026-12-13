/* Bounded conversation context for NovaCore.
   In-memory only, session-only, never written to disk, IndexedDB or a model prompt.
   It keeps the last few turn labels (intent, decision, a bounded topic) and the one question
   that is currently open, so a short follow-up like "سارة" or "كمّله" can be resolved instead
   of guessed. Raw message text is not kept. */
(function (root) {
  'use strict';

  var SCHEMA = 1;
  var MAX_TURNS = 12;
  var MAX_VALUE = 120;
  var MAX_ANSWER = 80;

  var REFERENCE = /(?:^| )(?:كمله|اعمله|عمله|نفسه|نفس الحاجه|تاني|كمل|كمللي|again|continue)(?= |$)/;

  function bounded(value, max) {
    var s = String(value == null ? '' : value).trim();
    return s.length > max ? s.slice(0, max) : s;
  }

  function normalize(input) {
    return String(input == null ? '' : input).slice(0, 1600).normalize('NFKC').toLowerCase()
      .replace(/[\u0610-\u061a\u064b-\u065f\u0670\u06d6-\u06ed\u0640]/g, '')
      .replace(/[أإآٱ]/g, 'ا').replace(/ى/g, 'ي').replace(/ة/g, 'ه')
      .replace(/[^\u0621-\u064aa-z0-9\s]+/g, ' ')
      .replace(/\s+/g, ' ').trim();
  }

  var SLOT_KEYS = ['subtype', 'target', 'recipient', 'message', 'goal', 'topic'];

  /* Keep only the parameter values the core needs to finish a clarified request. */
  function boundedSlots(slots) {
    var out = {};
    if (!slots || typeof slots !== 'object') { return out; }
    SLOT_KEYS.forEach(function (k) {
      if (typeof slots[k] === 'string' && slots[k].trim()) { out[k] = bounded(slots[k], MAX_VALUE); }
    });
    if (slots.time && typeof slots.time === 'object') {
      out.time = {
        hour: Number(slots.time.hour) || 0,
        minute: Number(slots.time.minute) || 0,
        valid: slots.time.valid === true
      };
    }
    return out;
  }

  function create(options) {
    var opts = options || {};
    var maxTurns = Number.isInteger(opts.maxTurns) ? Math.max(1, Math.min(50, opts.maxTurns)) : MAX_TURNS;
    var turns = [];
    var pending = null;

    return Object.freeze({
      schemaVersion: SCHEMA,

      /* Record what the core decided, not what the person typed. */
      observe: function (result) {
        if (!result || typeof result !== 'object') { return null; }
        // A refused turn is never recorded: no topic, no open question, no trace of its wording.
        if (result.decision === 'refuse') { return null; }
        var slots = result.slots && typeof result.slots === 'object' ? result.slots : {};
        var entry = Object.freeze({
          intent: bounded(result.intent || 'unclear', 40),
          decision: bounded(result.decision || 'clarify', 20),
          reason: bounded(result.reason || '', 40),
          subtype: bounded(slots.subtype || '', 20),
          slots: Object.freeze(boundedSlots(slots)),
          topic: bounded(slots.topic || slots.goal || '', MAX_VALUE),
          confidence: typeof result.confidence === 'number' ? result.confidence : 0
        });
        turns.push(entry);
        if (turns.length > maxTurns) { turns.shift(); }
        pending = result.decision === 'clarify' && result.pendingSlot
          ? Object.freeze({ intent: entry.intent, slot: bounded(result.pendingSlot, 40), subtype: entry.subtype, slots: entry.slots })
          : null;
        return entry;
      },

      /* Answer a follow-up: an open question first, then a back-reference to the last topic. */
      resolve: function (text) {
        var raw = typeof text === 'string' ? text.trim() : '';
        if (!raw) { return Object.freeze({ reference: 'none', reason: 'empty' }); }
        var n = normalize(raw);
        if (REFERENCE.test(n)) {
          if (pending) {
            return Object.freeze({ reference: 'ambiguous', reason: 'open_question', slot: pending.slot, intent: pending.intent, subtype: pending.subtype, slots: pending.slots });
          }
          var last = turns.length ? turns[turns.length - 1] : null;
          if (!last) { return Object.freeze({ reference: 'none', reason: 'no_history' }); }
          if (!last.topic) { return Object.freeze({ reference: 'none', reason: 'no_topic', intent: last.intent }); }
          return Object.freeze({ reference: 'resolved', slot: 'topic', value: last.topic, intent: last.intent, subtype: last.subtype, slots: last.slots });
        }
        if (pending && raw.length <= MAX_ANSWER) {
          return Object.freeze({ reference: 'resolved', slot: pending.slot, value: bounded(raw, MAX_VALUE), intent: pending.intent, subtype: pending.subtype, slots: pending.slots });
        }
        return Object.freeze({ reference: 'none', reason: 'no_open_question' });
      },

      snapshot: function () {
        return Object.freeze({
          schemaVersion: SCHEMA,
          turns: turns.length,
          maxTurns: maxTurns,
          lastIntent: turns.length ? turns[turns.length - 1].intent : null,
          lastTopic: turns.length ? turns[turns.length - 1].topic : null,
          pending: pending ? Object.freeze({ intent: pending.intent, slot: pending.slot, subtype: pending.subtype }) : null,
          storedText: false
        });
      },

      reset: function () { turns.length = 0; pending = null; }
    });
  }

  root.NovaContext = Object.freeze({ SCHEMA: SCHEMA, create: create, normalize: normalize });
})(typeof globalThis !== 'undefined' ? globalThis : this);
