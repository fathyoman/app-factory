/* NovaCore: the coordinator that turns one typed turn into a checked decision.
   It reads the identity snapshot, resolves context, recognises the intent, validates the
   parameters it needs, and returns either one question or a bounded plan. It never executes:
   every plan step carries executed:false and every route names an existing component that
   would do the work later. No IO, no model call, no tool call, no storage. */
(function (root) {
  'use strict';

  var SCHEMA = 1;
  var MAX_STEPS = 3;

  var ROUTES = Object.freeze({
    identity: [{ step: 'read the saved identity profile', route: 'personality_profile' }],
    info_question: [{ step: 'answer through the selected provider order', route: 'model' }],
    chit_chat: [{ step: 'reply through the selected provider', route: 'model' }],
    library_question: [
      { step: 'search the book library first', route: 'books' },
      { step: 'fall back to the model only when the books have no answer', route: 'model' }
    ],
    memory_recall: [{ step: 'search the saved conversation memory', route: 'memory_search' }],
    device_action: [{ step: 'parse the command with the existing native Arabic router', route: 'native_router' }],
    screen_task: [
      { step: 'confirm the exact target and wording with the owner', route: 'owner_confirmation' },
      { step: 'run the existing agent loop with its approval gate', route: 'agent_loop' }
    ],
    unclear: []
  });

  function bounded(value, max) {
    var s = String(value == null ? '' : value).trim();
    return s.length > max ? s.slice(0, max) : s;
  }

  function freeze(value) {
    if (!value || typeof value !== 'object') { return value; }
    Object.keys(value).forEach(function (k) { freeze(value[k]); });
    return Object.freeze(value);
  }

  function buildPlan(intent) {
    var routes = ROUTES[intent] || [];
    return routes.slice(0, MAX_STEPS).map(function (r) {
      return Object.freeze({ step: r.step, route: r.route, executed: false });
    });
  }

  function personalityView(turn) {
    if (!turn || !turn.profile) { return null; }
    return Object.freeze({
      name: bounded(turn.profile.name, 32),
      mode: bounded(turn.decision && turn.decision.mode, 20),
      language: bounded(turn.style && turn.style.language, 8),
      length: bounded(turn.style && turn.style.length, 12),
      identityQuestion: !!(turn.decision && turn.decision.identity),
      prompt: turn.prompt,
      guidance: turn.guidance
    });
  }

  function planTurn(request) {
    var req = request || {};
    var now = typeof req.now === 'number' && isFinite(req.now) ? req.now : Date.now();
    var trace = root.NovaTrace.create(now);
    var warnings = [];
    var Intent = root.NovaIntent;
    // The identity engine is optional and injected: the core never assumes one is loaded.
    var Personality = req.personality || root.NovaPersonality;
    var started = now;

    if (!Intent || typeof Intent.understand !== 'function' || typeof Intent.fillSlot !== 'function') {
      trace.record({
        at: 0, module: 'nova-core', stage: 'intent', result: 'failed',
        error_class: 'dependency_missing', recovery: 'load ai-agent/nova-core/intent-engine.js before core.js'
      });
      return freeze({
        ok: false, schemaVersion: SCHEMA, executed: false,
        error_class: 'dependency_missing',
        recovery: 'load ai-agent/nova-core/intent-engine.js before core.js',
        trace: trace.records()
      });
    }

    if (typeof req.text !== 'string') {
      trace.record({
        at: 0, module: 'nova-core', stage: 'input', result: 'failed',
        error_class: 'invalid_input', recovery: 'send the turn as a string; nothing was planned'
      });
      return freeze({
        ok: false, schemaVersion: SCHEMA, executed: false,
        error_class: 'invalid_input',
        recovery: 'send the turn as a string; nothing was planned',
        trace: trace.records()
      });
    }

    try {
      var context = req.context && typeof req.context.observe === 'function' && typeof req.context.resolve === 'function'
        ? req.context : null;
      if (!context) { warnings.push('context_missing'); }

      var personality = null;
      var pStart = Date.now();
      if (Personality && typeof Personality.turn === 'function') {
        try { personality = Personality.turn(req.profile, req.text); } catch (e) { personality = null; }
      }
      if (personality) {
        trace.record({ at: Date.now() - pStart, module: 'nova-personality', stage: 'identity_snapshot', result: 'ok' });
      } else {
        warnings.push('personality_unavailable');
        trace.record({
          at: Date.now() - pStart, module: 'nova-personality', stage: 'identity_snapshot', result: 'skipped',
          error_class: Personality ? 'invalid_profile' : 'dependency_missing',
          recovery: 'keep the current default identity prompt for this turn'
        });
      }

      var reference = Object.freeze({ reference: 'none', reason: 'no_context' });
      if (context) {
        var cStart = Date.now();
        reference = context.resolve(req.text);
        trace.record({ at: Date.now() - cStart, module: 'nova-context', stage: 'resolve', result: 'ok' });
      }

      var iStart = Date.now();
      var understanding = Intent.understand(req.text);
      trace.record({ at: Date.now() - iStart, module: 'nova-intent', stage: 'understand', result: 'ok' });

      var intent = understanding.intent;
      var slots = {};
      Object.keys(understanding.slots || {}).forEach(function (k) { slots[k] = understanding.slots[k]; });
      var decision = understanding.decision;
      var reason = understanding.reason;
      var question = understanding.question;
      var pendingSlot = understanding.pendingSlot;
      var boundary = understanding.boundary;
      var message = understanding.message;
      var confidence = understanding.confidence;

      if (decision === 'refuse') {
        // A refused turn keeps no parameters, no resolved follow-up text and no session trace.
        slots = {};
        reference = Object.freeze({ reference: 'none', reason: 'boundary' });
        trace.record({
          at: 0, module: 'nova-core', stage: 'boundary', result: 'skipped',
          error_class: 'persona_boundary', recovery: 'show the advisory text only; RiskGate stays the enforcing gate'
        });
      } else if (reference.reference === 'resolved' && understanding.intent !== 'unclear') {
        // A recognised new request is not an answer to the open question. Drop the pending fill and
        // let the new request ask its own question instead of swallowing the command as a value.
        warnings.push('pending_question_dropped');
        reference = Object.freeze({ reference: 'none', reason: 'new_request' });
        trace.record({
          at: 0, module: 'nova-context', stage: 'resolve', result: 'skipped',
          error_class: 'new_request', recovery: 'treat the turn as a new request and ask its own question'
        });
      } else if (reference.reference === 'resolved') {
        var filled = Intent.fillSlot(reference.intent, reference.slot, reference.value);
        var vStart = Date.now();
        if (intent === 'unclear' && reference.intent && reference.intent !== 'unclear') { intent = reference.intent; }
        if (reference.slots && typeof reference.slots === 'object') {
          Object.keys(reference.slots).forEach(function (k) {
            if (slots[k] === undefined) { slots[k] = reference.slots[k]; }
          });
        }
        if (filled.ok) {
          Object.keys(filled.patch).forEach(function (k) { slots[k] = filled.patch[k]; });
          if (reference.subtype && !slots.subtype) { slots.subtype = reference.subtype; }
          trace.record({ at: Date.now() - vStart, module: 'nova-context', stage: 'fill_slot', result: 'ok' });
        } else {
          trace.record({
            at: Date.now() - vStart, module: 'nova-context', stage: 'fill_slot', result: 'failed',
            error_class: filled.error, recovery: 'ask for the parameter again instead of guessing'
          });
        }
        if (decision === 'clarify' && intent !== 'unclear') {
          var missing = Intent.requiredSlots(intent, slots);
          if (!filled.ok) {
            decision = 'clarify';
            reason = filled.error;
            question = Intent.questionFor(reference.slot, intent, filled.error);
            pendingSlot = reference.slot;
          } else if (missing.length) {
            decision = 'clarify';
            reason = 'missing_' + missing[0];
            question = Intent.questionFor(missing[0], intent);
            pendingSlot = missing[0];
          } else {
            decision = 'plan';
            reason = 'ok';
            question = null;
            pendingSlot = null;
            confidence = Math.max(confidence, 0.6);
          }
        }
        if (decision === 'plan' && filled.ok) {
          // A one-word answer that repeats another filled parameter is not trusted as a new value.
          var filledValue = filled.patch[reference.slot];
          var duplicate = Object.keys(slots).some(function (k) {
            return k !== reference.slot && typeof slots[k] === 'string' && slots[k] === filledValue;
          });
          if (duplicate) {
            decision = 'clarify';
            reason = 'duplicate_value';
            question = Intent.questionFor(reference.slot, intent);
            pendingSlot = reference.slot;
          }
        }
      } else if (reference.reference === 'ambiguous') {
        // A back-reference while a question is open keeps that question instead of losing it.
        warnings.push('reference_ambiguous');
        if (intent === 'unclear' && reference.intent) { intent = reference.intent; }
        if (reference.slots && typeof reference.slots === 'object') {
          Object.keys(reference.slots).forEach(function (k) {
            if (slots[k] === undefined) { slots[k] = reference.slots[k]; }
          });
        }
        if (reference.slot) {
          decision = 'clarify';
          reason = 'ambiguous_reference';
          question = Intent.questionFor(reference.slot, intent);
          pendingSlot = reference.slot;
        }
        trace.record({
          at: 0, module: 'nova-context', stage: 'resolve', result: 'skipped',
          error_class: 'ambiguous_reference', recovery: 'keep the open question and ask once more'
        });
      }

      var plan = decision === 'plan' ? buildPlan(intent) : [];
      var view = personalityView(personality);

      trace.record({
        at: Date.now() - started, module: 'nova-core', stage: 'decision', result: 'ok'
      });

      var result = {
        ok: true,
        schemaVersion: SCHEMA,
        executed: false,
        intent: intent,
        confidence: confidence,
        slots: slots,
        missing: decision === 'clarify' && pendingSlot ? [pendingSlot] : [],
        decision: decision,
        reason: reason,
        question: question || null,
        message: message || null,
        pendingSlot: pendingSlot || null,
        boundary: boundary || null,
        reference: reference,
        personality: view,
        plan: plan,
        context: context ? context.snapshot() : null,
        warnings: warnings,
        trace: trace.records()
      };

      if (context && decision !== 'refuse') { context.observe(result); }
      return freeze(result);
    } catch (e) {
      trace.record({
        at: Date.now() - started, module: 'nova-core', stage: 'decision', result: 'failed',
        error_class: 'internal', recovery: 'stop before planning; nothing was executed'
      });
      return freeze({
        ok: false, schemaVersion: SCHEMA, executed: false,
        error_class: 'internal',
        recovery: 'stop before planning; nothing was executed',
        trace: trace.records()
      });
    }
  }

  root.NovaCore = Object.freeze({
    SCHEMA: SCHEMA,
    ROUTES: ROUTES,
    planTurn: planTurn
  });
})(typeof globalThis !== 'undefined' ? globalThis : this);
