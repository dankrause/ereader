#!/usr/bin/env python3
"""Makes the reader's own fonts from the variable ones of Google Fonts (github.com/google/fonts, folder ofl).

Android 4.4 can't use variable fonts, so each style becomes a file of its own, with only the letters European languages
need. Usage: tools/fonts.py <folder with the downloaded .ttf files> app/src/main/assets/reader/fonts
"""
import os
import sys

from fontTools.subset import Options, Subsetter
from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont

LETTERS = [*range(0x20, 0x250), *range(0x2B0, 0x400), *range(0x400, 0x460), *range(0x1E00, 0x2000), *range(0x2000, 0x2070),
           *range(0x2070, 0x20D0), *range(0x2100, 0x2200), *range(0x2200, 0x2270), *range(0x25A0, 0x2670), *range(0xFB00, 0xFB07)]

source, target = sys.argv[1:3]
os.makedirs(target, exist_ok=True)
for name in ["Literata", "Bitter", "EBGaramond", "Merriweather", "Atkinson"]:
    for style, italic, weight in [("Regular", "", 400), ("Bold", "", 700), ("Italic", "-Italic", 400), ("BoldItalic", "-Italic", 700)]:
        variable = os.path.join(source, f"{name}{italic}.ttf")
        ready = os.path.join(source, f"{name}-{style}.ttf")
        if name == "Atkinson":
            font = TTFont(ready)
        else:
            font = TTFont(variable)
            wanted = {"wght": weight, "opsz": 14, "wdth": 100}
            axes = {a.axisTag: a for a in font["fvar"].axes}
            limits = {tag: min(max(wanted[tag], a.minValue), a.maxValue) for tag, a in axes.items()}
            font = instantiateVariableFont(font, limits)
        options = Options()
        # 4.4 draws no ligatures or small capitals by itself, and has no use for the names of the letters.
        options.layout_features = ["kern", "liga", "mark", "mkmk", "ccmp", "locl"]
        options.glyph_names = False
        options.notdef_outline = True
        subsetter = Subsetter(options)
        subsetter.populate(unicodes=LETTERS)
        subsetter.subset(font)
        font.save(os.path.join(target, f"{name}-{style}.ttf"))
        print(name, style, os.path.getsize(os.path.join(target, f"{name}-{style}.ttf")))
