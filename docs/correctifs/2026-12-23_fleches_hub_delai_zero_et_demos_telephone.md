# Correctif UI & Config — Flèches du Hub, délai Whitelist à 0h & Démos mini-smartphone (2026-12-23)

## Symptômes rapportés
1. **Liens/lignes de connexion déplacés après retour arrière** : après ouverture et fermeture d'un sous-menu circulaire, les lignes de connexion s'attachaient à un autre cercle que `Delay & Limits`.
2. **Délai par défaut de la Whitelist** : à l'installation initiale, la Whitelist affichait un délai de quarantaine de `24h` (au lieu de `0h` instantané).
3. **Démos / tutoriels débutants** : besoin d'une simulation visuelle très simple montrant un faux téléphone et une fausse application où l'on clique sur des boutons.

## Causes racines
1. **`ZoomableCanvasView.kt`** : `zoomInto()` appelait `circle.bringToFront()`, ce qui modifiait l'ordre des enfants (`childCount`) dans le `FrameLayout`. Or `drawConnectionLines()` et `startFloatingAnimation()` supposaient que `circles[0]` était toujours le hub central (`Delay & Limits`).
2. **`WhitelistManager.kt` & `MainActivity.kt`** : `DEFAULT_DELAY_HOURS` valait `24`, `getEffectiveQuarantineDelaySeconds()` forçait `.coerceAtLeast(60L)`, `getEffectiveQuarantineDelayHours()` forçait `.coerceAtLeast(1)`, et le `NumberPicker` imposait `minValue = 1`.

## Correctifs appliqués
- **`ZoomableCanvasView.kt`** :
  - Mémorisation explicite du hub central dans `hubCircle` dès `addView()` (indépendant du z-order et de `bringToFront()`).
  - `drawConnectionLines()` relie toujours `hubCircle` à tous les autres cercles satellites, et `startFloatingAnimation()` applique l'amplitude du hub uniquement à `child === hubCircle`.
- **`WhitelistManager.kt` & `MainActivity.kt`** :
  - `DEFAULT_DELAY_HOURS` passé à `0`.
  - Suppression des planchers `60s` / `1h` (`coerceAtLeast(0L)` / `coerceAtLeast(0)`), `quarantineDelayHours = newHours.coerceAtLeast(0)`.
  - `NumberPicker` de délai personnalisé abaissé à `minValue = 0`, affichage `"0h (instant)"` dans la carte Whitelist.
  - La Whitelist reste bien désactivée par défaut (`enabled = false`).
- **`TutorialDemoView.kt`** :
  - Refonte des **6 animations** en **mini-smartphone noir & rouge** avec encoche, fausse application interactive, **curseur tactile animé (onde rouge de clic)**, transitions d'état en direct et panneau d'explication à droite (sans alourdir l'APK avec des GIF/vidéos).
