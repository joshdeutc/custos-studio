# Correctif — Appel immédiat à `startForeground()` dans `LimitService.onCreate()`

- **Date** : 2026-12-27
- **Preuve** : Crash relevé en direct dans Logcat sur émulateur `Small_Phone` (Android 36) :
  `Reason: Context.startForegroundService() did not then call Service.startForeground(): LimitService`
- **Périmètre** : `LimitService.kt`

## Cause racine
`createNotificationChannel()` et `startForeground()` étaient appelés **après** le chargement de `config.json`, `DeviceOwnerHelper.applyInitialPolicies()`, `clearAllStuckSuspensions()`, `InstallBlockManager.enforce()` et `WhitelistManager.enforce()`. Sur un démarrage à froid ou juste après une mise à jour APK, le délai de 5 s d'Android pouvait expirer et tuer l'application.

## Correctif appliqué
Déplacement de `createNotificationChannel()`, `startForeground(NOTIFICATION_ID, buildNotification("Starting..."))` et `isRunning = true` tout au début de `LimitService.onCreate()`.
