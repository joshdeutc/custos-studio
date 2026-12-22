# Correctif — Bannière AdMob qui s'affiche puis disparaît immédiatement (2026-12-22)

## Symptôme
Dans **Custos Studio** (mode gratuit), la bannière publicitaire AdMob apparaissait brièvement puis disparaissait aussitôt en boucle dans le menu *Security & Delay*.

## Cause racine
Dans `MainActivity.kt` :
1. `refreshRunnable` appelle `refreshDelayUI()` **toutes les 1 seconde** (`handler.postDelayed(this, 1000)`).
2. `refreshDelayUI()` commence par `delayContainer.removeAllViews()`.
3. Or le conteneur `bannerHost` (et son `AdView`) était créé **à l'intérieur** de `delayContainer` à chaque appel de `refreshDelayUI()`, puis passé à `MonetizationManager.syncBannerInto(this, bannerHost)`.
4. Résultat : toutes les secondes, la bannière était **détruite et recréée de zéro**, ce qui empêchait l'annonce de rester affichée et relançait des requêtes AdMob en boucle.

## Correctif appliqué
* Déclaration d'un conteneur persistant `private lateinit var adBannerHost: LinearLayout` directement dans `securityCircle`, **en dehors** de `delayContainer` (donc jamais vidé par `delayContainer.removeAllViews()`).
* `refreshDelayUI()` appelle désormais `MonetizationManager.syncBannerInto(this, adBannerHost)` sur ce conteneur persistant.
* Comme `MonetizationManager.syncBannerInto()` conserve l'`AdView` existante tant que l'utilisateur n'est pas Pro (`if (container.childCount > 0 && container.getChildAt(0) is AdView) return`), la bannière charge **une seule fois** et reste affichée en continu (et disparaît proprement lors du passage en Pro).
* Correction accessoire de contraste clair dans `refreshDelayUI()` (`delayText` en `#0F172A`, titre `proCard` en `#047857` / `#0F172A`, bouton GDPR en texte blanc sur `#4F46E5`, bouton debug en `#4F46E5`).

## Fichiers modifiés
* `app/src/main/java/com/jo/selfcontrol/ultimate/MainActivity.kt`
* `docs/correctifs/2026-12-22_banniere_admob_disparition.md`
