#!/usr/bin/env python3
"""
Batch sentence audio generator using Gemini AI TTS API (or gTTS/edge-tts fallback).

Reads practice sentences from `shared/data/source/cloze_cards.csv`, generates
compressed sentence audio files in `app/src/main/assets/audio/`, and updates
`app/src/main/assets/audio/audio_index.json`.

Usage:
  # Generate English sentence audio (default):
  $env:GEMINI_API_KEY="AIzaSy..."
  py -3 tools/batch_generate_sentences.py --lang en --limit 200 --provider gemini

  # Install gTTS fallback:
  py -3 -m pip install gTTS
"""

import argparse
import base64
import csv
import json
import os
import re
import sys
import time
import urllib.request
import urllib.error

PROJECT_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
CSV_PATH = os.path.join(PROJECT_ROOT, "shared", "data", "source", "cloze_cards.csv")
AUDIO_DIR = os.path.join(PROJECT_ROOT, "app", "src", "main", "assets", "audio")
INDEX_PATH = os.path.join(AUDIO_DIR, "audio_index.json")

def load_audio_index():
    if os.path.exists(INDEX_PATH):
        try:
            with open(INDEX_PATH, "r", encoding="utf-8") as f:
                return json.load(f)
        except Exception:
            pass
    return {"tg": {}, "en": {}, "ru": {}, "entries": {}}

def save_audio_index(data):
    os.makedirs(AUDIO_DIR, exist_ok=True)
    with open(INDEX_PATH, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)

def clean_cloze_sentence(cloze_text):
    """Remove {{ }} cloze tags to get full clean sentence."""
    if not cloze_text:
        return ""
    cleaned = re.sub(r"\{\{(.*?)\}\}", r"\1", cloze_text)
    return cleaned.strip()

def generate_audio_gemini(text, lang, api_key, voice_name="Puck", max_retries=2):
    """Generate audio using Gemini API with AUDIO response modality."""
    # Try current Gemini models in sequence
    models_to_try = ["gemini-2.0-flash", "gemini-1.5-flash", "gemini-2.5-flash"]

    lang_names = {
        "tg": "Tajik",
        "en": "English",
        "ru": "Russian",
        "uz": "Uzbek"
    }
    lang_name = lang_names.get(lang, "English")
    prompt = f"Please read aloud clearly and naturally in {lang_name} for language learners: \"{text}\""

    for model_name in models_to_try:
        url = f"https://generativelanguage.googleapis.com/v1beta/models/{model_name}:generateContent?key={api_key}"

        payload = {
            "contents": [
                {
                    "parts": [{"text": prompt}]
                }
            ],
            "generationConfig": {
                "responseModalities": ["AUDIO"],
                "speechConfig": {
                    "voiceConfig": {
                        "prebuiltVoiceConfig": {
                            "voiceName": voice_name
                        }
                    }
                }
            }
        }

        for attempt in range(max_retries):
            req = urllib.request.Request(
                url,
                data=json.dumps(payload).encode("utf-8"),
                headers={"Content-Type": "application/json"}
            )

            try:
                with urllib.request.urlopen(req) as resp:
                    res_data = json.loads(resp.read().decode("utf-8"))
                    candidates = res_data.get("candidates", [])
                    if not candidates:
                        break
                    parts = candidates[0].get("content", {}).get("parts", [])
                    for part in parts:
                        inline_data = part.get("inlineData") or part.get("inline_data")
                        if inline_data and "data" in inline_data:
                            audio_bytes = base64.b64decode(inline_data["data"])
                            mime_type = inline_data.get("mimeType", inline_data.get("mime_type", ""))
                            ext = ".wav" if "wav" in mime_type else ".mp3"
                            return audio_bytes, ext
            except urllib.error.HTTPError as e:
                err_text = e.read().decode('utf-8', errors='ignore')
                if e.code == 429:
                    print(f"  Rate limit hit (429) on {model_name}, waiting 6s (attempt {attempt+1}/{max_retries})...")
                    time.sleep(6.0)
                else:
                    print(f"  Gemini API HTTP {e.code} on {model_name}: {err_text[:120]}")
                    break
            except Exception as e:
                print(f"  Gemini API Error on {model_name}: {e}")
                break

    return None, None

