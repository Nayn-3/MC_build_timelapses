"""
Build Steps montage: turns a folder exported by the Build Steps Flashback addon into
  - timeline.fcpxml : a DaVinci Resolve timeline (File > Import > Timeline), images + block sounds
  - preview.mp4     : a quick 1080x1920 preview (optional)

The images are played in reverse (empty terrain -> finished build). At every cut, the place
sound of the main block of that step is played.

Usage:
  python build_montage.py <buildsteps folder> [options]
Run with --help for the options.
"""

from __future__ import annotations

import argparse
import json
import math
import os
import random
import shutil
import subprocess
import sys
import wave
from dataclasses import dataclass
from fractions import Fraction
from pathlib import Path
from xml.sax.saxutils import escape, quoteattr


# Blocks whose appearance is not a simple block placement: sound used whenever they show up in a step,
# even if another block is the main one.
SPECIAL_SOUNDS = {
    "minecraft:nether_portal": "minecraft:item.flintandsteel.use",
}


# ---------------------------------------------------------------- settings

@dataclass
class Settings:
    duration: float      # total video length in seconds
    fps: int
    first_weight: float  # hold of the first image (empty terrain), relative to a normal step
    big_weight: float    # hold of a big step image, relative to a normal step
    change_weight: float  # hold before the main block changes, relative to a normal step
    final: float         # hold of the finished build, in seconds
    min_frames: int      # never show an image for less than this
    volume: float        # sound volume (1.0 = original)
    seed: int
    end_sound: str       # sound event finishing exactly at the end of the video ("" = none)


def parse_args() -> tuple[Path, Settings, argparse.Namespace]:
    p = argparse.ArgumentParser(description="Build a DaVinci timeline and a preview from a Build Steps export.")
    p.add_argument("folder", type=Path, help="buildsteps_... folder (contains steps.json)")
    p.add_argument("--duration", type=float, default=15.0, help="total length in seconds (default 15)")
    p.add_argument("--fps", type=int, default=30, help="frame rate (default 30)")
    p.add_argument("--final", type=float, default=2.0, help="seconds on the finished build (default 2)")
    p.add_argument("--first", type=float, default=1.0, help="weight of the first image (default 1)")
    p.add_argument("--big", type=float, default=2.5, help="weight of a big step image (default 2.5)")
    p.add_argument("--change", type=float, default=1.5, help="weight before a change of main block (default 1.5)")
    p.add_argument("--min-frames", type=int, default=3, help="minimum frames per image (default 3)")
    p.add_argument("--volume", type=float, default=1.0, help="block sound volume (default 1)")
    p.add_argument("--seed", type=int, default=1, help="random seed for the sound variants")
    p.add_argument("--end-sound", default="minecraft:entity.item.pickup",
                   help='sound ending the video, for a clean loop (default: item pop, "" for none)')
    p.add_argument("--assets", type=Path, default=None, help="Minecraft assets folder (auto-detected)")
    p.add_argument("--asset-index", default="32", help="asset index id (26.2 = 32)")
    p.add_argument("--no-mp4", action="store_true", help="do not render preview.mp4")
    p.add_argument("--ffmpeg", default=None, help="path to ffmpeg (auto-detected)")
    a = p.parse_args()
    s = Settings(a.duration, a.fps, a.first, a.big, a.change, a.final, a.min_frames, a.volume, a.seed, a.end_sound)
    return a.folder, s, a


# ---------------------------------------------------------------- tools

def find_ffmpeg(explicit: str | None) -> str:
    if explicit:
        return explicit
    found = shutil.which("ffmpeg")
    if found:
        return found
    winget = Path(os.environ.get("LOCALAPPDATA", "")) / "Microsoft" / "WinGet" / "Links" / "ffmpeg.exe"
    # Games started from a launcher often have a reduced PATH, so look in the usual places too
    for candidate in (winget, Path("/opt/homebrew/bin/ffmpeg"), Path("/usr/local/bin/ffmpeg"), Path("/usr/bin/ffmpeg")):
        if candidate.is_file():
            return str(candidate)
    sys.exit("ffmpeg not found: install it (Windows: winget install Gyan.FFmpeg, Mac: brew install ffmpeg, "
             "Linux: your package manager) or pass --ffmpeg")


