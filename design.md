# Design Language — Halo Open Controller (`design.md`)

## 1. Selected Genre: `04 · DATA` (*Your life as numbers*)
- **Why**: Users open a wearable companion to read their body, track daily targets, and control hardware state cleanly.
- **Anti-Average Guardrails**: No purple/indigo gradients, no emoji icons replacing vector typography, no 12-tile equal stat grids.

## 2. The Gap We Own
1. **Plain-English Coach**: Every hero number pairs with a single specific human sentence interpreting what the metric means right now.
2. **Home Screen Widget First (`Wave 3`)**: Live battery, tally progress, `+1` count, and `Ring Watch` right on the Android launcher without opening the app.
3. **Tactile Bead Arc Tally**: A dedicated hardware-synced counter ring where watch presses trigger real spring animations and round completion wins.

## 3. Color Tokens (1 Neutral Background, 1 Semantic System)
- `ObsidianBg`: `#0A0D12` (canvas)
- `SurfaceCard`: `#121720` (elevated container)
- `SurfaceSubtle`: `#1A212E` (pills / inputs)
- `BorderHairline`: `#242D3D` (`1.dp`)
- `TextPrimary`: `#F8FAFC`
- `TextMuted`: `#8B95A5`
- **Semantic Accents Only**:
  - `EmeraldHealthy`: `#22C55E` (connected, target met, good battery/HR)
  - `AmberCaution`: `#F59E0B` (mid battery, paused/in-progress)
  - `RedAlert`: `#EF4444` (low battery <= 20%, disconnected alert, destructive action)

## 4. Typography, Spacing & Shape (One System)
- Single clean Sans font family; `fontFeatureSettings = "tnum"` (tabular numerals) on every counter and ring value.
- **Hierarchy**: Hero Ring (`52.sp` Bold), Section Header (`18.sp` SemiBold), Body (`14.sp` Regular), Micro Label (`11.sp` Medium uppercase).
- **Spacing Scale**: `4 / 8 / 16 / 24 / 32 dp`.
- **Corner Radius**: `20.dp` on all cards, `14.dp` on interactive pills/buttons.
- **Iconography**: Strictly Material `Icons.Rounded.*` (zero emoji characters in UI chrome).

## 5. Motion That Settles
- Use Compose `spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)` for arc sweeps, number rolling (`animateIntAsState`), and celebratory win states.

## 6. Copy & Key Moments
- **Empty / Disconnected**: *"Halo is quiet or out of range. Bring your watch close and tap Connect."*
- **Error / Unsupported**: Specific reason in plain English (*"Accelerometer stream is locked on retail firmware 1.3.0."*).
- **Win (Tally Round Complete)**: *"Round complete. 108 of 108 done."*
