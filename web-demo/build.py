#!/usr/bin/env python3
"""Builds lessphone-demo.html: the app's real screens and rules, compiled for the browser, in a simulated phone.

Nothing in the app is changed. Its source files are copied to gen/ with only their imports pointed at the
stand-ins for Android in src/. Run again after the app changes:  python3 build.py
With --fast it skips making the result small, with --page it only puts page.html around the last build.
"""
import base64, gzip, os, re, shutil, subprocess, sys
import xml.etree.ElementTree as ET
from pathlib import Path

here = Path(__file__).resolve().parent
main = here.parent / "app/src/main"
code = main / "java/app/lessphone"
gen = here / "gen"

# ---- 1. The app's own code ----
FILES = [p for d in ("core", "ui") for p in sorted((code / d).glob("*.kt")) if p.name != "HomeInfo.kt"] + [code / "data/PrefsFormat.kt"]
LAYOUT = "androidx.compose.foundation.layout."
REDIRECT = {  # The size of bars and keyboard comes from the simulated phone, not from the browser window.
    LAYOUT + n: "shim." + n for n in (
        "navigationBars", "navigationBarsPadding", "imePadding", "imeAnimationTarget", "safeDrawing", "statusBarsIgnoringVisibility")
} | {"androidx.compose.foundation.text.BasicTextField": "shim.BasicTextField", "androidx.compose.ui.text.font.Font": "shim.Font"}

def once(text, old, new, where):
    assert text.count(old) == 1, f"{where}: expected exactly one {old!r}, found {text.count(old)}. Update build.py."
    return text.replace(old, new)

def copy_code():
    shutil.rmtree(gen, ignore_errors=True)
    for path in FILES:
        text = path.read_text()
        for old, new in REDIRECT.items():
            text = re.sub(rf"^import {re.escape(old)}$", f"import {new}", text, flags=re.M)
        text = re.sub(r"^(package .*)$", r"\1\n\nimport shim.*", text, count=1, flags=re.M)
        if path.name == "LauncherRoot.kt":
            # Lets the tour see and open pages. The screens themselves stay as they are.
            text = once(text, "    fun options(app: AppItem) {", """    androidx.compose.runtime.SideEffect {
        demo.Hooks.page = { layers.lastOrNull()?.let { if (it is Layer.Ask) "Ask" else if (it is Layer.CustomTime) "CustomTime" else if (it is Layer.WaitLoosen) "WaitLoosen" else it.toString() } ?: if (panes.open) "List" else "" }
        demo.Hooks.folder = { unfolded.orEmpty() }
        demo.Hooks.clear = { layers.clear(); unfolded = null; panes.snapHome() }
        demo.Hooks.open = { layers.clear(); layers.add(Layer.Settings); it.forEach { name -> go(SettingsTarget.valueOf(name)) } }
        demo.Hooks.menu = { id -> layers.clear(); catalog.find(id)?.let { layers.add(if (it.inside != null) Layer.FolderOptions(it.id) else Layer.Menu(it, host.shortcuts(it.entry))) } }
        demo.Hooks.list = { keyboard -> layers.clear(); panes.openWith(keyboard) }
    }

    fun options(app: AppItem) {""", path.name)
        out = gen / path.relative_to(code)
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_text(text)

# ---- 2. Its words, icons and font ----
def unescape(s):
    s = re.sub(r"\s+", " ", s or "").strip()
    if len(s) > 1 and s[0] == s[-1] == '"': s = s[1:-1]
    return re.sub(r"\\(u[0-9a-fA-F]{4}|.)", lambda m: chr(int(m[1][1:], 16)) if len(m[1]) == 5 else {"n": "\n", "t": "\t"}.get(m[1], m[1]), s)

def kt(s): return '"' + s.replace("\\", "\\\\").replace('"', '\\"').replace("\n", "\\n").replace("$", "\\$") + '"'

