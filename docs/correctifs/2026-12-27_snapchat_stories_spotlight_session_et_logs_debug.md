# Correctif — Séparation Stories/Spotlight Snapchat, sessions sur recherche & logs debug (Custos Studio)

- **Date** : 2026-12-27
- **Source** : Google Doc *Custos studio amélioration*
- **Périmètre** : `app/build.gradle`, `AppWatcherService.kt`

## Symptômes
1. Bloquer les **Stories** sur Snapchat (Partial Access) bloquait également **Spotlight** (« les réels »).
2. Ouvrir et utiliser la **barre de recherche** sur Snapchat coupait subitement la **session active**.
3. Absence de logs persistants pour diagnostiquer les comportements en test (`EVENT_LOG_ENABLED = false`).

## Causes racines
1. `SNAPCHAT_STORY_OR_SPOTLIGHT_RULE_IDS` regroupait indifféremment les marqueurs Stories/Discover et Spotlight dans `enforceSnapchatRestrictions()`.
2. `imePackage` ne filtrait que `DEFAULT_INPUT_METHOD` (pas les autres claviers/outils de saisie activés), et les fenêtres transitoires (`android`, `gms`, `permissioncontroller`, `tts`) pouvaient écraser `currentForegroundApp`, déclenchant `applySessionOverlay(null)` et la fermeture de session.
3. `EVENT_LOG_ENABLED` était figé à `false` dans `defaultConfig` au lieu d'être activé uniquement en `debug`.

## Correctifs appliqués
- **`AppWatcherService.kt`** :
  - Séparation de `SNAPCHAT_STORY_RULE_IDS` et `SNAPCHAT_SPOTLIGHT_RULE_IDS` + helper `isSpotlightHit()`. Dans `opera_viewer`, Spotlight n'est bloqué que si une règle cible Spotlight, et Stories/Discover que si une règle cible Stories.
  - Chargement de **tous** les claviers activés (`InputMethodManager.enabledInputMethodList` → `imePackages`) et ajout de `TRANSIENT_OVERLAY_PACKAGES`, appliqués dans `handleWindowChanged()` et `reconcileForegroundFromLiveWindow()`.
- **`app/build.gradle`** :
  - `EVENT_LOG_ENABLED = true` uniquement dans `buildTypes.debug`, et `EVENT_LOG_ENABLED = false` dans `buildTypes.release` (aucune trace en version publique Play Store).