def find_assets(explicit: Path | None) -> Path:
    if explicit:
        return explicit
    home = Path.home()
    roots = [
        home / "Library" / "Application Support" / "PrismLauncher",             # Mac
        home / "Library" / "Application Support" / "minecraft",
        home / ".local" / "share" / "PrismLauncher",                            # Linux
        home / ".var" / "app" / "org.prismlauncher.PrismLauncher" / "data" / "PrismLauncher",
        home / ".minecraft",
    ]
    if os.environ.get("APPDATA"):                                               # Windows
        appdata = Path(os.environ["APPDATA"])
        roots = [appdata / "PrismLauncher", appdata / ".minecraft"] + roots
    for candidate in (root / "assets" for root in roots):
        if (candidate / "indexes").is_dir():
            return candidate
    sys.exit("Minecraft assets not found: pass --assets")


def run(cmd: list[str]) -> None:
    result = subprocess.run(cmd, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE, text=True)
    if result.returncode != 0:
        sys.exit("ffmpeg failed:\n" + result.stderr[-2000:])


# ---------------------------------------------------------------- sounds

class SoundLibrary:
    """Resolves a sound event (minecraft:block.stone.place) to a WAV file extracted from the game assets."""

    def __init__(self, assets: Path, index_id: str, ffmpeg: str, out_dir: Path, rng: random.Random, volume: float):
        index = json.loads((assets / "indexes" / f"{index_id}.json").read_text(encoding="utf-8"))["objects"]
        self.assets = assets
        self.objects = index
        self.sounds = json.loads(self._object_path("minecraft/sounds.json").read_text(encoding="utf-8"))
        self.ffmpeg = ffmpeg
        self.out_dir = out_dir
        self.rng = rng
        self.volume = volume
        out_dir.mkdir(parents=True, exist_ok=True)

    def _object_path(self, name: str) -> Path:
        h = self.objects[name]["hash"]
        return self.assets / "objects" / h[:2] / h

    def _variants(self, event: str, depth: int = 0) -> list[dict]:
        entry = self.sounds.get(event)
        if entry is None or depth > 4:
            return []
        variants = []
        for sound in entry.get("sounds", []):
            if isinstance(sound, str):
                sound = {"name": sound}
            if sound.get("type") == "event":
                variants += self._variants(sound["name"].split(":")[-1], depth + 1)
            else:
                variants.append(sound)
        return variants

    def pick(self, event_id: str) -> Path | None:
        event = event_id.split(":")[-1]
        variants = self._variants(event)
        if not variants:
            print(f"  ! unknown sound {event_id}")
            return None
        variant = self.rng.choice(variants)
        name = variant["name"].split(":")[-1]
        pitch = float(variant.get("pitch", 1.0))
        volume = float(variant.get("volume", 1.0)) * self.volume
        # Small random pitch, like the game does for block sounds
        pitch *= self.rng.uniform(0.92, 1.08)

        key = f"minecraft/sounds/{name}.ogg"
        if key not in self.objects:
            print(f"  ! missing sound file {key}")
            return None

        out = self.out_dir / f"{event.replace('.', '_')}__{name.replace('/', '_')}__p{pitch:.3f}.wav"
        if not out.exists():
            run([self.ffmpeg, "-v", "error", "-y", "-i", str(self._object_path(key)),
                 "-af", f"asetrate=44100*{pitch:.4f},aresample=48000,volume={volume:.3f}",
                 "-ac", "2", "-ar", "48000", "-c:a", "pcm_s16le", str(out)])
        return out


def wav_seconds(path: Path) -> float:
    with wave.open(str(path), "rb") as w:
        return w.getnframes() / w.getframerate()


# ---------------------------------------------------------------- timeline

@dataclass
class Shot:
    image: Path
    frames: int
    sound: Path | None   # played at the start of this shot
    label: str
    end_sound: Path | None = None  # finishes exactly at the end of this shot


def sound_frames(path: Path, fps: int) -> int:
    return max(1, int(wav_seconds(path) * fps))


def end_sound_offset(shot: Shot, fps: int) -> int:
    return max(0, shot.frames - math.ceil(wav_seconds(shot.end_sound) * fps))


def step_sound(transition: dict) -> str | None:
    for block, event in SPECIAL_SOUNDS.items():
        if block in transition.get("removed", {}):
            return event
    return transition.get("placeSound")


