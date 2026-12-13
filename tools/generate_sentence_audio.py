#!/usr/bin/env python3
"""
Generate pre-bundled sentence audio files for Tajik, English, and Russian practice items.

Reads target sentences or entry IDs, synthesizes audio files into `app/src/main/assets/audio/`,
and builds `app/src/main/assets/audio/audio_index.json`.

Usage:
  python tools/generate_sentence_audio.py --lang tg --text "Бо овози баст гап занед." --output tg_sentence_1.mp3
"""

import argparse
import json
import os
import sys

AUDIO_DIR = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "audio")
INDEX_PATH = os.path.join(AUDIO_DIR, "audio_index.json")

def load_index():
    if os.path.exists(INDEX_PATH):
        try:
            with open(INDEX_PATH, "r", encoding="utf-8") as f:
                return json.load(f)
        except Exception as e:
            print(f"Warning: Failed to parse index ({e}), creating fresh index.")
    return {"tg": {}, "en": {}, "ru": {}, "entries": {}}

def save_index(index_data):
    os.makedirs(AUDIO_DIR, exist_ok=True)
    with open(INDEX_PATH, "w", encoding="utf-8") as f:
        json.dump(index_data, f, ensure_ascii=False, indent=2)
    print(f"Updated audio index at {INDEX_PATH}")

def register_audio(lang, text, filename, entry_id=None):
    index_data = load_index()
    rel_path = f"audio/{filename}"
    if lang in index_data:
        index_data[lang][text.strip().lower()] = rel_path
    if entry_id:
        index_data["entries"][str(entry_id)] = rel_path
    save_index(index_data)

def main():
    parser = argparse.ArgumentParser(description="Register pre-bundled sentence audio")
    parser.add_argument("--lang", choices=["tg", "en", "ru", "uz"], help="Language code")
    parser.add_argument("--text", help="Sentence or phrase text")
    parser.add_argument("--entry-id", type=int, help="Optional entry ID")
    parser.add_argument("--filename", help="Audio filename inside assets/audio/")
    args = parser.parse_args()

    if args.lang and args.text and args.filename:
        register_audio(args.lang, args.text, args.filename, args.entry_id)
        print(f"Registered '{args.text}' ({args.lang}) -> {args.filename}")
    else:
        print("Sentence Audio Generator Tool initialized.")
        print(f"Audio directory: {os.path.abspath(AUDIO_DIR)}")
        print(f"Index path: {os.path.abspath(INDEX_PATH)}")

if __name__ == "__main__":
    main()
