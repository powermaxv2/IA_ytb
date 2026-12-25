#!/usr/bin/env python3
"""Builds app/src/main/assets/words/{fr,en,es}.txt, the word lists of « Jeux de lettres ».

usage: build_words.py <folder holding the unpacked npm packages>

Sources: an-array-of-french-words, an-array-of-english-words and an-array-of-spanish-words 2.0.0 (npm, MIT), as
<folder>/<name>/package/index.json. The accents are dropped, as on the letter tiles; only words of 2 to 15 letters stay.

Format (read by core/words/WordList.kt): the sorted words, each written as the number of letters shared with the word
before (one digit, 9 at most) followed by its other letters. "ñ", a letter of its own in Spanish, is written "{".
"""
import json
import pathlib
import re
import sys
import unicodedata

LANGUAGES = {"fr": "french", "en": "english", "es": "spanish"}
WORD = re.compile(r"[a-z{]{2,15}")

# The French list lacks a few common words, and holds units and abbreviations (kg, cm, cf).
FRENCH_EXTRA = """
aa aas ay ays ba be bes da ka kas om oms qi qis ud ve wu web webs blog blogs blogueur blogueurs blogueuse blogueuses selfie selfies
tweet tweets tweeter wifi smartphone smartphones youtubeur youtubeurs youtubeuse youtubeuses covid emoji emojis kebab kebabs
""".split()
NO_VOWEL_KEPT = {"brr", "brrr", "grr", "hmm", "pff", "pfft", "psitt", "psst", "pst"}


def fold(word: str, language: str) -> str:
    word = word.lower().replace("œ", "oe").replace("æ", "ae")
    if language == "es":
        word = unicodedata.normalize("NFC", word).replace("ñ", "{")
    return "".join(c for c in unicodedata.normalize("NFD", word) if not unicodedata.combining(c))


def words(folder: pathlib.Path, language: str) -> list:
    source = folder / f"an-array-of-{LANGUAGES[language]}-words" / "package" / "index.json"
    found = {fold(w, language) for w in json.loads(source.read_text("utf-8"))}
    if language == "fr":
        found = {w for w in found if w in NO_VOWEL_KEPT or re.search("[aeiouy]", w)} | set(FRENCH_EXTRA)
    return sorted(w for w in found if WORD.fullmatch(w))


def pack(sorted_words: list) -> str:
    out, before = [], ""
    for word in sorted_words:
        shared = 0
        while shared < min(len(before), len(word), 9) and before[shared] == word[shared]:
            shared += 1
        out.append(f"{shared}{word[shared:]}")
        before = word
    return "".join(out)


def main() -> None:
    folder = pathlib.Path(sys.argv[1])
    target = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/words"
    target.mkdir(parents=True, exist_ok=True)
    for language in LANGUAGES:
        found = words(folder, language)
        (target / f"{language}.txt").write_text(pack(found), "ascii")
        print(language, len(found))


if __name__ == "__main__":
    main()
