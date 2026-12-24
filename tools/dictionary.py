#!/usr/bin/env python3
"""Packs Open English WordNet (en-word.net, the JSON edition) into the reader's dictionary.

Usage: tools/dictionary.py <folder with the unpacked .json files> app/src/main/assets/reader/words.dict
The format is described in reader/Dictionary.kt, which reads it.
"""
import glob
import json
import os
import struct
import sys
import unicodedata
import zlib

PER_BLOCK = 100
MOST_SENSES = 6
POS = {"n": "noun", "v": "verb", "a": "adjective", "s": "adjective", "r": "adverb"}

source, target = sys.argv[1:3]


def fold(word):
    return "".join(c for c in unicodedata.normalize("NFD", word.lower().replace("’", "'")) if not unicodedata.combining(c))


words, meanings, forms = {}, {}, {}
for path in glob.glob(source + "/*.json"):
    name = os.path.basename(path)
    data = json.load(open(path, encoding="utf-8"))
    if name.startswith("entries"):
        for word, kinds in data.items():
            words.setdefault(fold(word), []).append((word, kinds))
            for kind in kinds.values():
                for form in kind.get("form", []):
                    forms.setdefault(fold(form), set()).add(word)
    elif name != "frames.json":
        meanings.update(data)


def clean(text):
    return " ".join(text.split())


def sense(word, one):
    meaning = meanings[one["synset"]]
    example = (meaning.get("example") or [""])[0]
    if isinstance(example, dict):
        example = example.get("text", "")
    similar = [m for m in meaning.get("members", []) if m.lower() != word.lower()][:4]
    return "\x1d".join([clean(meaning["definition"][0]), clean(example).strip('"“”'), ", ".join(similar)])


entries = []
for key in set(words) | set(forms):
    groups = []
    for word, kinds in sorted(words.get(key, []), key=lambda w: (w[0] != w[0].lower(), w[0])):
        for kind, data in kinds.items():
            sound = (data.get("pronunciation") or [{}])[0].get("value", "")
            senses = [sense(word, s) for s in data["sense"][:MOST_SENSES]]
            groups.append("\x1f".join([POS[kind[0]], sound, word, *senses]))
    for base in sorted(forms.get(key, [])):
        if fold(base) != key:
            groups.append("\x1f".join(["=", "", base]))
    if groups:
        entries.append(key + "\x1e" + "\x1e".join(groups))
# The order of Java's strings, which compare by 16-bit units.
entries.sort(key=lambda e: e.split("\x1e", 1)[0].encode("utf-16-be"))

blocks, index = [], []
for i in range(0, len(entries), PER_BLOCK):
    first = entries[i].split("\x1e", 1)[0].encode()
    packed = zlib.compress("\n".join(entries[i:i + PER_BLOCK]).encode(), 9)
    index.append((first, len(packed)))
    blocks.append(packed)
with open(target, "wb") as out:
    head = b"".join(struct.pack(">H", len(first)) + first + struct.pack(">I", size) for first, size in index)
    out.write(b"NLD1" + struct.pack(">II", len(head), len(index)) + head + b"".join(blocks))
print(len(entries), "entries,", os.path.getsize(target), "bytes")
