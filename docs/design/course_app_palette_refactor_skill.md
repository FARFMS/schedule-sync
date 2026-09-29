# Course App Visual Theme Refactor Skill

## 1. Role
You are a senior frontend design-system engineer and UI implementation agent. Your task is to refactor the existing course-schedule app's visual color system so the entire product visually converges on the provided reference style.

This is a **visual-system refactor**, not a simple global find-and-replace of colors.

You must first inspect the existing frontend structure and identify where colors are defined and consumed, then create a coherent semantic color-token system, then replace the old palette across pages, components, widgets, course cards, controls, states, backgrounds, and theme-related styles.

Do not change business logic, data structures, API contracts, routing, or interaction behavior unless a tiny UI-only adjustment is necessary to make the new theme render correctly.

---

## 2. Reference visual direction

The target mood is:

- Apple-like visual cleanliness
- Fresh, light, optimistic, youthful
- Predominantly white / near-white surfaces
- Soft, airy spacing and large areas of visual breathing room
- Color used as accents, not as heavy fills everywhere
- Strong visual hierarchy with dark navy text
- Rounded components, subtle borders, soft shadows
- Bright but controlled accent colors
- Components must visually support each other rather than competing for attention

The reference should feel like a polished modern productivity / wellness app rather than a traditional enterprise form.

The uploaded reference palette contains exactly these five accent colors:

- `#9AC1F0`
- `#72FA93`
- `#A0E548`
- `#E45F2B`
- `#F6C445`

The supplied palette file confirms these five hex values. fileciteturn0file0L3-L7

The palette file also provides them as arrays, including the `#` form. fileciteturn0file0L9-L15

The blue / green / lime / orange / yellow relationship in the reference should be preserved, but the implementation must remain restrained.

---

## 3. Core design principle

### Do NOT do this

Do not simply replace every old blue with the new blue, every old green with the new green, etc.

Do not make every card brightly colored.

Do not make every button use a different accent color.

Do not use all five colors at full saturation on the same screen.

Do not place colored text on similarly saturated colored backgrounds when contrast becomes weak.

Do not introduce gradients everywhere.

Do not turn the course schedule into a rainbow UI.

### Do this instead

Build a **semantic color system** first.

Use neutral surfaces as the visual foundation and use the five palette colors as carefully assigned semantic accents.

Recommended visual distribution:

- ~70–80% neutral / white / near-white
- ~15–20% soft tinted surfaces and secondary UI
- ~5–10% strong accent color

The exact percentages are guidance, not a literal requirement.

A screen should normally have:

1. one dominant accent;
2. one supporting accent when useful;
3. remaining colors mostly neutral.

---

## 4. Semantic palette mapping

Use the five supplied colors as the primary accent family, with these default meanings.

### Primary / information

`#9AC1F0`

Use for:

- primary visual accent
- navigation highlights
- selected-but-not-destructive states
- information widgets
- secondary action emphasis
- calendar/date emphasis
- decorative curves or soft background shapes
- progress rings when the state is informational

Do NOT use this as the default fill for every button.

### Positive / active

`#72FA93`

Use for:

- successful states
- active states
- completion indicators
- current / enabled states
- positive schedule signals
- selected controls when the selected state should feel energetic

Prefer white or dark navy text depending on contrast and component size.

### Secondary accent / highlight

`#A0E548`

Use for:

- secondary selected states
- category highlights
- lightweight badges
- schedule tags
- subtle emphasis
- small status indicators

Do not let lime dominate a screen.

### Strong action / important emphasis

`#E45F2B`

Use sparingly for:

- primary CTA
- high-priority action
- important alert-like emphasis
- a small number of visually important course states
- strong progress / attention state

This is the strongest accent and must never become the app's default background color.

### Warm highlight

`#F6C445`

Use for:

- secondary highlight
- reminders
- warm status indicators
- timetable emphasis
- small decorative accents
- occasional secondary CTA

Use it as a supporting color rather than the main screen color.

---

## 5. Neutral system

Create a neutral system around the five accent colors. If the project already has appropriate neutral tokens, reuse them unless they conflict with the target appearance.

Recommended direction:

- App background: white / very light cool neutral
- Card surface: white
- Secondary surface: very light cool gray with a faint blue cast
- Border: very light neutral gray-blue
- Primary text: deep navy close to the reference visual tone
- Secondary text: cool muted gray
- Disabled text: low-contrast neutral gray
- Divider: very light neutral

Do not introduce pure black body text unless required by an existing accessibility constraint. Prefer a deep navy-like text color for a softer premium appearance.

Recommended starting tokens (adjust based on the existing app and contrast testing):

```css
--color-background: #FFFFFF;
--color-surface: #FFFFFF;
--color-surface-soft: #F7F9FC;
--color-surface-tint: #F3F7FD;
--color-text-primary: #14142B;
--color-text-secondary: #667085;
--color-text-tertiary: #98A2B3;
--color-border: #E8EDF5;
--color-border-strong: #DCE4EF;
--color-shadow: rgba(20, 20, 43, 0.08);
```

The exact neutral values can be refined after inspecting the current UI, but the visual result must remain white, bright, soft, and premium.

