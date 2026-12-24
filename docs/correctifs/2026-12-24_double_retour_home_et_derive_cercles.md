# Correctif logique — Double retour accueil après app bloquée & dérive des cercles du Hub (2026-12-24)

## Symptômes rapportés
1. **Double retour arrière / Home incohérent** : après avoir quitté une app bloquée (ex. Gmail) via le retour Home automatique de Custos, l'ouverture de l'app suivante (autorisée) subissait parfois un second retour Home involontaire.
2. **Cohérence visuelle après retour arrière au Hub** : les cercles ne revenaient pas toujours exactement à leur position/échelle initiale et des traits pouvaient se redessiner pendant une transition.

## Causes racines
1. **`AppWatcherService.kt`** : `handleWindowChanged()` appelait `goHome()` sur tout événement `TYPE_WINDOW_STATE_CHANGED` portant le package bloqué, sans vérifier si la fenêtre réellement active (`rootInActiveWindow`) appartenait encore à cette app. Un événement tardif de fermeture de l'app bloquée (ex. Gmail) arrivant après l'ouverture de l'app suivante déclenchait donc un second `GLOBAL_ACTION_HOME` injustifié.
2. **`ZoomableCanvasView.kt`** :
   - `zoomOut()` ne réinitialisait ni `translationX`/`translationY` ni `scaleX`/`scaleY` sur les cercles après annulation de l'animation de flottement.
   - Le `postDelayed` qui redessine les lignes après `zoomOut()` n'était pas annulé si l'utilisateur ouvrait rapidement un autre cercle.

## Correctifs appliqués
- **`AppWatcherService.kt`** :
  - Ajout du paramètre `expectedPackage` sur `goHome(reason, expectedPackage)` : si `rootInActiveWindow?.packageName` est déjà une autre app (hors `systemui` / clavier), le retour Home obsolète est annulé et `currentForegroundApp` est resynchronisé.
  - Appel de `goHome("App blocked: $packageName", expectedPackage = packageName)` dans `handleWindowChanged()`.
- **`ZoomableCanvasView.kt`** :
  - Réinitialisation explicite de `translationX = 0f`, `translationY = 0f`, `scaleX = 1f`, `scaleY = 1f` sur tous les cercles dans `zoomOut()` et lors du nettoyage de `prevCircle` dans `zoomInto()`.
  - Mémorisation et annulation propre de `lineAnimator` et `pendingLineDrawRunnable` avant toute nouvelle transition.