def generate_audio_gtts(text, lang):
    """Fallback generator using gTTS python library."""
    try:
        from gtts import gTTS
        import io
        gtts_lang = "en" if lang == "en" else ("ru" if lang == "ru" else "tg")
        tts = gTTS(text=text, lang=gtts_lang, slow=False)
        buf = io.BytesIO()
        tts.write_to_fp(buf)
        return buf.getvalue(), ".mp3"
    except ImportError:
        return None, None
    except Exception as e:
        print(f"gTTS Error: {e}")
        return None, None

def process_sentences(target_lang="en", limit=200, provider="gemini"):
    api_key = os.environ.get("GEMINI_API_KEY", "")
    if provider == "gemini" and not api_key:
        print("Warning: GEMINI_API_KEY environment variable is not set.")
        print("Falling back to gTTS provider if available.")
        provider = "gtts"

    if not os.path.exists(CSV_PATH):
        print(f"Error: Could not find sentence dataset at {CSV_PATH}")
        return

    os.makedirs(AUDIO_DIR, exist_ok=True)
    index_data = load_audio_index()

    count = 0
    with open(CSV_PATH, "r", encoding="utf-8") as f:
        reader = csv.DictReader(f)
        for row in reader:
            if count >= limit:
                break

            card_id = row.get("id", "").strip()
            entry_id = row.get("entry_id", "").strip()

            if target_lang == "en":
                sentence = clean_cloze_sentence(row.get("en_cloze", ""))
            elif target_lang == "ru":
                sentence = clean_cloze_sentence(row.get("ru_cloze", ""))
            else:
                sentence = row.get("tg_sentence", "").strip()

            if not sentence or not card_id:
                continue

            filename = f"{target_lang}_sentence_{card_id}.mp3"
            target_path = os.path.join(AUDIO_DIR, filename)
            rel_asset = f"audio/{filename}"

            # Skip if already generated
            if os.path.exists(target_path) and index_data.get(target_lang, {}).get(sentence.lower()) == rel_asset:
                print(f"[{count+1}/{limit}] Skipping existing: {sentence}")
                count += 1
                continue

            print(f"[{count+1}/{limit}] Generating {target_lang.upper()} audio for: '{sentence}'...")
            audio_bytes, ext = None, None

            if provider == "gemini" and api_key:
                audio_bytes, ext = generate_audio_gemini(sentence, target_lang, api_key)

            if not audio_bytes:
                audio_bytes, ext = generate_audio_gtts(sentence, target_lang)
                if audio_bytes:
                    print("  Generated using gTTS fallback.")

            if audio_bytes:
                if ext and not filename.endswith(ext):
                    filename = f"{target_lang}_sentence_{card_id}{ext}"
                    target_path = os.path.join(AUDIO_DIR, filename)
                    rel_asset = f"audio/{filename}"

                with open(target_path, "wb") as out_file:
                    out_file.write(audio_bytes)

                # Update index
                index_data.setdefault(target_lang, {})[sentence.lower()] = rel_asset
                if entry_id:
                    index_data.setdefault("entries", {})[str(entry_id)] = rel_asset

                save_audio_index(index_data)
                print(f"  Saved -> {rel_asset}")
                count += 1
                time.sleep(3.0 if provider == "gemini" and api_key else 0.1)
            else:
                print(f"  Failed to generate audio for: '{sentence}'. (Tip: run 'py -3 -m pip install gTTS' for instant offline fallback)")

    print(f"\nBatch sentence generation completed for {target_lang.upper()}. {count} audio items indexed in {INDEX_PATH}")

def main():
    parser = argparse.ArgumentParser(description="Batch generate English/Tajik/Russian sentence audio using Gemini TTS")
    parser.add_argument("--lang", choices=["en", "tg", "ru"], default="en", help="Target audio language (default: en)")
    parser.add_argument("--limit", type=int, default=200, help="Number of sentences to generate (default: 200)")
    parser.add_argument("--provider", choices=["gemini", "gtts"], default="gemini", help="Audio TTS provider")
    args = parser.parse_args()

    process_sentences(target_lang=args.lang, limit=args.limit, provider=args.provider)

if __name__ == "__main__":
    main()
