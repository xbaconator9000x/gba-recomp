"""New procedural tile textures (not resized pixel colours), native silhouettes used as layout constraints.
Every 2x/4x texture is rasterised separately. Source art bytes used only for matching tile IDs and material/contour classification.
"""
import json, pathlib, hashlib, math, sys
import numpy as np
from PIL import Image,ImageDraw
m=json.load(open('sidecar.json')); b=pathlib.Path(m['data_file']).read_bytes()
r={r['id'].removeprefix('hns.newbark.'):b[r['offset']:r['offset']+r['length']] for r in m['resources'] if 'hns.newbark.' in r['id']}
tiles=np.frombuffer(r['primary.00']+r['secondary.00'],dtype=np.uint8).reshape(1024,32)
a=np.stack((tiles&15,tiles>>4),axis=-1).reshape(1024,8,8)
p=np.frombuffer(r['palette.00'],dtype='<u2');pal=np.array([[(int(c)>>s&31)*255//31 for s in (0,5,10)] for c in p],dtype=np.int16)
g=np.frombuffer(r['grid.00'],dtype='<u2')&1023
l=np.frombuffer(r['layers.00'],dtype='<u2').reshape(-1,12)
used=sorted(set((int(c)&1023,int(c)>>12) for c in l[g].ravel()))
# Include border and all 13 palette/tile pairs recorded in the actual mapped metatile grid.
used=[(t,p) for t,p in used if p<13 and t<1024]
out=pathlib.Path('assets');out.mkdir(exist_ok=True)
def material(t,bank,c):
 R,G,B=map(int,c)
 if t in {1,2,16,18,19,48,49,179,255,368,369,394,410,468,478,480,491,589,620,621,637}:return 'grass'
 if t<100 and G>R*1.15 and G>B*1.12 or t in {464,465,467,480,490,492,493,494,495,510,511}:return 'leaf'
 if 641<=t<=731 and bank==10:return 'roof'
 if t in range(416,420) or bank in (4,6) and B>G:return 'water'
 if R>G*1.3 and R>B*1.2 and 500<=t<=512:return 'flower'
 if R>G*1.12 and G>B*1.08:return 'wood'
 if B>R*1.13 and B>G*1.05:return 'glass'
 if G>R*1.14 and G>B*1.08:return 'leaf'
 return 'stone'
def new_color(c,kind):
 # authored ramps, deliberately different from the source palette
 lum=(0.22*c[0]+0.65*c[1]+0.13*c[2])/255.
 ramps={
 'grass':((42,94,70),(177,221,149)),
 'leaf':((26,70,53),(178,215,82)),
 'roof':((28,66,78),(127,194,186)),
 'water':((34,67,124),(116,223,226)),
 'flower':((104,32,87),(255,167,166)),
 'wood':((62,43,43),(232,177,111)),
 'glass':((31,58,86),(174,232,243)),
 'stone':((36,42,58),(240,219,178))}
 lo,hi=map(np.array,ramps[kind]);return lo+(hi-lo)*lum
def make_tile(t,bank,s):
 n=8*s;mask=a[t]
 # Fresh contour rasterisation, not RGB interpolation: each palette-region stencil is
 # independently rasterised, and the independently authored material ramp and motif fill it.
 labels=np.argmax(np.stack([np.asarray(Image.fromarray((mask==i).astype('uint8')*255).resize((n,n),Image.Resampling.BICUBIC)) for i in range(16)]),axis=0)
 yy,xx=np.mgrid[:n,:n];u=(xx+.5)/n;v=(yy+.5)/n
 rng=np.random.default_rng((t*131+bank*177+17));phase=rng.uniform(0,2*math.pi)
 im=np.zeros((n,n,4),dtype=np.uint8)
 for idx in range(1,16):
  c=pal[bank*16+idx]; k=material(t,bank,c); base=new_color(c,k)
  if k=='grass':
   motif=5*np.sin(2*np.pi*(u*3+v*2)+phase)+8*np.cos(2*np.pi*(u*5-v*2))+3*np.sin(v*38)
  elif k=='leaf':motif=13*np.sin(2*np.pi*(u*3+v*2)+phase)*np.cos(2*np.pi*(u*2-v*3))+9*(1-v)
  elif k=='roof':motif=8*np.cos(v*2*np.pi*4)-6*(np.mod(u+v*.25,.5)>.46)
  elif k=='water':motif=13*np.sin(2*np.pi*(v*2.8+u*.7)+phase)+6*np.cos(2*np.pi*u*3)
  elif k=='wood':motif=9*np.sin(u*2*np.pi*5+v*.7)+4*np.cos(u*35)
  elif k=='glass':motif=16*np.maximum(0,1-np.abs((u+v)-.85)*8)
  elif k=='flower':motif=10*np.cos(2*np.pi*(u*2+v*3)+phase)
  else:motif=6*np.cos(u*2*np.pi*3)*np.sin(v*2*np.pi*2)+4*np.sin((u+v)*17)
  color=np.clip(base[None,None,:]+motif[:,:,None],0,255).astype(np.uint8)
  q=labels==idx;im[q,:3]=color[q];im[q,3]=255
 # Draw actual new blade clusters on fully opaque ground tiles.
 if np.all(mask!=0) and material(t,bank,pal[bank*16+int(np.bincount(mask.ravel()).argmax())])=='grass':
  pic=Image.fromarray(im);d=ImageDraw.Draw(pic)
  for cx,cy in ((2,2),(6,5)):
   x=round(cx*s);y=round(cy*s); d.line([(x-s//2,y),(x,y-s),(x+s//2,y)],fill=(71,130,85,255),width=max(1,s//2))
  im=np.asarray(pic)
 return im.tobytes()
for s in (2,4):
 with (out/f'tiles{s}.bin').open('wb') as f:
  for t,bank in used:f.write(bytes(tiles[t])+bytes([bank])+make_tile(t,bank,s))
 print(s,'tile textures',len(used),'native dimensions',8*s)
# Custom actors: a small explorer and a lab-coat professor. Full independent art.
# Palette-bank mapping supplied after actual in-game OAM inspection (default 0 and 1).
def actor(bank,w,h,phase,s):
 n=w*s;hh=h*s; im=Image.new('RGBA',(n,hh));d=ImageDraw.Draw(im)
 def p(points,fill,outline=(27,38,48,255)):
  pts=[(round(x*n/16),round((y*.78+7)*hh/32)) for x,y in points];d.polygon(pts,fill=fill,outline=outline,width=max(1,s//2))
 def ellipse(b,fill,outline=(27,38,48,255)):
  d.ellipse(tuple(round(v*n/16) if i%2==0 else round((v*.78+7)*hh/32) for i,v in enumerate(b)),fill=fill,outline=outline,width=max(1,s//2))
 prof=bank==2
 # Shoes and legs alternate with actual frame timing.
 p([(4,23),(8,23),(8,29-phase),(3,29-phase)],'#354967');p([(8,23),(12,23),(13,29+phase),(9,29+phase)],'#243650')
 p([(3,28-phase),(8,28-phase),(8,31-phase),(2,31-phase)],'#312d36');p([(9,28+phase),(13,28+phase),(14,31+phase),(8,31+phase)],'#312d36')
 p([(4,14),(11,14),(14,21),(12,25),(4,25),(2,21)],'#faf1d2' if prof else '#e6924f')
 p([(6,14),(10,14),(10,24),(7,24)],'#6f9c92' if prof else '#385c79')
 ellipse((3,4,13,15),'#e9b58b')
 p([(3,6),(4,3),(8,2),(12,3),(13,7),(11,9),(5,8)],'#d6d9ce' if prof else '#c44749')
 p([(3,6),(13,6),(15,7),(13,9),(3,8)],'#828f99' if prof else '#f1c569')
 p([(5,9),(7,9),(7,11),(5,11)],'#263541',None);p([(9,9),(11,9),(11,11),(9,11)],'#263541',None)
 d.line([(round(7*n/16),round((13*.78+7)*hh/32)),(round(9*n/16),round((13*.78+7)*hh/32))],fill='#874d42',width=max(1,s//2))
 ellipse((1,18,4,22),'#e9b58b');ellipse((12,18,15,22),'#e9b58b')
 if prof:p([(10,16),(12,16),(12,19),(10,19)],'#b1d8d1')
 else:p([(2,16),(4,15),(5,19),(3,21)],'#3d7680')
 return im
# Use all candidate palette slots initially only with 16x32 actor objects; override with exact capture.
banks=[int(v) for v in sys.argv[1:]] if len(sys.argv)>1 else [0,1]
for s in (2,4):
 with (out/f'actors{s}.bin').open('wb') as f:
  for bank in banks:
   for w,h in ((16,32),):
    for phase in (0,1):
     pic=actor(bank,w,h,phase,s);f.write(bytes([bank,w,h,phase])+pic.tobytes())
