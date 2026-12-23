# Correctif — QA Émulateur : badges Setup, barre système et libellé Focus Mode (2026-12-23)

## Symptômes détectés en test autonome (`Small_Phone`, Android 36, 720×1280)
1. Les badges `REQUIRED` et `RECOMMENDED` dans `SetupScreenManager.kt` s'enroulaient verticalement lettre par lettre (`R/EC/OM/ME/ND/ED`) à côté du titre sur écran compact.
2. La carte `5. Do Not Disturb Access` affichait une barre verticale grise vide (badge vide toujours visible) et mentionnait encore `Nuclear Mode` au lieu de `Focus Mode`.
3. En mode edge-to-edge (Android 15/16), la barre de navigation claire chevauchait le contenu défilant de l'écran de setup et de l'application.

## Correctifs appliqués
* `SetupScreenManager.kt` :
  * `titleCol` passé en `LinearLayout.VERTICAL` : le badge s'affiche désormais proprement **sous le titre** en largeur `WRAP_CONTENT`.
  * `badgeView.visibility = if (badge.isBlank()) View.GONE else View.VISIBLE` (supprime la barre grise vide sur la carte 5).
  * Texte mis à jour : `Nuclear Mode` → `Focus Mode`.
* `MainActivity.kt` :
  * Barres système (`statusBarColor`, `navigationBarColor`) alignées sur `#09090B` avec icônes claires (`setSystemBarsAppearance(0, ...)`).
  * `fitsSystemWindows = true` appliqué sur `rootView` pour empêcher tout chevauchement des barres système sur le contenu.

## Fichiers modifiés
* `app/src/main/java/com/jo/selfcontrol/ultimate/SetupScreenManager.kt`
* `app/src/main/java/com/jo/selfcontrol/ultimate/MainActivity.kt`
* `docs/correctifs/2026-12-23_qa_emulateur_badges_et_system_bars.md`
