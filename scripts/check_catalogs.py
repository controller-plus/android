#!/usr/bin/env python3
"""Check the app's translation catalogs. Standard library only.

Usage: python3 scripts/check_catalogs.py [LOCALES_CONFIG_XML] [CATALOG_FOLDER]

Every non-English locale in locales_config.xml needs a cp-<tag>.json in the
catalog folder. Each catalog must be a flat JSON object with no duplicate keys,
every value a nonempty string carrying the same {0}, {1}... placeholders (with
the same counts) as its English key, and all catalogs must share one key set.
English is the source text in code and has no catalog. Every literal tr("...")
in the app's Kotlin sources must be a catalog key, so no word reaches a reader in
English by mistake. No value may put a vowel sign on an independent vowel
(Marathi U+0905 U+0945 for U+0972): Android draws a dotted circle there.
Android shows its own permission prompts, so there are no
localized permission strings to check.
Exits 1 and lists each problem when anything fails.
"""
import json
import re
import sys
import xml.etree.ElementTree as ET
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CONFIG = ROOT / "app/src/main/res/xml/locales_config.xml"
FOLDER = ROOT / "app/src/main/assets/Localization"
ANDROID_NAME = "{http://schemas.android.com/apk/res/android}name"
PLACEHOLDER = re.compile(r"\{(\d+)\}")


# An independent vowel letter never takes a vowel sign: Unicode gives the one letter instead (Marathi writes U+0972,
# not U+0905 U+0945), and HarfBuzz, which Android and Chrome draw text with, puts a dotted circle in that gap.
INDIC_BLOCKS = range(0x0900, 0x0D80, 0x80)


def vowel_sign_on_vowel(text):
    """The first independent vowel directly followed by a vowel sign, as code points, or None. (With a joiner between
    them, as in U+0905 U+200D U+0945, the pair draws as one letter everywhere.)"""
    for i, ch in enumerate(text[:-1]):
        block = ord(ch) & ~0x7F
        if block not in INDIC_BLOCKS:
            continue
        o = ord(ch) - block
        if not (0x04 <= o <= 0x14 or o in (0x60, 0x61) or (block == 0x0900 and 0x72 <= o <= 0x77)):
            continue
        j = i + 1
        s = ord(text[j]) - block
        if 0 <= s < 0x80 and ((0x3A <= s <= 0x4C and s not in (0x3C, 0x3D)) or s in (0x55, 0x56, 0x57, 0x62, 0x63)
                              or (block == 0x0900 and s in (0x4E, 0x4F))):
            return " ".join(f"U+{ord(c):04X}" for c in text[i:j + 1])
    return None


def declared(config):
    tags = [e.get(ANDROID_NAME) for e in ET.parse(config).getroot().iter("locale")]
    return [t for t in tags if t and t != "en"]


def load(path, problems):
    def pairs(items):
        seen = Counter(k for k, _ in items)
        for key, n in seen.items():
            if n > 1:
                problems.append(f"{path.name}: duplicate key {key!r}")
        return dict(items)

    try:
        data = json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=pairs)
    except (OSError, ValueError) as e:
        problems.append(f"{path.name}: unreadable ({e})")
        return None
    if not isinstance(data, dict):
        problems.append(f"{path.name}: not a JSON object")
        return None
    for key, value in data.items():
        if not isinstance(value, str) or not value.strip():
            problems.append(f"{path.name}: empty or non-string value for {key!r}")
        elif Counter(PLACEHOLDER.findall(key)) != Counter(PLACEHOLDER.findall(value)):
            problems.append(f"{path.name}: placeholders differ from English in {key!r}")
        elif seq := vowel_sign_on_vowel(value):
            problems.append(f"{path.name}: {key!r} puts a vowel sign on an independent vowel ({seq}); "
                            "write the one letter (Marathi: U+0972), or Android draws a dotted circle there")
    return data


SOURCES = ROOT / "app/src/main/java"
TR_LITERAL = re.compile(r'(?<![A-Za-z0-9_.])tr\(\s*"((?:[^"\\\n]|\\.)*)"\s*[,)]')


def kotlin_text(raw):
    """A Kotlin string literal's text with its escapes read; None when it interpolates a value."""
    if re.search(r'(?<!\\)\$[A-Za-z_{]', raw):
        return None
    out, i = [], 0
    while i < len(raw):
        c = raw[i]
        if c == "\\" and i + 1 < len(raw):
            n = raw[i + 1]
            if n == "u":
                out.append(chr(int(raw[i + 2:i + 6], 16)))
                i += 6
                continue
            out.append({"n": "\n", "t": "\t", "r": "\r", "b": "\b"}.get(n, n))
            i += 2
            continue
        out.append(c)
        i += 1
    return "".join(out)


def untranslated(sources, keys):
    """Literal tr("...") texts in the Kotlin sources that no catalog has: {text: [file:line]}."""
    found = {}
    for path in sorted(sources.rglob("*.kt")):
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            if line.lstrip().startswith(("//", "*", "/*")):
                continue
            for match in TR_LITERAL.finditer(line):
                text = kotlin_text(match.group(1))
                if text and text not in keys:
                    found.setdefault(text, []).append(f"{path.relative_to(sources)}:{number}")
    return found


def check(config, folder):
    problems = []
    tags = declared(config)
    if not tags:
        problems.append(f"{config}: no non-English locales declared")
    catalogs = {}
    for tag in tags:
        path = folder / f"cp-{tag}.json"
        if not path.is_file():
            problems.append(f"missing {path.name} for declared locale {tag}")
            continue
        data = load(path, problems)
        if data is not None:
            catalogs[tag] = data
    for extra in sorted(set(p.name for p in folder.glob("cp-*.json")) - {f"cp-{t}.json" for t in tags}):
        problems.append(f"{extra}: not declared in {config.name}")
    if catalogs:
        union = set().union(*catalogs.values())
        for tag, data in catalogs.items():
            missing = sorted(union - set(data))
            if missing:
                problems.append(f"cp-{tag}.json: {len(missing)} keys missing, first {missing[0]!r}")
        if SOURCES.is_dir():
            for text, places in untranslated(SOURCES, union).items():
                problems.append(f"{places[0]}: tr({text!r}) has no catalog entry")
    return tags, catalogs, problems


def main(argv):
    config = Path(argv[1]) if len(argv) > 1 else CONFIG
    folder = Path(argv[2]) if len(argv) > 2 else FOLDER
    tags, catalogs, problems = check(config, folder)
    for p in problems:
        print(p)
    keys = len(next(iter(catalogs.values()))) if catalogs else 0
    print(f"{len(tags)} declared locales, {len(catalogs)} catalogs read, {keys} keys, {len(problems)} problems")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
