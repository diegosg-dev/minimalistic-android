"""Package the hosted mobile design test with Safari-compatible JS fallback and feedback server."""
from pathlib import Path
from urllib.parse import quote
import base64, gzip, json, re, shutil, subprocess, sys

src = Path(__file__).resolve().parent
demo = src.parent
repo = demo.parent
out = demo / 'build/beta'
pub = out / 'public'

tail_call_re = re.compile(
    r'\(\.\.\.([a-zA-Z_$][\w$]*)\)=>\(([a-zA-Z_$][\w$]*=[a-zA-Z_$][\w$]*\._\.[a-zA-Z_$][\w$]*)\)\(\.\.\.\1\)'
)


def patch_skiko_tail_calls(text: str) -> tuple[str, int]:
    return tail_call_re.subn(r'(...\1)=>{try{return(\2)(...\1)}catch(e){throw e}}', text)


def read_gradle_property(path: Path, key: str) -> str:
    if not path.exists():
        return ''
    prefix = f'{key}='
    for line in path.read_text().splitlines():
        line = line.strip()
        if line.startswith(prefix):
            return line[len(prefix):].strip()
    return ''


def read_git_short_sha(cwd: Path) -> str:
    try:
        res = subprocess.run(
            ['git', 'rev-parse', '--short', 'HEAD'],
            cwd=cwd,
            capture_output=True,
            text=True,
            check=True,
            timeout=5,
        )
        return res.stdout.strip()
    except Exception:
        return ''


def replace_once(text: str, marker: str, replacement: str) -> str:
    assert text.count(marker) == 1, f'Expected 1 occurrence of {marker!r}, found {text.count(marker)}'
    return text.replace(marker, replacement)


def validate_distributions(js_dist: Path, wasm_dist: Path) -> list[str]:
    """Return a list of missing/invalid production bundle errors for both web-demo targets."""
    errors: list[str] = []
    targets = [
        ('Kotlin/JS', js_dist, 'lessphone-js.js', './gradlew jsBrowserDistribution'),
        ('WasmJS', wasm_dist, 'lessphone.js', 'python3 build.py'),
    ]
    for label, dist_dir, js_name, build_cmd in targets:
        js_file = dist_dir / js_name
        if not js_file.is_file() or js_file.stat().st_size == 0:
            errors.append(f'Missing {label} bundle: {js_file} (build with `{build_cmd}` in web-demo/)')
        wasm_files = [
            p for p in dist_dir.glob('*.wasm')
            if p.name != 'skiko.wasm' and p.is_file() and p.stat().st_size > 0
        ]
        if not wasm_files:
            errors.append(f'Missing {label} .wasm assets in {dist_dir} (build with `{build_cmd}` in web-demo/)')
    return errors


def cache_bust_tag(app_version: str, build_sha: str) -> str:
    parts = [p for p in (app_version, build_sha) if p]
    return quote('-'.join(parts), safe='.-_') if parts else ''


def render_index_html(app_version: str, build_sha: str) -> str:
    # 1. Start from page.html (NOT the 6 MB single-file lessphone-demo.html!) so assets are served cleanly over HTTP.
    page = (demo / 'page.html').read_text()
    v = cache_bust_tag(app_version, build_sha)
    qs = f'?v={v}' if v else ''

    page = replace_once(
        page,
        '/*{{FONT_CSS}}*/',
        "@font-face{font-family:Figtree;font-weight:300 900;src:url('figtree.ttf') format('truetype')}",
    )
    page = replace_once(
        page,
        "if (e.key === 'Escape')",
        "if (e.key === 'Escape' && !document.getElementById('sheet').open)",
    )
    page = replace_once(page, 'initial-scale=1', 'initial-scale=1, viewport-fit=cover')
    page = replace_once(
        page,
        '<title>LessPhone in the browser</title>',
        '''<title>LessPhone · Design test</title>
<meta name="robots" content="noindex,nofollow">
<meta name="theme-color" content="#000000">
<link rel="icon" href="favicon.svg">''',
    )
    page = replace_once(page, '</style>', (src / 'test.css').read_text() + '</style>')
    page = replace_once(page, '<section id="panel">', (src / 'controls.html').read_text() + '<section id="panel">')
    page = replace_once(page, '</section>\n</main>', '</section></dialog>\n</main>')
    page = replace_once(page, '<!--{{FILES}}-->', f'<script src="font.js{qs}"></script>')
    build_meta = (
        f'globalThis.lessphoneVersion = {json.dumps(app_version)};\n'
        f'globalThis.lessphoneBuildSha = {json.dumps(build_sha)};\n'
    )
    page = replace_once(page, '// ---- The mouse', build_meta + (src / 'test.js').read_text() + '\n// ---- The mouse')
    page = replace_once(page, 'if (first) step(0)', 'if (first) { step(0); ready() }')

    # Replace the inline base64/DecompressionStream/fetch-monkeypatch loader with a clean HTTP loader
    # that uses Kotlin/JS (no WasmGC) on Safari/iOS and any browser without WasmGC, and WasmJS elsewhere
    # with automatic fallback to Kotlin/JS.
    loader_start = '// ---- The app travels inside this page ----'
    idx = page.index(loader_start)
    tail_end = page.index('}\n</script>', idx)

    clean_loader = f'''// ---- Load the right build: Kotlin/JS for Safari & iOS, WasmJS (with JS fallback) elsewhere ----
const broken = e => {{ if (now && /layout state|out of range|RuntimeError|Exception/.test(String(e.message ?? e.reason))) $('broken').hidden = false }}
addEventListener('error', broken); addEventListener('unhandledrejection', broken)
const fail = why => {{ fallback(); console.error(why); const w = $('wait'); if (w) w.textContent = 'The app could not start here. You can still review the screenshots.' }}

const isWebKit = (() => {{
  const ua = navigator.userAgent || ''
  const ios = /iPad|iPhone|iPod/.test(ua) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)
  const safari = /Safari/.test(ua) && !/Chrome|Chromium|CriOS|FxiOS|Edg|OPR|Android/.test(ua)
  return ios || safari
}})()

const hasWasmGC = (() => {{
  try {{
    if (typeof WebAssembly !== 'object' || typeof WebAssembly.validate !== 'function') return false
    // Minimal valid WasmGC module (struct type)
    return WebAssembly.validate(new Uint8Array([0,97,115,109,1,0,0,0,1,5,1,95,1,120,0]))
  }} catch {{ return false }}
}})()

const loadBundle = (file, engine) => new Promise((resolve, reject) => {{
  globalThis.lessphoneEngine = engine
  const s = document.createElement('script')
  s.src = file
  s.onload = resolve
  s.onerror = () => reject(new Error('Failed to load ' + file))
  document.body.append(s)
}})

let triedFallback = false
const startJs = () => {{
  const scr = $('screen')
  if (scr) for (const el of [...scr.children]) if (el.id !== 'wait') el.remove()
  return loadBundle({json.dumps('lessphone-js.js' + qs)}, 'js').catch(fail)
}}

const handleStartupFailure = reason => {{
  if (now) return
  if (!triedFallback && globalThis.lessphoneEngine === 'wasm') {{
    triedFallback = true
    console.warn('WasmJS failed, falling back to Kotlin/JS:', reason)
    startJs()
  }} else {{
    fail(reason)
  }}
}}

addEventListener('unhandledrejection', e => handleStartupFailure(e.reason))
addEventListener('error', e => handleStartupFailure(e.error || e.message))

if (isWebKit || !hasWasmGC) {{
  startJs()
}} else {{
  loadBundle({json.dumps('lessphone.js' + qs)}, 'wasm').catch(() => {{
    if (!triedFallback) {{ triedFallback = true; startJs() }}
  }})
}}
'''

    page = page[:idx] + clean_loader + page[tail_end:]
    page = page.replace("Click ", "Tap ").replace("one click", "one tap").replace("One click", "One tap")
    return page


