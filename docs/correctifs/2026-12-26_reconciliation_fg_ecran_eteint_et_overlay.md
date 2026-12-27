# Correctif — Réconciliation premier plan, écran éteint & overlay de session (Custos Studio)

- **Date** : 2026-12-26
- **Périmètre** : `AppWatcherService.kt`, `LimitService.kt`

## Symptômes
Mêmes risques de persistance de l'overlay de session ou de dérive de la détection d'application active que sur Custos Ultimus (notamment YouTube plein écran/PiP, gestes de navigation, écran verrouillé/éteint, ou switch vers une app sans limite).

## Causes racines
1. **Dérive possible de `currentForegroundApp`** entre deux `TYPE_WINDOW_STATE_CHANGED`.
2. **Condition de course sur `applySessionOverlay()`** via `overlayHandler.post`.
3. **Écran éteint / verrouillé** : `LimitService` appelait `FallbackUsageTracker.onScreenOff()`, mais ne fermait pas la session active et ne masquait pas l'overlay.
4. **Retours anticipés dans `enforceLimit()`** (`InstallWindowManager.isOpen`, app sans limite) sans masquer l'overlay ni vérifier si une app bloquée était toujours au premier plan.

## Correctifs appliqués
- **`AppWatcherService.kt`** :
  - Ajout de `reconcileForegroundFromLiveWindow()` pour aligner `currentForegroundApp` avec `rootInActiveWindow?.packageName`.
  - Ajout du compteur monotone `overlayGeneration` dans `applySessionOverlay()` pour écarter tout `post` asynchrone obsolète.
- **`LimitService.kt`** :
  - Sur écran éteint ou verrouillé (`!pm.isInteractive || km.isKeyguardLocked`) : appel de `endSessionsForLeftPackages(...)` et `updateSessionOverlay(null)`.
  - Appel de `AppWatcherService.reconcileForegroundFromLiveWindow()` au début de `enforceLimit()`.
  - Masquage systématique de l'overlay avant les retours anticipés (`InstallWindowManager.isOpen`, app sans limite) et ré-application de `forceHomeIfBlocked()` si une app bloquée est encore au premier plan.
