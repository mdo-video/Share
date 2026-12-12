"""Render the same 108-unit Share launcher artwork as Android, with antialiasing."""
from PIL import Image, ImageDraw
from pathlib import Path
out=Path(__file__).resolve().parent
for n in (192,512):
    scale=n*3/108
    im=Image.new("RGB",(n*3,n*3),"#0C201A")
    d=ImageDraw.Draw(im)
    def pt(x,y): return (round(x*scale),round(y*scale))
    def box(b): return tuple(round(x*scale) for x in b)
    d.rounded_rectangle(box((22,22,86,86)),radius=round(18*scale),fill="#214D3D")
    width=round(5.5*scale)
    for path in [[(34,42),(74,42)],[(63,31),(74,42),(63,53)],[(74,66),(34,66)],[(45,55),(34,66),(45,77)]]:
        p=[pt(x,y) for x,y in path]
        d.line(p,fill="#79E5BC",width=width,joint="curve")
        for x,y in p:
            r=width/2
            d.ellipse((round(x-r),round(y-r),round(x+r),round(y+r)),fill="#79E5BC")
    im.resize((n,n),Image.Resampling.LANCZOS).save(out/f"icon-{n}.png")
