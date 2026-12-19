# MC Build Timelapses

Outils pour fabriquer automatiquement des vidéos TikTok de builds Minecraft au format « étapes de construction ».

## Build Steps (addon Flashback)

Addon Fabric pour [Flashback](https://modrinth.com/mod/flashback) qui exporte **une image par étape** d'un build, depuis une caméra fixe, avec la liste des blocs de chaque étape.

- Minecraft 26.2, Fabric Loader ≥ 0.19.3, Fabric API, Flashback 0.43.x
- Java 25

### Préparer les marqueurs (une seule fois)

Dans les réglages de Flashback (`/flashback config` > Marker) :

- **Marqueur 1** = étape normale : assigne une touche et une couleur (par ex. rouge).
- **Marqueur 2** = grosse étape : assigne une autre touche et une **autre couleur** (par ex. vert).

### Enregistrer

1. Lance l'enregistrement Flashback avec le build complet devant toi.
2. Casse le build étape par étape, à la main.
3. Après chaque étape, appuie sur la touche du marqueur 1 (ou du marqueur 2 pour une grosse étape).
4. Termine l'enregistrement.

### Exporter les images

1. Ouvre le replay, place la caméra là où tu veux (comme pour tes screenshots).
2. Règle la résolution dans *File > Export Screenshot* une fois (par ex. 2160 × 3840) ; les options visuelles du replay (entités, particules masquées, etc.) sont reprises telles quelles.
3. Clique dans la vue du jeu puis appuie sur **F9** (modifiable dans les contrôles), ou tape `/buildsteps export`.
4. L'addon enchaîne les exports. Réappuie sur F9 ou tape `/buildsteps cancel` pour arrêter.

Le résultat est un dossier `buildsteps_<replay>_<date>` dans le dossier d'export par défaut de Flashback :

- `step_000.png` : le build complet (juste avant le premier bloc cassé)
- `step_001.png`, … : l'état après chaque marqueur (pris juste avant que tu recommences à casser)
- `steps.json` : pour chaque passage d'une image à la suivante, les blocs retirés et posés, le bloc principal, son son de placement (`placeSound`), et si c'est une grosse étape.

Les images sont dans l'ordre du replay : pour la vidéo, il faut les lire **à l'envers**.

### Compiler

```
./gradlew build
```

Le jar se trouve dans `build/libs/`.
