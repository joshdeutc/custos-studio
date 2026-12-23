# Correctif — QA autonome : boutons gris `#A1A1AA` sur thème Noir & Rouge (2026-12-23)

## Symptôme
Dans `Delay & Limits` (et plusieurs autres sous-menus / dialogues), certains boutons secondaires (`Change Delay`, `Add Scheduled Delay Rule`, etc.) s'affichaient avec un fond gris clair délavé `#A1A1AA` en texte blanc (contraste insuffisant, incohérent avec la palette Noir & Rouge).

## Cause racine
Lors de la migration vers la palette Noir & Rouge, 8 appels `roundedBackground(Color.parseColor("#A1A1AA"))` hérités de la palette précédente ont conservé un fond clair `#A1A1AA`.

## Correctif appliqué
* `MainActivity.kt` : remplacement des 8 occurrences de `roundedBackground(Color.parseColor("#A1A1AA"))` par `#27272A` (charbon sombre), et ajout d'une bordure `#3F3F46` dans `roundedBackground()` pour un contraste net sur les cartes `#141417`.

## Fichiers modifiés
* `app/src/main/java/com/jo/selfcontrol/ultimate/MainActivity.kt`
* `docs/correctifs/2026-12-23_qa_boutons_gris_et_audit_sous_menus.md`
