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

### Exporter et monter, depuis Flashback

1. Ouvre le replay et place la caméra.
2. Clique sur **Build Steps** dans la barre de menu de Flashback, tout à droite.
3. Vérifie la résolution (par ex. 2160 × 3840), règle les options du montage, puis clique sur **Exporter les étapes**.
4. À la fin de l'export, le montage se lance tout seul (case à décocher si tu n'en veux pas).

**Le résultat ne convient pas ?** Change les options, choisis l'export dans la liste et clique sur **Refaire le montage** : les images déjà exportées sont réutilisées, et la timeline et l'aperçu de cet export sont remplacés.

Les options sont gardées d'une session à l'autre dans `config/buildsteps.json`. Si Python ou ffmpeg ne sont pas trouvés, leur chemin peut y être indiqué (`pythonPath`, `ffmpegPath`).

Raccourcis : **F9** ou `/buildsteps export` lance l'export avec les derniers réglages ; F9 pendant l'export ou `/buildsteps cancel` l'arrête.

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

L'addon lance ce script tout seul ; il peut aussi s'utiliser dans un terminal, sur Windows, Mac ou Linux.

Besoin de Python 3.9+ et de ffmpeg (Windows : `winget install Gyan.FFmpeg`, Mac : `brew install ffmpeg`). Les sons sont pris directement dans les assets de Minecraft (Prism ou launcher officiel, détectés automatiquement).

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
