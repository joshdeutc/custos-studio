# Correctif QA — Audit visuel Setup, Hub et 6 sous-menus (2026-12-23)

## Symptômes identifiés sur l'émulateur `Small_Phone` (Android 36, 720×1280)
1. **Écran Setup (`SetupScreenManager.kt`)** :
   - Dans l'encadré d'avertissement orange avant l'étape 6 (`ENABLE LAST: Accessibility protects System Settings...`), le jambage du `p` dans `steps 1 to 5 above first!` était légèrement coupé en bas.
   - Le bouton désactivé `Setup incomplete` était très peu lisible (texte `#8E92A4` à `alpha = 0.4f` sur fond `#3F1D24`).
2. **Barre de statut sur Android 16 (`MainActivity.kt`)** :
   - Lors de certaines transitions de lancement à froid, les icônes de la barre de statut passaient brièvement en noir sur fond `#09090B`.
3. **Hub circulaire (`FeatureCircleView.kt`)** :
   - Le sous-titre `Disabled · Free access` du cercle `Whitelist` frôlait la bordure rouge circulaire.
   - La barre de défilement verticale interne dépassait légèrement des coins arrondis des cartes zoomées (`Delay & Limits`, `Whitelist`).
4. **Sous-menus `App Limits` et `Partial Access` (`MainActivity.kt`)** :
   - Le bouton carré rouge `+` flottait mal aligné à côté du badge `How it works`, contrairement à `Curfew` qui utilise un bouton pleine largeur `+ Add curfew rule`.
5. **Liste `Whitelist` (`MainActivity.kt`)** :
   - Les noms de paquets longs (ex. `com.google.android.contactkeys`) se coupaient au milieu d'un mot sur deux lignes et manquaient de contraste par rapport au fond de la carte.

## Causes racines
- `warnTxt` dans `a11yWarningBox` n'avait pas de `LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)` ni de marge basse suffisante (`dp(10)`).
- `finishButton` désactivé combinait un fond bordeaux sombre et une opacité `0.4f`.
- `enforceDarkSystemBars()` n'était appelé qu'une seule fois dans `onCreate()` sans ré-application dans `onWindowFocusChanged()`.
- `FeatureCircleView` utilisait une largeur de corde (`0.80f`) trop large pour un texte positionné sous le centre du cercle.
- Les lignes de la liste `Whitelist` n'avaient ni `maxLines = 1` ni `ellipsize = END`, et partageaient la couleur de fond `#141417` de la carte parente.

## Correctifs appliqués
- **`SetupScreenManager.kt`** :
  - Ajout de `layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)`, `setPadding(dp(12), dp(12), dp(12), dp(14))` et `setLineSpacing(dp(3), 1f)` sur `a11yWarningBox` / `warnTxt`.
  - Bouton désactivé `Setup incomplete` passé en `#27272A` (bordure `#3F3F46`), texte `#A1A1AA`, `alpha = 0.85f`.
- **`FeatureCircleView.kt`** :
  - Réduction des facteurs de largeur de texte circulaire (`maxTitleW` : `0.84f` → `0.76f`, `maxTextW` : `0.80f` → `0.66f`).
  - Désactivation de la scrollbar verticale visible (`isVerticalScrollBarEnabled = false`) et marge basse augmentée (`dp(32)` → `dp(44)`).
- **`MainActivity.kt`** :
  - Extraction de `enforceDarkSystemBars()` appelé dans `onCreate()` et `onWindowFocusChanged(true)`.
  - Remplacement des boutons carrés `+` dans `App Limits` et `Partial Access` par des boutons pleine largeur `+ Add app limit` et `+ Add partial access rule` (cohérence avec `Curfew`).
  - Lignes `Whitelist` : fond `#1C1C21` avec bordure `#27272A`, `maxLines = 1` + `ellipsize = END` sur le label et le package, `marginStart = dp(8)` sur le bouton `Block`.