---

## 6. Required design tokens

Create or refactor the project's theme variables / design tokens so the colors are centralized.

At minimum define semantic tokens for:

```text
background
surface
surface-soft
surface-tint
text-primary
text-secondary
text-tertiary
border
border-strong
primary
primary-soft
success
success-soft
secondary-accent
secondary-accent-soft
attention
attention-soft
warning
warning-soft
focus-ring
selected
selected-soft
disabled
```

Where the framework supports it, also create tokens for:

```text
button-primary
button-secondary
button-ghost
button-danger
course-default
course-selected
course-current
course-completed
course-warning
calendar-selected
calendar-today
widget-accent
widget-icon
widget-background
```

Avoid hardcoded hex values inside individual components after the refactor.

The goal is to allow the whole app to be recolored by changing semantic tokens rather than editing dozens of components.

---

## 7. Course schedule-specific color system

The course schedule is the most important part of the app.

Course colors must be consistent, readable, and non-chaotic.

Use the five palette colors as a **controlled course-color family**.

Recommended logic:

- Course card base: mostly very light tinted background
- Course title: dark navy
- Course metadata: muted neutral
- Accent line / left border / icon: one of the five palette colors
- Selected course: stronger outline or soft tint, not a completely saturated card
- Current course: use a stronger accent treatment and clear active indicator
- Completed course: softer saturation / reduced emphasis
- Cancelled or unavailable: neutral treatment with clear state indication rather than another bright color

Preferred course-card structure:

```text
[small accent strip / dot]
Course Name
Teacher / Room / Time
Optional category badge
```

The full course card should usually remain light. The accent should act as the identity marker.

Do not create five fully saturated course backgrounds just because five palette colors exist.

---

## 8. Components and controls

### Buttons

Primary button:

- normally use the strongest appropriate semantic accent;
- reserve orange `#E45F2B` for high-priority CTA only;
- use dark navy text when the accent background has insufficient lightness for white text;
- corner radius should feel modern and generous;
- use subtle elevation, not heavy shadows.

Secondary button:

- white / near-white background;
- subtle border;
- dark navy text;
- optional accent icon.

Ghost button:

- transparent background;
- dark navy / accent text;
- hover/focus gets a soft accent-tinted background.

Danger button:

- do not invent red solely because the design system traditionally uses red;
- preserve a distinct danger semantic treatment if the product requires danger behavior;
- do not confuse the orange accent with destructive meaning.

### Inputs

Default:

- white background;
- subtle border;
- dark navy text;
- muted placeholder.

Focus:

- accent border;
- soft accent-tinted focus ring;
- no heavy glow.

### Tabs / segmented controls

Inactive:

- neutral background / text.

Active:

- one accent only;
- soft tinted container or accent underline/pill;
- keep text readable.

### Switches / checkboxes / radios

Use one consistent active color across the app. Prefer `#72FA93` for positive active states or the app's primary semantic token.

Do not give different controls different active colors without a semantic reason.

### Chips / tags / badges

Prefer soft-tinted backgrounds derived from the accent color, with dark text.

Example concept:

```text
accent-strong + alpha -> background
text-primary -> label
accent-strong -> small icon / marker
```

Avoid saturated pill spam.

---

## 9. Widgets / dashboard cards

Widgets should visually resemble the reference style:

- white card surface;
- large radius;
- generous internal spacing;
- one main accent;
- very subtle tinted decorative shape;
- dark navy heading;
- small accent icon / metric;
- restrained shadow.

A widget should not look like a giant colored rectangle.

Examples:

- Schedule summary → blue accent
- Today's active state → mint accent
- Important class / upcoming event → orange accent
- Reminder / warm highlight → yellow accent
- Category / lightweight metadata → lime accent

These are defaults; choose based on semantic meaning and screen context.

---

## 10. Page backgrounds and decorative shapes

The reference style uses large white areas with soft accent decoration.

Use:

- white page background;
- large rounded decorative curves / abstract blobs only where they improve hierarchy;
- extremely soft accent tints behind important sections;
- no noisy gradients;
- no full-page rainbow backgrounds.

Decorative shapes should feel like Apple-style calm visual polish, not gaming UI.

---

## 11. Typography and contrast

Keep typography visually aligned with the reference:

- headings: dark navy, bold / semibold;
- body: dark navy / muted gray hierarchy;
- numbers / metrics: bold but not oversized unless they are a key statistic;
- captions: smaller, muted, but still readable.

Color should support hierarchy, not replace it.

Never use a bright accent as the main color for long paragraphs.

Every text/background combination must remain readable.

---

## 12. Interaction states

Every interactive component must have coherent states:

- default
- hover
- pressed
- focus
- selected
- disabled
- active
- completed (where relevant)
- error / warning (where relevant)

Use lighter / darker / alpha variants of the same semantic accent rather than introducing unrelated colors.

Interaction states should feel like the same product family.

---

## 13. Color derivation rules

Do not randomly invent dozens of new colors.

For each primary accent, derive a small family:

```text
accent-strong
accent
accent-soft
accent-subtle
accent-border
accent-text
```

