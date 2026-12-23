# Correctif fonctionnel & Onboarding — Simulation blocage réel, Mute notifs & Guide animé (2026-12-23)

## 1. Vérification bout-en-bout sur émulateur (`Small_Phone`, Android 36)
- **Couvre-feu réel sur `Chrome` (`com.android.chrome`, `17:00 -> 09:00` tous les jours)** :
  - Lancement de `Chrome` à `19:51` GMT : `AppWatcherService` a immédiatement détecté la transition (`curfew period`) et renvoyé l'utilisateur vers l'écran d'accueil.
- **Blocage / mise en sourdine des notifications** :
  - À l'ouverture bloquée de `Chrome`, `Custos` a affiché la notification de choix `Chrome is now blocked — Mute notifications / Keep notifications`.
  - Après appui sur `Mute notifications`, `blocked_notification_prefs.xml` a bien enregistré `pref_com.android.chrome = mute` et `muted_now = [com.android.chrome]`, et `SelfControlNotificationListener` a immédiatement appliqué la mise en sourdine (`snoozeNotification`).

## 2. Bugs identifiés et corrigés
1. **Perte des apps mutées après reconnexion du `NotificationListener` (`SelfControlNotificationListener.kt`)** :
   - **Cause racine** : `onListenerConnected()` ne rechargeait pas `BlockedNotificationManager.getCurrentlyMutedBySelfControl(this)` dans `mutedPackages` (set en mémoire). Après redémarrage du service par Android, la mise en sourdine pouvait rester inactive jusqu'au prochain tick de `LimitService`.
   - **Correctif** : restauration immédiate de `mutedPackages` depuis `BlockedNotificationManager` dès `onListenerConnected()`.
2. **Formatage de l'heure dans `Curfew hours` (`MainActivity.kt`)** :
   - Les `NumberPicker` affichaient `22 : 0` et `9 : 0` sans zéro initial. Ajout de `setFormatter { String.format(Locale.US, "%02d", it) }`.
3. **Hiérarchie visuelle sur les cartes `Curfew` (`MainActivity.kt`)** :
   - Les boutons `Edit` et `Delete` étaient tous deux rouge vif (`#DC2626`). `Edit` est passé en charbon `#27272A` (bordure `#3F3F46`) pour distinguer l'action destructive `Delete`.
4. **Guide complet débutant inaccessible (`MainActivity.kt`)** :
   - **Cause racine** : `showFullWalkthroughDialog()` existait mais n'était appelé nulle part, ne couvrait que 4 fonctions sur 6 (manquaient `Whitelist` et `Partial Access`), et n'affichait pas les animations `TutorialDemoView`.
   - **Correctif** : ajout d'un bouton flottant `ⓘ  Guide` en haut à droite du hub, extension de `showFullWalkthroughDialog()` aux **6 fonctionnalités** avec `ScrollView` + animation vectorielle en boucle `TutorialDemoView` sur chaque page.
