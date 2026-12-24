# Correctif logique & cohérence — Compteur écran éteint, mute notifs, règles cumulées & démos (2026-12-24)

## Audits réalisés
- **Testeur live sur émulateur `Small_Phone` (`emulator-5554`, `720×1280`)** :
  - **Hub & lignes de connexion** : **PASS** (toutes les lignes restent ancrées à `Delay & Limits`, tailles/positions identiques après aller-retour dans les 6 sous-menus).
  - **Blocage réel `Chrome` sous couvre-feu + app autorisée immédiate (`Settings`)** : **PASS** (Chrome renvoyé à l'accueil à `13:07:03.564`, `Settings` resté ouvert à `+1.0s`, `+2.5s`, `+4.3s` sans double retour Home).
  - **Guide débutant 6 pages (`ⓘ Guide`) & Whitelist** : **défauts de cohérence et de mise en page identifiés**.
- **Auditeur de cohérence code & textes** : 5 bugs logiques et incohérences UI/code identifiés.

## Bugs logiques et incohérences corrigés
1. **Compteur quotidien incrémenté écran éteint (`LimitService.kt`)** : `enforceLimit()` était toujours appelé même lorsque `pm.isInteractive == false`. Corrigé (`else { enforceLimit() }`).
2. **Mute de notifications bloqué après redémarrage du service (`LimitService.kt`)** : `enforceCurfewNotificationMuting()` ne vérifiait que `curfewMutedApps` (en mémoire). Il inclut désormais `BlockedNotificationManager.getCurrentlyMutedBySelfControl(this)` et vérifie `!isAppBlocked(pkg)` avant de démuter.
3. **Déblocage/démute abusif quand une autre règle reste active (`LimitService.kt`)** : lors de la suppression du dernier couvre-feu ou d'une limite d'app (`checkConfigReload()`), `ensureNotificationUnmuted(pkg)` et le déblocage vérifient maintenant `!isAppBlocked(pkg)`.
4. **Cohérence Focus Mode vs Do Not Disturb (`MainActivity.kt`, `SetupScreenManager.kt`, `TutorialDemoView.kt`)** : le code utilise le mute par application et non le verrouillage système DND ; textes, confirmation et démos mis à jour pour refléter fidèlement le comportement réel.
5. **Incohérences d'étiquettes & débordements du Guide (`MainActivity.kt`, `TutorialDemoView.kt`, `DailyResetReceiver.kt`)** :
   - `HELP_APP_LIMITS` : `"Tap '+ Add app limit'"` (au lieu de `"Tap the + button"`).
   - `HELP_PARTIAL_ACCESS` : `"Tap '+ Add partial access rule'"` (au lieu de `"Tap the + button"`).
   - Bouton Whitelist : `"+ Request an app (instant)"` lorsque le délai est `0s` (au lieu de `(0m)`).
   - `TutorialDemoView` : hauteur compactée (`186dp → 152dp`) pour éviter la troncature verticale des étapes sur `720×1280`, auto-fit des titres/pastilles via `measureText()`, curseur tactile adouci (`alpha = 175`), texte `Curfew` mis à jour (`Locked (Mute Optional)`).
   - Commentaire obsolète `02:00` corrigé en `00:00:30` dans `DailyResetReceiver.kt`.
