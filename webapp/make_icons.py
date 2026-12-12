from PIL import Image, ImageDraw
from pathlib import Path
out=Path(__file__).resolve().parent
for n in (192,512):
    scale=n/512
    im=Image.new("RGB",(n,n),"#101722")
    d=ImageDraw.Draw(im)
    def box(b):return tuple(round(x*scale) for x in b)
    d.rounded_rectangle(box((72,72,440,440)),radius=round(100*scale),fill="#283D66")
    d.rounded_rectangle(box((133,131,246,381)),radius=round(24*scale),outline="#AFC7FF",width=round(18*scale))
    d.line(box((173,343,206,343)),fill="#AFC7FF",width=round(13*scale))
    for coords in [(277,209,377,209),(342,174,377,209),(342,244,377,209),(377,303,277,303),(312,268,277,303),(312,338,277,303)]:
        d.line(box(coords),fill="#AFC7FF",width=round(17*scale))
    im.save(out/f"icon-{n}.png")