def plan_shots(folder: Path, steps: dict, s: Settings, sounds: SoundLibrary | None) -> list[Shot]:
    images = steps["images"]
    transitions = {t["from"]: t for t in steps["transitions"]}
    n = len(images)
    if n < 2:
        sys.exit("Need at least 2 images")

    # Video order: last replay image (most broken) first, image 0 (full build) last
    order = list(range(n - 1, -1, -1))

    weights = []
    for pos, k in enumerate(order):
        if k == 0:
            weights.append(None)  # final image, fixed duration
            continue
        w = s.first_weight if pos == 0 else 1.0
        if images[k]["kind"] == "big_step":
            w *= s.big_weight
        # next shot is image k-1, created by transition k-1; this one by transition k
        into_this = transitions.get(k, {}).get("mainBlock")
        into_next = transitions.get(k - 1, {}).get("mainBlock")
        if pos > 0 and into_this and into_next and into_this != into_next:
            w *= s.change_weight
        weights.append(w)

    total_frames = round(s.duration * s.fps)
    final_frames = max(s.min_frames, round(s.final * s.fps))
    budget = total_frames - final_frames
    weight_sum = sum(w for w in weights if w is not None)
    frames_per_weight = budget / weight_sum if weight_sum else 0

    shots = []
    carry = 0.0
    for pos, k in enumerate(order):
        if weights[pos] is None:
            frames = final_frames
        else:
            exact = weights[pos] * frames_per_weight + carry
            frames = max(s.min_frames, int(round(exact)))
            carry = exact - frames
        sound = None
        if pos > 0 and sounds is not None:
            t = transitions.get(k)  # transition k removed the blocks that image k shows again
            event = step_sound(t) if t else None
            if event:
                sound = sounds.pick(event)
        label = images[k]["kind"]
        if pos > 0 and transitions.get(k, {}).get("mainBlock"):
            label += " " + transitions[k]["mainBlock"].split(":")[-1]
        shots.append(Shot(folder / images[k]["file"], frames, sound, label))

    if sounds is not None and s.end_sound:
        shots[-1].end_sound = sounds.pick(s.end_sound)

    real = sum(sh.frames for sh in shots) / s.fps
    if real > s.duration + 0.5:
        print(f"  ! {len(shots)} images do not fit in {s.duration}s with --min-frames {s.min_frames}: video is {real:.1f}s")
    return shots


def frac(frames: int, fps: int) -> str:
    f = Fraction(frames, fps)
    return f"{f.numerator}/{f.denominator}s" if f.denominator != 1 else f"{f.numerator}s"


def write_fcpxml(path: Path, shots: list[Shot], s: Settings, width: int, height: int, name: str) -> None:
    res = [f'    <format id="fmt" frameDuration="{frac(1, s.fps)}" width="{width}" height="{height}" colorSpace="1-1-1 (Rec. 709)"/>']
    asset_ids: dict[Path, str] = {}

    def asset(p: Path, audio: bool) -> str:
        if p in asset_ids:
            return asset_ids[p]
        aid = f"r{len(asset_ids) + 1}"
        asset_ids[p] = aid
        uri = quoteattr(p.resolve().as_uri())
        if audio:
            dur = frac(int(wav_seconds(p) * s.fps), s.fps)
            res.append(f'    <asset id="{aid}" name={quoteattr(p.stem)} start="0s" duration="{dur}" hasAudio="1" '
                       f'audioSources="1" audioChannels="2" audioRate="48000">\n'
                       f'      <media-rep kind="original-media" src={uri}/>\n    </asset>')
        else:
            res.append(f'    <asset id="{aid}" name={quoteattr(p.stem)} start="0s" duration="0s" hasVideo="1" '
                       f'format="fmt" videoSources="1">\n'
                       f'      <media-rep kind="original-media" src={uri}/>\n    </asset>')
        return aid

    spine = []
    offset = 0
    for shot in shots:
        vid = asset(shot.image, False)
        clips = []
        if shot.sound is not None:
            clips.append((shot.sound, 0, -1))
        if shot.end_sound is not None:
            clips.append((shot.end_sound, end_sound_offset(shot, s.fps), -2))
        inner = ""
        for sound, start, lane in clips:
            sid = asset(sound, True)
            inner += (f'\n        <asset-clip ref="{sid}" lane="{lane}" offset="{frac(start, s.fps)}" start="0s" '
                      f'duration="{frac(sound_frames(sound, s.fps), s.fps)}" name={quoteattr(sound.stem)} audioRole="effects"/>')
        if inner:
            inner += "\n      "
        spine.append(f'      <video ref="{vid}" name={quoteattr(shot.label)} offset="{frac(offset, s.fps)}" start="0s" '
                     f'duration="{frac(shot.frames, s.fps)}">{inner}</video>')
        offset += shot.frames

    xml = f"""<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE fcpxml>
<fcpxml version="1.10">
  <resources>
{chr(10).join(res)}
  </resources>
  <library>
    <event name={quoteattr(name)}>
      <project name={quoteattr(name)}>
        <sequence format="fmt" duration="{frac(offset, s.fps)}" tcStart="0s" tcFormat="NDF" audioLayout="stereo" audioRate="48k">
          <spine>
{chr(10).join('    ' + line for line in spine)}
          </spine>
        </sequence>
      </project>
    </event>
  </library>
</fcpxml>
"""
    path.write_text(xml, encoding="utf-8")