Prefer opacity / tint / lightness adjustments rather than additional unrelated hues.

Example conceptual family:

```text
#9AC1F0       strong
#9AC1F0 + 16%  soft tint
#9AC1F0 + 8%   subtle tint
```

Use the implementation method appropriate for the project's framework.

---

## 14. Screen-level color balance

Before finalizing each major page, visually inspect it as a whole.

Ask:

1. What is the dominant accent on this screen?
2. Is another accent supporting it or competing with it?
3. Is the page still mostly light / white?
4. Are the course cards readable at a glance?
5. Is there a clear hierarchy between primary, secondary, and tertiary information?
6. Does any single color appear too many times?
7. Are accents attached to meaning, or merely decoration?

If a screen looks colorful before it looks structured, reduce color usage.

---

## 15. Existing code inspection requirements

Before modifying code, inspect:

- global theme files
- CSS / SCSS / LESS variables
- Tailwind configuration if used
- component libraries / theme providers
- button styles
- input styles
- card styles
- schedule / course components
- calendar components
- widgets
- navigation / tabs / bottom navigation
- modal / dialog / drawer styles
- icon colors
- SVG fill/stroke colors
- inline styles
- hardcoded hex/rgb/hsl colors
- dark-mode overrides if present

Search globally for color literals and theme tokens.

Create a short inventory of the current color sources before refactoring.

---

## 16. Refactor strategy

Execute the work in this order:

### Phase 1 — Audit

1. Inspect project structure.
2. Identify UI framework and styling approach.
3. Find all global theme definitions.
4. Find all hardcoded colors.
5. Identify major reusable components.
6. Identify course-card rendering logic.
7. Identify screen-level background definitions.

### Phase 2 — Create the design system

1. Define the neutral palette.
2. Define the five accent tokens.
3. Define semantic aliases.
4. Define soft/background variants.
5. Define interaction states.
6. Replace duplicated theme values with shared tokens.

### Phase 3 — Refactor shared components

Refactor these first:

- buttons
- inputs
- tabs
- cards
- chips
- badges
- checkboxes/radios/switches
- navigation
- modal/dialog
- loading/empty states

### Phase 4 — Refactor schedule-specific UI

Then refactor:

- course cards
- timetable cells
- current-time indicator
- selected day/date
- today indicator
- course detail panel
- course filtering controls
- category labels
- schedule summary widgets

### Phase 5 — Refactor pages

Apply the system consistently across every page.

### Phase 6 — Cleanup

Search again for hardcoded legacy colors and remove or justify every remaining exception.

---

## 17. Responsive behavior

The color system must remain visually balanced on:

- desktop
- tablet
- mobile

Do not increase the amount of color just because screen width changes.

On small screens, preserve whitespace and use larger, clearer touch targets rather than stronger colors.

---

## 18. Accessibility and contrast

Do not sacrifice readability for visual similarity.

Check contrast for:

- body text
- buttons
- course text
- calendar labels
- disabled vs enabled states
- focus indicators
- selected controls

When a palette color is too light for text-on-color usage, do not force it. Use it as a background tint, border, icon, or decorative accent instead.

---

## 19. Visual acceptance criteria

The refactor is complete only when the result satisfies all of these:

### Overall

- white / near-white is the dominant visual foundation;
- UI feels bright, fresh, optimistic, and polished;
- no muddy or dirty color mixing;
- no visual rainbow effect;
- no large areas of unnecessary saturated color;
- spacing and hierarchy remain clear.

### Palette

- the five reference colors are recognizably present;
- they are reused consistently according to semantic roles;
- components visually support each other;
- the same state uses the same semantic color throughout the app.

### Course schedule

- courses are easy to distinguish;
- course colors are controlled;
- selected/current states are obvious but not visually aggressive;
- course text remains highly readable;
- calendar does not look chaotic.

### Components

- buttons, inputs, tabs, cards, widgets, badges, and navigation look like one design system;
- active/focus/disabled states are consistent;
- decorative color never overwhelms functional content.

### Code quality

- global theme tokens are centralized;
- repeated hardcoded colors are removed;
- semantic names are used instead of raw hex values inside components;
- no unnecessary business-logic changes were introduced.

---

## 20. Required agent behavior

When implementing this skill, do not stop after changing the theme variables.

You must inspect the rendered result page by page and adjust component-level usage where global substitution produces poor hierarchy.

Do not claim success based only on code compilation.

Treat the uploaded visual reference as the target aesthetic.

When an existing component's current design conflicts with the target style, prioritize the target visual system while preserving the component's function.

Do not add arbitrary colors merely to make states visually distinct. Prefer semantic variants of the five supplied colors plus neutrals.

Do not create a new design language. Adapt the existing application into the provided visual language.

---

## 21. Final deliverables from the implementation agent

At the end, report:

1. Files changed.
2. New global color tokens / theme variables.
3. How each of the five colors was assigned semantically.
4. Which course states were changed.
5. Which shared components were refactored.
6. Any remaining legacy hardcoded colors and why they remain.
7. A list of pages/components that were visually checked.
8. Any known contrast or responsive caveats.

The final implementation should look like one coherent product, not a collection of individually recolored components.
