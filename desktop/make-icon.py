from PIL import Image,ImageDraw
from pathlib import Path
# Windows icon mirrors original Android phone outlines and swap-arrows, recolored to UI violet/mint.
s=6
im=Image.new('RGBA',(108*s,108*s),(0,0,0,0)); d=ImageDraw.Draw(im)
def box(x):return tuple(round(a*s) for a in x)
def line(points,color,width=4):d.line([(round(x*s),round(y*s)) for x,y in points],fill=color,width=width*s,joint='curve')
d.rounded_rectangle(box((2,2,106,106)),radius=22*s,fill='#211B3B',outline='#69558F',width=2*s)
d.rounded_rectangle(box((20,19,45,79)),radius=5*s,outline='#E0D2FF',width=4*s)
d.rounded_rectangle(box((63,29,88,89)),radius=5*s,outline='#E0D2FF',width=4*s)
d.rounded_rectangle(box((29,37,79,71)),radius=8*s,fill='#211B3B')
line([(32,46),(74,46),(65,37)],'#A67AFF',5)
line([(76,60),(34,60),(43,69)],'#57E7BE',5)
d.rounded_rectangle(box((28,72,37,74)),radius=s,fill='#A67AFF')
d.rounded_rectangle(box((71,82,80,84)),radius=s,fill='#57E7BE')
im.resize((256,256),Image.Resampling.LANCZOS).save(Path(__file__).with_name('launcher.ico'),sizes=[(16,16),(24,24),(32,32),(48,48),(64,64),(128,128),(256,256)])
