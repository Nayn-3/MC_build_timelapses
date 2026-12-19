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

## Montage automatique (`montage/build_montage.py`)

Transforme un dossier `buildsteps_...` en vidéo, avec les images à l'envers (du terrain vide au build fini) et le son de placement du bloc principal à chaque changement d'image.

Besoin de Python 3.10+ et de ffmpeg (`winget install Gyan.FFmpeg`). Les sons sont pris directement dans les assets de Minecraft (Prism ou launcher officiel, détectés automatiquement).

```
python montage/build_montage.py "<dossier buildsteps_...>"
```

Le script crée un sous-dossier `montage/` avec :

- `timeline.fcpxml` : la timeline pour DaVinci Resolve (*Fichier > Importer > Timeline*), en pleine résolution, avec les images sur la piste vidéo et les sons sur la piste audio ;
- `preview.mp4` : un aperçu 1080 × 1920 pour vérifier le rythme rapidement ;
- `sounds/` : les sons utilisés, en WAV.

L'allumage d'un portail du Nether utilise le son du briquet. D'autres exceptions peuvent être ajoutées dans `SPECIAL_SOUNDS`, en haut du script.

### Régler le rythme

Le script répartit la durée totale entre les images selon des « poids » : une étape normale vaut 1.

| Option | Défaut | Effet |
|---|---|---|
| `--duration` | 15 | durée totale en secondes |
| `--final` | 2 | secondes sur le build terminé |
| `--big` | 2.5 | poids d'une image de grosse étape (marqueur 2) |
| `--change` | 1.5 | poids d'une image juste avant un changement de bloc principal |
| `--first` | 1 | poids de la première image (terrain vide) |
| `--min-frames` | 3 | durée minimale d'une image, en images |
| `--fps` | 30 | images par seconde |
| `--volume` | 1 | volume des sons |
| `--seed` | 1 | change le tirage des variantes de sons |
| `--end-sound` | `minecraft:entity.item.pickup` | son qui se termine pile à la fin, pour la boucle (`""` pour aucun) |
| `--no-mp4` | | ne pas générer l'aperçu |

Exemple : `python montage/build_montage.py "<dossier>" --duration 12 --big 3 --final 2.5`
