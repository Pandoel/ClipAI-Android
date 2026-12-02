import os, re, json, shutil, zipfile, tempfile, subprocess
from pathlib import Path
from typing import List, Tuple
from fastapi import FastAPI, UploadFile, File, Form, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from faster_whisper import WhisperModel

app = FastAPI(title="ClipAI API", version="0.1.0")
app.add_middleware(CORSMiddleware, allow_origins=["*"], allow_methods=["*"], allow_headers=["*"])

MODEL_NAME = os.getenv("WHISPER_MODEL", "base")
_model = None

def get_model():
    global _model
    if _model is None:
        _model = WhisperModel(MODEL_NAME, device="cpu", compute_type="int8")
    return _model

def run(cmd):
    p = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    if p.returncode:
        raise RuntimeError(p.stderr[-2500:])
    return p.stdout.strip()

def media_duration(path: Path) -> float:
    out = run(["ffprobe", "-v", "error", "-show_entries", "format=duration",
               "-of", "default=noprint_wrappers=1:nokey=1", str(path)])
    return float(out)

def transcribe(path: Path):
    model = get_model()
    segments, info = model.transcribe(str(path), vad_filter=True, word_timestamps=False)
    rows = []
    for s in segments:
        text = (s.text or "").strip()
        if text:
            rows.append({"start": float(s.start), "end": float(s.end), "text": text})
    return rows

def choose_highlights(rows, total: float, clip_len: int) -> List[Tuple[float, float, str]]:
    if not rows:
        raise ValueError("No speech was detected. Try a video with clear spoken audio.")
    # Create candidate windows around transcript segments, score speech density,
    # expressive punctuation and useful hook phrases. This is a baseline heuristic.
    step = max(8, clip_len // 3)
    candidates = []
    start = 0.0
    while start < total:
        end = min(total, start + clip_len)
        selected = [r for r in rows if r["end"] > start and r["start"] < end]
        if selected and end - start >= min(clip_len * 0.55, total * 0.5):
            joined = " ".join(r["text"] for r in selected)
            words = re.findall(r"\w+", joined.lower())
            density = len(words) / max(1, end - start)
            hooks = sum(joined.lower().count(k) for k in [
                "why", "how", "secret", "important", "because", "ternyata",
                "ternyata", "kenapa", "cara", "rahasia", "ternyata", "wow"
            ])
            punctuation = joined.count("!") + joined.count("?")
            score = density + hooks * 0.8 + punctuation * 0.25
            candidates.append((score, start, end, joined[:180]))
        start += step
    candidates.sort(reverse=True)
    chosen = []
    for score, a, b, excerpt in candidates:
        if all(b <= x[1] or a >= x[2] for x in chosen):
            chosen.append((score, a, b, excerpt))
        if len(chosen) >= 5:
            break
    if not chosen:
        a = max(0, (total - clip_len) / 2)
        chosen = [(0, a, min(total, a + clip_len), "")]
    chosen.sort(key=lambda x: x[1])
    return [(a, b, excerpt) for _, a, b, excerpt in chosen]

def make_srt(rows, start, end, out):
    def stamp(t):
        ms = int(round(t * 1000))
        h, ms = divmod(ms, 3600000)
        m, ms = divmod(ms, 60000)
        s, ms = divmod(ms, 1000)
        return f"{h:02}:{m:02}:{s:02},{ms:03}"
    lines, idx = [], 1
    for r in rows:
        a, b = max(start, r["start"]), min(end, r["end"])
        if b <= a:
            continue
        lines += [str(idx), f"{stamp(a-start)} --> {stamp(b-start)}", r["text"], ""]
        idx += 1
    out.write_text("\n".join(lines), encoding="utf-8")

def render_clip(src, dest, start, end, srt_path=None, vertical=True):
    duration = max(1, end - start)
    if vertical:
        vf = "scale=ih*9/16:ih:force_original_aspect_ratio=increase,crop=ih*9/16:ih,scale=1080:1920"
    else:
        vf = "scale=1280:-2"
    if srt_path:
        safe = str(srt_path).replace("\\", "/").replace(":", r"\:")
        vf += f",subtitles='{safe}':force_style='FontName=Arial,FontSize=18,Outline=2,Shadow=1,Alignment=2,MarginV=110'"
    run(["ffmpeg", "-y", "-ss", str(start), "-i", str(src), "-t", str(duration),
         "-vf", vf, "-c:v", "libx264", "-preset", "veryfast", "-crf", "23",
         "-c:a", "aac", "-b:a", "128k", "-movflags", "+faststart", str(dest)])

@app.get("/health")
def health():
    return {"ok": True, "service": "ClipAI API"}

@app.post("/api/process")
async def process_video(
    video: UploadFile = File(...),
    clip_seconds: int = Form(45),
    subtitles: bool = Form(True),
    vertical: bool = Form(True)
):
    if clip_seconds not in (30, 45, 60):
        raise HTTPException(400, "clip_seconds must be 30, 45, or 60")
    suffix = Path(video.filename or "video.mp4").suffix.lower()
    if suffix not in {".mp4", ".mov", ".mkv", ".webm", ".m4v"}:
        raise HTTPException(400, "Unsupported video format")
    work = Path(tempfile.mkdtemp(prefix="clipai_"))
    try:
        source = work / ("source" + suffix)
        with source.open("wb") as f:
            shutil.copyfileobj(video.file, f)
        if source.stat().st_size > 2_000_000_000:
            raise HTTPException(413, "Video is larger than 2 GB")
        total = media_duration(source)
        rows = transcribe(source)
        moments = choose_highlights(rows, total, clip_seconds)
        outputs = []
        for i, (a, b, excerpt) in enumerate(moments, 1):
            mp4 = work / f"clip_{i:02}.mp4"
            srt = work / f"clip_{i:02}.srt"
            if subtitles:
                make_srt(rows, a, b, srt)
            render_clip(source, mp4, a, b, srt if subtitles else None, vertical)
            outputs.append(mp4)
        manifest = {
            "source": video.filename, "duration_seconds": total,
            "clips": [{"file": p.name} for p in outputs],
            "transcript": rows
        }
        (work / "clipai_manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
        archive = work / "clipai_results.zip"
        with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as z:
            for p in outputs:
                z.write(p, p.name)
            z.write(work / "clipai_manifest.json", "clipai_manifest.json")
        return FileResponse(archive, media_type="application/zip", filename="clipai_results.zip")
    except HTTPException:
        raise
    except Exception as e:
        raise HTTPException(500, f"Processing failed: {str(e)}")
    finally:
        # FileResponse streams after endpoint returns; schedule cleanup is intentionally
        # omitted in this starter so the archive remains available during transfer.
        pass
