# NovaDive-inspired accessibility controls

This integration does not copy PhoneDive source. It extends Nova's existing
AccessibilityService and agent loop with a small, locally executed control set:

- Directional swipe (up, down, left, right) using Android gestures.
- Recent apps, notification shade, and quick settings system actions.
- The current Nova per-app allowlist remains mandatory for each action.
- Swipes are rejected while the screen is locked/off, on unsupported Android
  versions, or when the active app is not allowed.
- No always-on microphone, new background service, cloud provider, or new
  accessibility permission is introduced.

The agent still passes through Nova's existing RiskGate and post-action
screen verification. System actions are dispatched by the existing Nova
AccessibilityService; a successful dispatch means Android accepted the
gesture, not that a particular screen transition is guaranteed.