def resources():
    langs, names, plurals = {}, [], []
    for lang in ("en", "es", "pt", "de", "fr"):
        root = ET.parse(main / ("res/values" + ("" if lang == "en" else "-" + lang)) / "strings.xml").getroot()
        langs[lang] = (
            {e.get("name"): unescape("".join(e.itertext())) for e in root.iter("string")},
            {e.get("name"): {i.get("quantity"): unescape("".join(i.itertext())) for i in e} for e in root.iter("plurals")},
        )
    names, plurals = list(langs["en"][0]), list(langs["en"][1])
    icons = sorted(p for p in (main / "res/drawable").glob("ic_*.xml") if "launcher" not in p.name)
    a = "{http://schemas.android.com/apk/res/android}"
    out = ["package app.lessphone", "", "object R {", "    object string {"]
    out += [f"        const val {n} = {i}" for i, n in enumerate(names)] + ["    }", "    object plurals {"]
    out += [f"        const val {n} = {i}" for i, n in enumerate(plurals)] + ["    }", "    object font { const val figtree = 0 }", "    object drawable {"]
    out += [f"        const val {p.stem} = {i}" for i, p in enumerate(icons)] + ["    }", "}", ""]
    props = (here.parent / "gradle.properties").read_text()
    version = re.search(r"lessphone\.versionName=(.*)", props)[1].strip()
    version_code = int(re.search(r"lessphone\.versionCode=(\d+)", props)[1])
    out += [f'object BuildConfig {{ const val VERSION_NAME = "{version}"; const val VERSION_CODE: Int = {version_code} }}']
    (gen / "R.kt").write_text("\n".join(out))
    out = ["package app.lessphone", ""]
    for lang, (strings, many) in langs.items():
        out += [f"internal val strings_{lang}: Array<String?> = arrayOf("] + [f"    {kt(strings[n]) if n in strings else 'null'}," for n in names] + [")"]
        out += [f"internal val plurals_{lang}: Array<Map<String, String>?> = arrayOf("]
        out += ["    " + ("mapOf(" + ", ".join(f'"{q}" to {kt(t)}' for q, t in many[n].items()) + ")" if n in many else "null") + "," for n in plurals] + [")"]
    out += ["class Icon(val width: Float, val paths: List<String>)", "internal val icons = listOf("]
    for p in icons:
        ps = list(ET.parse(p).getroot().iter("path"))
        sw = ps[0].get(a + 'strokeWidth') or '1.75'
        out += [f"    Icon({sw}f, listOf(" + ", ".join(kt(e.get(a + "pathData")) for e in ps) + ")),"]
    out += [")"]
    font = (main / "res/font/figtree.ttf").read_bytes()
    # Strings have a limit in the compiler, so the font travels in the page and is handed over at the start.
    (gen / "Words.kt").write_text("\n".join(out))
    licence = (main / "assets/licenses/figtree-OFL.txt").read_text()
    (gen / "Licence.kt").write_text("package app.lessphone\n\ninternal val figtreeLicence = " + kt(licence) + "\n")
    return font

# ---- 3. One page that needs nothing else ----
def bundle(font):
    dist = here / "build/dist/wasmJs" / ("developmentExecutable" if "--fast" in sys.argv else "productionExecutable")
    pack = lambda b: base64.b64encode(gzip.compress(b, 9, mtime=0)).decode()
    page = (here / "page.html").read_text()
    page = page.replace("/*{{FONT_CSS}}*/", "@font-face{font-family:Figtree;font-weight:300 900;src:url(data:font/ttf;base64," + base64.b64encode(font).decode() + ")}")
    tail_call_re = re.compile(
        r'\(\.\.\.([a-zA-Z_$][\w$]*)\)=>\(([a-zA-Z_$][\w$]*=[a-zA-Z_$][\w$]*\._\.[a-zA-Z_$][\w$]*)\)\(\.\.\.\1\)'
    )
    js_text = (dist / "lessphone.js").read_text()
    js_patched = tail_call_re.sub(r'(...\1)=>{try{return(\2)(...\1)}catch(e){throw e}}', js_text).encode()
    data = [("lessphone.js", js_patched)] + [(p.name, p.read_bytes()) for p in sorted(dist.glob("*.wasm"))]
    blobs = "\n".join(f'<script type="text/plain" data-file="{n}">{pack(b)}</script>' for n, b in data)
    page = once(page, "<!--{{FILES}}-->", blobs, "page.html")
    out = here / "lessphone-demo.html"
    out.write_text(page)
    print(out, f"{out.stat().st_size / 1e6:.1f} MB", [(n, len(b)) for n, b in data])

if __name__ == "__main__":
    copy_code()
    font = resources()
    if "--gen" in sys.argv: sys.exit()
    if "--page" not in sys.argv:
        subprocess.run(["./gradlew", "wasmJsBrowserDevelopmentExecutableDistribution" if "--fast" in sys.argv else "wasmJsBrowserDistribution", "--console=plain", "-q"], cwd=here, check=True)
    bundle(font)
