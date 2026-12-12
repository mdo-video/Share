"""Assemble a coherent, immutable web shell. CSS/app JS are embedded with CSP hashes."""
from pathlib import Path
import base64
import hashlib
import json
import re
import shutil

src=Path(__file__).resolve().parent
dst=src.parent/"web-dist"
if dst.exists():
    shutil.rmtree(dst)
dst.mkdir()
def digest(data):
    return hashlib.sha256(data).hexdigest()
def fingerprint(name):
    data=(src/name).read_bytes()
    p=Path(name)
    out=f"{p.stem}.{digest(data)[:16]}{p.suffix}"
    (dst/out).write_bytes(data)
    return out
def csp_hash(text):
    return "sha256-"+base64.b64encode(hashlib.sha256(text.encode("utf-8")).digest()).decode("ascii")

html=(src/"index.html").read_text()
css=(src/"style.css").read_text()
js=(src/"app.js").read_text()
# Embed version-dependent resources, so a stale HTTP cache cannot pair old CSS/JS with new HTML.
assert "</style" not in css.lower() and "</script" not in js.lower()
html=html.replace('<link rel="stylesheet" href="style.css">',"<style>"+css+"</style>")
# Preserve scanner library ordering (deferred script is executed after parsing, so use a single
# combined script rather than putting the app in front of the deferred scanner library).
qr=(src/"jsQR.js").read_text()
combined=qr+"\n;\n"+js
assert "</script" not in combined.lower()
html=html.replace('<script src="jsQR.js" defer></script><script src="app.js" defer></script>',"<script>"+combined+"</script>")
assert '<link rel="stylesheet"' not in html and 'src="app.js"' not in html
html=html.replace("script-src 'self'; style-src 'self';",
    "script-src 'self' '"+csp_hash(combined)+"'; style-src 'self' '"+csp_hash(css)+"';")
icons={name:fingerprint(name) for name in ("icon-192.png","icon-512.png")}
manifest=json.loads((src/"manifest.webmanifest").read_text())
for icon in manifest["icons"]:
    icon["src"]=icons[icon["src"]]
data=json.dumps(manifest,ensure_ascii=False,indent=2).encode("utf-8")
manifest_name=f"manifest.{digest(data)[:16]}.webmanifest"
(dst/manifest_name).write_bytes(data)
html=html.replace('href="manifest.webmanifest"',f'href="{manifest_name}"')
for original, hashed in icons.items():
    html=html.replace(f'href="{original}"',f'href="{hashed}"')
template=(src/"sw.js").read_text()
rev=digest((html+template).encode("utf-8"))[:16]
html=html.replace("<head>",f'<head><meta name="share-revision" content="{rev}">',1)
(dst/"index.html").write_text(html,encoding="utf-8")
assets=["./index.html","./"+manifest_name,*("./"+n for n in icons.values())]
(dst/"sw.js").write_text(template.replace("__REVISION__",rev).replace("__ASSETS__",json.dumps(assets)),encoding="utf-8")
shutil.copyfile(src/"jsQR-LICENSE.txt",dst/"jsQR-LICENSE.txt")
shutil.copyfile(src/"Roboto-LICENSE.txt",dst/"Roboto-LICENSE.txt")
print("Coherent Share release",rev)