def main() -> int:
    app_version = read_gradle_property(repo / 'gradle.properties', 'lessphone.versionName')
    if not app_version:
        print('ERROR: Could not read lessphone.versionName from gradle.properties', file=sys.stderr)
        return 1
    build_sha = read_git_short_sha(repo)

    js_dist = demo / 'build/dist/js/productionExecutable'
    wasm_dist = demo / 'build/dist/wasmJs/productionExecutable'
    errors = validate_distributions(js_dist, wasm_dist)
    if errors:
        print('ERROR: Cannot package beta site because required web-demo production bundles are missing:', file=sys.stderr)
        for err in errors:
            print(f'  - {err}', file=sys.stderr)
        return 1

    if out.exists():
        shutil.rmtree(out)
    pub.mkdir(parents=True, exist_ok=True)

    # Embed font CSS + font.js (so Safari never has to scrape CSSFontFaceRule or decode 6 MB inline HTML)
    font_bytes = (repo / 'app/src/main/res/font/figtree.ttf').read_bytes()
    font_b64 = base64.b64encode(font_bytes).decode()
    (pub / 'figtree.ttf').write_bytes(font_bytes)
    (pub / 'font.js').write_text(f'globalThis.lessphoneFont = "{font_b64}";\n')

    page = render_index_html(app_version, build_sha)
    (pub / 'index.html').write_text(page)

    # Copy compiled JS + WasmJS bundles and patch WebKit strict tail-call bug (CMP-10986 / WebKit #329421)
    # In skiko.mjs: (...t)=>(fn=loadedWasm._.name)(...t) -> (...t)=>{try{return(fn=loadedWasm._.name)(...t)}catch(e){throw e}}
    for dist_dir, js_name in [(js_dist, 'lessphone-js.js'), (wasm_dist, 'lessphone.js')]:
        js_file = dist_dir / js_name
        raw = js_file.read_text()
        patched, count = patch_skiko_tail_calls(raw)
        print(f'{js_name}: patched {count} Skiko tail-call wrappers')
        (pub / js_name).write_text(patched)
        for wasm_file in dist_dir.glob('*.wasm'):
            if wasm_file.name == 'skiko.wasm':
                continue  # webpack references the hashed wasm file
            dst = pub / wasm_file.name
            if not dst.exists():
                shutil.copy2(wasm_file, dst)

    # Pre-compress large text/js/wasm assets with gzip -9 for fast mobile delivery
    for p in list(pub.glob('*.js')) + list(pub.glob('*.wasm')) + [pub / 'figtree.ttf', pub / 'index.html']:
        gz = p.with_name(p.name + '.gz')
        gz.write_bytes(gzip.compress(p.read_bytes(), 9, mtime=0))

    # Copy website icons/screenshots and server files
    for name in ['favicon.svg', 'screens']:
        path = repo / 'website' / name
        if path.is_dir():
            shutil.copytree(path, pub / name, dirs_exist_ok=True)
        else:
            shutil.copy2(path, pub / name)

    shutil.copy2(src / 'Dockerfile', out / 'Dockerfile')
    shutil.copy2(src / 'server.mjs', out / 'server.mjs')
    print(f'Built beta package in {out} (version={app_version}, sha={build_sha or "unknown"})')
    for p in sorted(pub.iterdir()):
        if p.is_file():
            print(f'  {p.name:32s} {p.stat().st_size / 1e6:6.2f} MB')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
