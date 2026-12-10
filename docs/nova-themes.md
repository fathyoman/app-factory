# Nova themes

Six selectable skins plus the look the app already ships. The look the app ships is
`classic` and it is the default, so an install that never opens the picker renders exactly
what it renders today.

## Where the pieces live

| Piece | File | Owns |
| --- | --- | --- |
| Token table | `app/src/main/java/com/builder/htmlapp/theme/NovaThemes.java` | Every skin: id, Arabic and English name, status bar, nav bar, splash, and the full token map |
| Model | `theme/NovaTheme.java` | One skin |
| Persistence | `theme/NovaThemeStore.java` | `nova_theme_v1` SharedPreferences, one key, default `classic` |
| Bridge | `theme/NovaThemeBridge.java` | `NovaTheme.current() / ids() / list() / tokens(id) / set(id)` for the web layer |
| Painting | `ai-agent/index.html`, `<style id="nvThemeCss">` + `<script id="nvThemeJs">` | Applies tokens as `--nv-*` custom properties, builds the picker, calls `Android.setStatusBarColor` / `setNavBarColor` |
| Picker UI | `ai-agent/index.html`, `#nvThemeCard` inside settings | One row per skin, built from the registry, never a hardcoded list |

The registry is the only source of truth on the phone. The page keeps a copy of the same
tokens in `nvThemeJs` purely so a plain browser (QA, design review) renders the skins
without the bridge. If you change a token, change it in `NovaThemes.java`; the page copy
exists for preview only.

## How a skin is applied

1. The page reads `NovaTheme.current()` (or `localStorage.nvTheme` in a browser).
2. `apply(id)` writes every token to `document.documentElement.style` as `--nv-<key>` and sets
   `data-nv-theme="<id>"`.
3. The stylesheet only contains rules scoped to `html[data-nv-theme]`. `classic` never sets
   that attribute, so no rule can touch it. That is the guarantee, not a promise: with no
   skin chosen the page renders pixel-identical to the unpatched build.
4. The page calls `Android.setStatusBarColor` / `setNavBarColor` with the skin's bar colours.
5. `NovaThemeStore` persists the choice. On the next cold start `MainActivity` tints the
   splash and the system bars from the store before the page paints, so there is no flash of
   the wrong skin.

## Tokens

Every skin defines: `accent-ink`, `bar-text`, `bar-dim`, `bg`, `bar`, `surface`, `surface-2`,
`line`, `text`, `dim`, `accent`, `accent-2`, `on-accent`, `radius`, `radius-sm`, `pill`,
`send-r`, `font`, `title`, `fs`, `border-w`, `shadow`, `ic-w`, `ic-cap`, `ic-join`, `motion`,
`glow`, `tile`, `tile-r`.

Two of those exist for readability rather than looks. `on-accent` is the text colour that sits
on `accent` fills (bubbles, the send button, the save button). `accent-ink` is the accent used
as *text* on the ground (links, the welcome line, section icons) - on light skins that has to
be a darker value than the fill, or accent text disappears.

The last five tokens are what stops a skin from being a recolour: `ic-w` / `ic-cap` / `ic-join`
redraw the icon weight and terminals, `border-w` and `shadow` set how edges sit, `motion`
sets how fast the drawer, chips and rows move, and `glow` / `tile` carry each skin's own
texture.

| id | name | ground | accent | accent-ink | on-accent | radius | icons |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `classic` | الوضع الحالي | `#0f172a` | `#4f8cff` | `#4f8cff` | `#0b1020` | 22px | 1.8 round |
| `1-orbit` | هالة | `#04060e` | `#8ff0ff` | `#8ff0ff` | `#04121c` | 24px | 1.5 round |
| `2-console` | لوحة التحكم | `#070a08` | `#b6ff3d` | `#b6ff3d` | `#050806` | 2px | 1.3 butt/miter |
| `3-bold` | جسور | `#f2f1ea` | `#ff3b00` | `#b32a00` | `#0b0b0c` | 0 | 2.6 square/miter |
| `4-manuscript` | مخطوطة | `#160f1f` | `#d9b978` | `#d9b978` | `#160f1f` | 8px | 1.1 round |
| `5-glass` | زجاج | `#eef1f9` | `#7d9bff` | `#3f57c8` | `#101828` | 20px | 1.7 round |
| `6-precision` | دقّة | `#000000` | `#ffffff` | `#ffffff` | `#000000` | 0 | 1.1 butt/miter |

## Contrast

Every skin is checked at 4.5:1 or better for body text, text on cards and inputs, secondary
text, text on accent fills, accent text on the ground, header text and the composer
placeholder. The lowest ratio in the set is 4.68 (manuscript secondary text on a card).
`classic` is the exception by design: its tokens are inert, because the app's own stylesheet
paints it and nothing in this layer is allowed to touch it.

If you add a skin, check the same pairs before shipping it. The ratio is a two-line
computation; the failure mode is a skin that looks fine on a bright desk and unreadable in
daylight.

## Adding a skin

1. Append a `theme(...)` call in `NovaThemes.java` with every token key.
2. Nothing else. The picker reads `NovaTheme.list()`, so a new id shows up by itself.
3. If you want it to preview in a browser, add the same tokens to the fallback table in
   `nvThemeJs` (preview only, never authoritative).

## Previewing without a device

Open `ai-agent/index.html?nvtheme=<id>` in any browser: `classic`, `1-orbit`, `2-console`,
`3-bold`, `4-manuscript`, `5-glass`, `6-precision`. Add `&nvsettings=1` to land on the picker.

## Not covered by this layer

- The home-screen widget (`res/layout/nova_widget.xml`) keeps its current colours.
- Notification icons are system resources and stay as they are.
- Fonts fall back to the device's own Arabic faces; shipping the exact typefaces is a
  separate bundle change, not a theme change.

## Cost of adding a skin, for reference

A skin is data, not code: one entry in the registry plus (optionally) a block in the
stylesheet for texture that tokens cannot express. There are seven such blocks today, about
40 lines in total.
