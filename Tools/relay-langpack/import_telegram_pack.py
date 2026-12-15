#!/usr/bin/env python3
"""Turn Telegram's official Android language pack into the pack Relay bundles (docs/relay/LOCALIZATION.md).

    python3 -I Tools/relay-langpack/import_telegram_pack.py --pack <android_ru_vNNN.xml> --lang ru --version NNN

Reads the export of translations.telegram.org (https://translations.telegram.org/<lang>/android/export, the same
strings Telegram's servers send as langpack.getLangPack), keeps what this build can use and writes
TMessagesProj/src/main/relay-langpacks/values-<lang>/strings.xml, which TelegramStringsTask turns into
assets/localization_<lang>.bin together with res/values-<lang>/strings.xml. Next to it, <lang>-import-report.txt lists
every key left out and why.

A key is kept when
  - English (res/values/strings.xml of this tree) has it; a plural form (_zero/_one/_two/_few/_many/_other) needs
    only its base key to be a plural in English, so Russian keeps _few and _many;
  - its format arguments fit English's: no argument index English doesn't pass, and the same conversion for each
    index (%1$d stays a number, %2$s a string); an argument the translation leaves out is fine (Telegram does that,
    "один участник");
  - Relay did not rewrite the English text. Where Relay's English is upstream's with "Telegram" replaced by "Relay",
    the translation gets the same replacement; any other change drops the key, and Relay's own Russian
    (res/values-<lang>/strings.xml) or English shows instead. A translation that names Telegram where English
    doesn't ("Telegram вычисляет размер кэша...") says Relay too.
Values are copied as they are written in the export (escapes, CDATA), so TelegramStringsTask reads them exactly as
it reads Telegram's own strings.xml files.
"""

import argparse
import collections
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
EN_PATH = "TMessagesProj/src/main/res/values/strings.xml"
UPSTREAM_TAG = "upstream-13.2.2-7303"
PLURAL_FORMS = ("zero", "one", "two", "few", "many", "other")
STRING_RAW = re.compile(r'<string\s+name="([^"]+)"[^>]*?(?:/>|>(.*?)</string>)', re.S)
FORMAT = re.compile(r"%(?:(\d+)\$)?[-#+ 0,(]*\d*(?:\.\d+)?([a-zA-Z%])")


def raw_strings(text):
    """name -> the element's inner XML as written (first definition wins, like aapt's duplicate check)."""
    out = collections.OrderedDict()
    for m in STRING_RAW.finditer(text):
        out.setdefault(m.group(1), m.group(2) or "")
    return out


def parsed_strings(text):
    """name -> value as TelegramStringsTask reads it (XML text, then its escape normalisation)."""
    out = {}
    for el in ET.fromstring(text.encode("utf-8")).iter("string"):
        v = "".join(el.itertext())
        out.setdefault(el.get("name"), v.replace("\\n", "\n").replace("\\", ""))
    return out


def format_args(value):
    """{index: conversion} of a format string; None when it repeats an index with two conversions."""
    args = {}
    seq = 0
    for m in FORMAT.finditer(value):
        conv = m.group(2)
        if conv == "%" or conv == "n":
            continue
        if m.group(1):
            idx = int(m.group(1))
        else:
            seq += 1
            idx = seq
        conv = conv.lower()
        if conv in "xo":
            conv = "d"
        if conv in "eg":
            conv = "f"
        if args.get(idx, conv) != conv:
            return None
        args[idx] = conv
    return args


def plural_base(name, en_bases):
    i = name.rfind("_")
    if i > 0 and name[i + 1:] in PLURAL_FORMS and name[:i] in en_bases:
        return name[:i]
    return None