def render_preview(path: Path, shots: list[Shot], s: Settings, ffmpeg: str, work: Path) -> None:
    concat = work / "images.txt"
    lines = []
    for shot in shots:
        lines.append(f"file '{shot.image.resolve().as_posix()}'")
        lines.append(f"duration {shot.frames / s.fps:.6f}")
    lines.append(f"file '{shots[-1].image.resolve().as_posix()}'")  # concat demuxer needs the last file twice
    concat.write_text("\n".join(lines) + "\n", encoding="utf-8")

    total = sum(sh.frames for sh in shots) / s.fps
    cmd = [ffmpeg, "-v", "error", "-y", "-f", "concat", "-safe", "0", "-i", str(concat)]
    filters = []
    labels = []
    t = 0
    for shot in shots:
        clips = []
        if shot.sound is not None:
            clips.append((shot.sound, t * 1000 / s.fps))
        if shot.end_sound is not None:
            end = (t + shot.frames) * 1000 / s.fps
            clips.append((shot.end_sound, end - wav_seconds(shot.end_sound) * 1000))
        for sound, start in clips:
            idx = len(labels) + 1
            cmd += ["-i", str(sound)]
            delay = max(0, round(start))
            filters.append(f"[{idx}:a]adelay={delay}|{delay}[s{idx}]")
            labels.append(f"[s{idx}]")
        t += shot.frames

    video = f"[0:v]scale=1080:1920:force_original_aspect_ratio=decrease,pad=1080:1920:(ow-iw)/2:(oh-ih)/2,fps={s.fps},format=yuv420p[v]"
    filters.insert(0, video)
    if labels:
        filters.append(f"{''.join(labels)}amix=inputs={len(labels)}:normalize=0,apad[a]")
        maps = ["-map", "[v]", "-map", "[a]", "-c:a", "aac", "-b:a", "192k"]
    else:
        maps = ["-map", "[v]"]
    cmd += ["-filter_complex", ";".join(filters)] + maps + [
        "-t", f"{total:.3f}", "-c:v", "libx264", "-crf", "18", "-preset", "medium", "-movflags", "+faststart", str(path)]
    run(cmd)


# ---------------------------------------------------------------- main

def main() -> None:
    folder, s, a = parse_args()
    steps_file = folder / "steps.json"
    if not steps_file.exists():
        sys.exit(f"{steps_file} not found")
    steps = json.loads(steps_file.read_text(encoding="utf-8"))

    ffmpeg = find_ffmpeg(a.ffmpeg)
    out = folder / "montage"
    out.mkdir(exist_ok=True)

    rng = random.Random(s.seed)
    sounds = SoundLibrary(find_assets(a.assets), a.asset_index, ffmpeg, out / "sounds", rng, s.volume)
    shots = plan_shots(folder, steps, s, sounds)

    width, height = steps.get("resolution", [2160, 3840])
    name = f"{steps.get('replay', 'build')} steps"
    write_fcpxml(out / "timeline.fcpxml", shots, s, width, height, name)
    print(f"Timeline: {out / 'timeline.fcpxml'}")

    total = sum(sh.frames for sh in shots) / s.fps
    print(f"{len(shots)} images, {total:.2f}s at {s.fps} fps")
    for shot in shots:
        snd = shot.sound.stem.split("__")[1] if shot.sound else "-"
        print(f"  {shot.image.name}  {shot.frames:3d} frames  {shot.label:40s} {snd}")

    if not a.no_mp4:
        rendering = out / "preview.tmp.mp4"
        render_preview(rendering, shots, s, ffmpeg, out)
        try:
            os.replace(rendering, out / "preview.mp4")
        except PermissionError:
            rendering.unlink(missing_ok=True)
            sys.exit("preview.mp4 is open in another program: close it and try again")
        print(f"Preview: {out / 'preview.mp4'}")


if __name__ == "__main__":
    main()
