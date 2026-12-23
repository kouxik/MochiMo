import cairosvg
from pathlib import Path
for f in Path("ui/lucide").glob("*.svg"):
    data=f.read_text().replace('currentColor','#ffffff').replace('stroke-width="2"', 'stroke-width="1.9"')
    target='res/drawable-nodpi/ic_'+f.stem.replace('-','_')+'.png'
    cairosvg.svg2png(bytestring=data.encode(),output_width=120,output_height=120,write_to=target)
