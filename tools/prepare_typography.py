"""Use the same pinned upstream Roboto release on native and browser surfaces."""
import base64
from pathlib import Path
import sys
import zipfile

root=Path(__file__).resolve().parents[1]
archive=Path(sys.argv[1])
license_file=Path(sys.argv[2])
mode=sys.argv[3]
fonts=[]
with zipfile.ZipFile(archive) as z:
    for label, weight in (("Regular",400),("Medium",500),("Bold",700)):
        candidates=[n for n in z.namelist() if Path(n).name.lower()==("Roboto-"+label+".ttf").lower()]
        if len(candidates)!=1:
            raise RuntimeError(f"Expected one Roboto {label} font, found {candidates}")
        data=z.read(candidates[0])
        if not data.startswith((b"\x00\x01\x00\x00", b"OTTO")):
            raise ValueError("Invalid font")
        fonts.append((label,weight,data))
css=[]
for label,weight,data in fonts:
    encoded=base64.b64encode(data).decode("ascii")
    for w in ([600,700] if weight==700 else [weight]):
        css.append("@font-face{font-family:ShareRoboto;src:url(data:font/ttf;base64,"+encoded+") format('truetype');font-style:normal;font-weight:"+str(w)+";font-display:swap}")
def inject(file):
    s=file.read_text(encoding="utf-8")
    assert s.count("/* SHARE_FONT */")==1, file
    file.write_text(s.replace("/* SHARE_FONT */","\n".join(css)),encoding="utf-8")
if mode=="web":
    inject(root/"webapp/style.css")
    (root/"webapp/Roboto-LICENSE.txt").write_bytes(license_file.read_bytes())
elif mode=="android":
    target=root/"MDOShare/android/app/src/main"
    fontdir=target/"res/font"
    fontdir.mkdir(parents=True,exist_ok=True)
    for label,weight,data in fonts:
        (fontdir/("share_"+label.lower()+".ttf")).write_bytes(data)
    assets=target/"assets"
    inject(assets/"web_share.html")
    (assets/"Roboto-LICENSE.txt").write_bytes(license_file.read_bytes())
else:
    raise ValueError(mode)
