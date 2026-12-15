# Correctif 2026-12-15 — Retour arrière qui quitte l'application sur Android 16 (`targetSdk 36` / Predictive Back)

- **Date** : 15 décembre 2026
- **Périmètre** : `custos-studio` (`:app`, `1.9` / `versionCode 10`)

---

## 1. Symptôme

Dans `Custos Studio`, effectuer un geste ou appui « Retour » depuis un cercle zoomé (ex. *Delay & Limits*, *App Limits*, *Curfew*) ou depuis le guide manuel fermait immédiatement l'application au lieu de dézoomer vers le menu principal.

---

## 2. Cause racine

`custos-studio` cible **`targetSdk 36` (Android 16)**, où le comportement **Predictive Back** est activé par défaut. Sur Android 16, le système n'appelle plus `Activity.onBackPressed()` et dispatche le retour via `OnBackInvokedDispatcher` : en l'absence d'un `OnBackInvokedCallback` enregistré, Android termine directement `MainActivity`.

---

## 3. Correctif appliqué

- Extraction de `handleBackNavigation()` dans `MainActivity.kt`.
- Enregistrement d'un `OnBackInvokedCallback` via `onBackInvokedDispatcher` sur API 33+ (`Build.VERSION_CODES.TIRAMISU`), tout en conservant `onBackPressed()` pour API 26–32.
- Passage en `versionCode 10` (`versionName "1.9"`, tag `v1.15`).