def escape_like_android(value):
    """A plain value written into strings.xml the way Telegram's files write it."""
    v = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    return v.replace("\n", "\\n").replace("'", "\\'").replace('"', '\\"')


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--pack", required=True)
    ap.add_argument("--lang", default="ru")
    ap.add_argument("--version", default="", help="the pack's version (android_<lang>_v<version>.xml)")
    ap.add_argument("--source", default="", help="where the pack came from, for the header")
    args = ap.parse_args()

    pack_text = open(args.pack, encoding="utf-8").read()
    en_text = open(os.path.join(ROOT, EN_PATH), encoding="utf-8").read()
    up_text = subprocess.run(["git", "-C", ROOT, "show", "%s:%s" % (UPSTREAM_TAG, EN_PATH)],
                             check=True, capture_output=True, text=True).stdout

    pack_raw = raw_strings(pack_text)
    pack_val = parsed_strings(pack_text)
    en = parsed_strings(en_text)
    up = parsed_strings(up_text)

    en_bases = collections.defaultdict(list)
    for name in en:
        i = name.rfind("_")
        if i > 0 and name[i + 1:] in PLURAL_FORMS:
            en_bases[name[:i]].append(name)

    def en_args(name, base):
        if base is None:
            return format_args(en[name])
        merged = {}
        for form in en_bases[base]:
            fa = format_args(en[form])
            if fa is None:
                return None
            for k, v in fa.items():
                if merged.get(k, v) != v:
                    return None
                merged[k] = v
        return merged

    def relay_changed(name, base):
        """None: unchanged; 'rebrand': Telegram→Relay only; 'rewritten': anything else."""
        names = [name] if base is None else en_bases[base]
        kinds = set()
        for n in names:
            if n not in up:
                kinds.add("rewritten")  # a key upstream doesn't have: Relay's own
            elif en[n] != up[n]:
                kinds.add("rebrand" if up[n].replace("Telegram", "Relay") == en[n] else "rewritten")
        if "rewritten" in kinds:
            return "rewritten"
        return "rebrand" if kinds else None

    def en_text_of(name, base):
        return " ".join(en[n] for n in ([name] if base is None else en_bases[base]) if n in en)

    kept = collections.OrderedDict()
    dropped = []
    rebranded = []
    named = []  # the translation names Telegram where English doesn't ("Telegram вычисляет размер кэша...")
    missing_args = 0
    for name, raw in pack_raw.items():
        base = plural_base(name, en_bases)  # a plural form is checked against all of English's forms
        if name not in en:
            if base is None:
                dropped.append((name, "not in this build's English"))
                continue
        value = pack_val.get(name, "")
        ra = format_args(value)
        ea = en_args(name, base)
        if ra is None or ea is None:
            dropped.append((name, "format arguments repeat an index with two conversions"))
            continue
        extra = sorted(k for k in ra if k not in ea)
        if extra:
            dropped.append((name, "argument(s) %s that English does not pass" % ",".join("%%%d" % k for k in extra)))
            continue
        bad = sorted(k for k in ra if ra[k] != ea[k])
        if bad:
            dropped.append((name, "argument(s) %s: %s where English has %s" % (
                ",".join("%%%d" % k for k in bad), "/".join(ra[k] for k in bad), "/".join(ea[k] for k in bad))))
            continue
        if len(ra) < len(ea):
            missing_args += 1
        change = relay_changed(name, base)
        if change == "rewritten":
            dropped.append((name, "Relay rewrote the English text"))
            continue
        if change == "rebrand" or ("Telegram" in raw and "Telegram" not in en_text_of(name, base)):
            if "Telegram" in raw:
                raw = raw.replace("Telegram", "Relay")
                (rebranded if change == "rebrand" else named).append(name)
        kept[name] = raw

    out_dir = os.path.join(ROOT, "TMessagesProj/src/main/relay-langpacks", "values-" + args.lang)
    os.makedirs(out_dir, exist_ok=True)
    with open(os.path.join(out_dir, "strings.xml"), "w", encoding="utf-8") as f:
        f.write('<?xml version="1.0" encoding="utf-8"?>\n')
        f.write("<!-- GENERATED by Tools/relay-langpack/import_telegram_pack.py, do not edit (docs/relay/LOCALIZATION.md).\n")
        f.write("     Telegram's official %s pack for Android%s%s: %d of %d keys kept. -->\n" % (
            args.lang, (" v" + args.version) if args.version else "", (", " + args.source) if args.source else "",
            len(kept), len(pack_raw)))
        f.write("<resources>\n")
        for name, raw in kept.items():
            f.write('    <string name="%s">%s</string>\n' % (name, raw))
        f.write("</resources>\n")

    def reason_kind(r):
        if "does not pass" in r:
            return "format argument English does not pass"
        if r.startswith("argument"):
            return "format argument of another type than English's"
        return r
    reasons = collections.Counter(reason_kind(r) for _, r in dropped)
    en_plain = [n for n in en if not plural_base(n, en_bases) or n in en_bases]
    covered = sum(1 for n in en if n in kept or (plural_base(n, en_bases) and any(
        k in kept for k in (plural_base(n, en_bases) + "_" + f for f in PLURAL_FORMS))))
    with open(os.path.join(os.path.dirname(out_dir), "%s-import-report.txt" % args.lang), "w", encoding="utf-8") as f:
        f.write("Telegram %s pack%s → Relay, by Tools/relay-langpack/import_telegram_pack.py\n" % (
            args.lang, (" v" + args.version) if args.version else ""))
        f.write("pack keys: %d\nkept: %d (Telegram→Relay in %d as Relay's English, in %d more where only the translation names Telegram; "
                "%d leave out an argument English passes)\n" % (len(pack_raw), len(kept), len(rebranded), len(named), missing_args))
        f.write("English keys of this build: %d, translated by the pack: %d\n" % (len(en), covered))
        f.write("dropped: %d\n" % len(dropped))
        for reason, n in reasons.most_common():
            f.write("  %5d  %s\n" % (n, reason))
        f.write("\nrebranded (Telegram → Relay, as Relay's English):\n")
        for name in rebranded:
            f.write("  %s\n" % name)
        f.write("\nTelegram → Relay where the translation names Telegram and English doesn't:\n")
        for name in named:
            f.write("  %s\n" % name)
        f.write("\ndropped:\n")
        for name, reason in dropped:
            if reason != "not in this build's English":
                f.write("  %s\t%s\n" % (name, reason))
        f.write("\nnot in this build's English: %d keys (newer or other-platform strings), not listed\n" %
                sum(1 for _, r in dropped if r == "not in this build's English"))
    print("kept %d of %d, dropped %d, rebranded %d+%d; English keys translated: %d of %d" % (
        len(kept), len(pack_raw), len(dropped), len(rebranded), len(named), covered, len(en)))
    for reason, n in reasons.most_common():
        print("  %5d  %s" % (n, reason))
    return 0


if __name__ == "__main__":
    sys.exit(main())
