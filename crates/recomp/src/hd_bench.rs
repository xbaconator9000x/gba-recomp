//! Experimental high-resolution Mode 0 renderer for the pinned New Bark map.
//! Samples current hardware tilemap, scroll, OAM and priority, not framebuffer upscaling.
use gba_core::mem::MemMap;
use std::{collections::HashMap,path::Path,time::{Duration,Instant}};
const W:usize=240; const H:usize=160;
type Rgba=[u8;4];
fn u16at(a:&[u8],i:usize)->u16{u16::from_le_bytes([a[i],a[i+1]])}
fn col(m:&MemMap,i:usize)->Rgba{let v=u16at(&m.palette,i*2);let f=|s:u32|{let x=((v>>s)&31) as u8; x<<3|x>>2};[f(0),f(5),f(10),255]}
#[derive(Default)]struct Stats{bg:usize,obj:usize,unknown_bg:usize,unknown_obj:usize}
pub struct Hd{scale:usize,tiles:HashMap<([u8;32],u8),Vec<Rgba>>,actors:HashMap<(u8,u8,u8,u8),Vec<Rgba>>,out:Vec<Rgba>,layers:Vec<u8>,mask:Vec<u16>,pub drawn:u64,pub fallback:u64,pub millis:Duration,bg:usize,obj:usize,unknown_bg:usize,unknown_obj:usize}
impl Hd{
 pub fn load(scale:usize,dir:&Path)->Result<Self,String>{
  if ![1,2,4].contains(&scale){return Err("scale must be 1, 2 or 4".into())}
  let mut h=Self{scale,tiles:HashMap::new(),actors:HashMap::new(),out:vec![[0,0,0,255];W*H*scale*scale],layers:vec![5;W*H*scale*scale],mask:vec![0x3f;W*H],drawn:0,fallback:0,millis:Duration::ZERO,bg:0,obj:0,unknown_bg:0,unknown_obj:0};
  if scale==1{return Ok(h)}
  let f=std::fs::read(dir.join(format!("tiles{scale}.bin"))).map_err(|e|e.to_string())?;
  let n=8*scale;let step=33+n*n*4;
  if f.len()%step!=0{return Err("invalid tile data".into())}
  for r in f.chunks_exact(step){let key: [u8;32]=r[..32].try_into().unwrap();let colors=r[33..].chunks_exact(4).map(|c|c.try_into().unwrap()).collect();h.tiles.insert((key,r[32]),colors);}
  let f=std::fs::read(dir.join(format!("actors{scale}.bin"))).map_err(|e|e.to_string())?;
  let mut i=0;while i<f.len(){if i+4>f.len(){return Err("actor header".into())}let (pal,w,hh,frame)=(f[i],f[i+1],f[i+2],f[i+3]);i+=4;let bytes=w as usize*hh as usize*scale*scale*4;if i+bytes>f.len(){return Err("actor length".into())}h.actors.insert((pal,w,hh,frame),f[i..i+bytes].chunks_exact(4).map(|c|c.try_into().unwrap()).collect());i+=bytes;}
  eprintln!("HD {}x loaded {} tile textures, {} actor variants",scale,h.tiles.len(),h.actors.len());Ok(h)
 }
 pub fn write(&self,p:&Path)->Result<(),String>{let mut b=format!("P6\n{} {}\n255\n",W*self.scale,H*self.scale).into_bytes();for c in &self.out{b.extend_from_slice(&c[..3]);}std::fs::write(p,b).map_err(|e|e.to_string())}
 pub fn step(&mut self,m:&MemMap,frame:u64){
  let start=Instant::now();let d=u16at(&m.io,0);
  // Pinned XGBA R5 map-header layout id, only mode-0 map without active blending/windowing.
  if u16at(&m.ewram,0x2476)!=789||d&7!=0||d&0x80!=0||d&0x8000!=0||(u16at(&m.io,0x50)&0xc0!=0 && (u16at(&m.io,0x50)&0xc0!=0x40||u16at(&m.io,0x50)&0x3f!=0)){
   self.fallback+=1;let s=self.scale;for y in 0..H{for x in 0..W{let v=m.framebuffer[y*W+x];let f=|a:u32|{let z=((v>>a)&31)as u8;z<<3|z>>2};let c=[f(0),f(5),f(10),255];for dy in 0..s{for dx in 0..s{self.out[(y*s+dy)*W*s+x*s+dx]=c;}}}}self.millis+=start.elapsed();return
  }
  self.drawn+=1;self.out.fill(col(m,0));self.layers.fill(5);let mut stats=Stats::default();
  let wi=u16at(&m.io,0x48);let wo=u16at(&m.io,0x4a);let (h0,h1,v0,v1)=(u16at(&m.io,0x40),u16at(&m.io,0x42),u16at(&m.io,0x44),u16at(&m.io,0x46));
  let inside=|r:u16,q:usize|{let(lo,hi)=((r>>8)as usize,(r&255)as usize);if lo<=hi{q>=lo&&q<hi}else{q>=lo||q<hi}};
  for y in 0..H{for x in 0..W{self.mask[y*W+x]=if d&0x6000==0{0x3f}else if d&0x2000!=0&&inside(h0,x)&&inside(v0,y){wi&0x3f}else if d&0x4000!=0&&inside(h1,x)&&inside(v1,y){(wi>>8)&0x3f}else{wo&0x3f};}}
  // Back to front, BG tie ordering and OBJ priority mirror the GBA PPU.
  for p in (0..4).rev(){
   for bg in (0..4).rev(){if d&(0x100<<bg)==0||u16at(&m.io,8+bg*2)&3!=p {continue}self.bg(m,bg,&mut stats);}
   if d&0x1000!=0{self.obj(m,d,p,frame,&mut stats)}
  }
  self.bg+=stats.bg;self.obj+=stats.obj;self.unknown_bg+=stats.unknown_bg;self.unknown_obj+=stats.unknown_obj;self.millis+=start.elapsed();
 }
 pub fn report(&self){eprintln!("HD_BENCH scale={} rendered={} fallback={} render_ms={:.3} bg_texels={} obj_texels={} native_bg={} native_obj={}",self.scale,self.drawn,self.fallback,self.millis.as_secs_f64()*1000.,self.bg,self.obj,self.unknown_bg,self.unknown_obj);}
 fn bg(&mut self,m:&MemMap,bg:usize,stats:&mut Stats){
  let cnt=u16at(&m.io,8+bg*2);let base=((cnt>>2)&3)as usize*0x4000;let screen=((cnt>>8)&31)as usize*0x800;let eight=cnt&0x80!=0;let (wt,ht)=match cnt>>14{0=>(32,32),1=>(64,32),2=>(32,64),_=>(64,64)};
  let ho=(u16at(&m.io,0x10+bg*4)&511)as usize;let vo=(u16at(&m.io,0x12+bg*4)&511)as usize;
  let s=self.scale;let n=8*s;let stride=W*s;let sw=W*s;let sh=H*s;
  // Tile-based rasterisation, including true fractional source texels.
  for sy0 in (-(vo as isize%8)..H as isize).step_by(8){for sx0 in (-(ho as isize%8)..W as isize).step_by(8){
   let tx=((sx0+ho as isize).rem_euclid((wt*8)as isize)as usize)/8;let ty=((sy0+vo as isize).rem_euclid((ht*8)as isize)as usize)/8;
   let block=(ty/32)*(wt/32)+tx/32;let off=screen+2*(block*1024+(ty%32)*32+tx%32);if off+1>=0x10000{continue}let e=u16at(&m.vram,off);let t=(e&1023)as usize;let bank=(e>>12)as u8;
   let addr=base+t*if eight{64}else{32};if addr+if eight{64}else{32}>0x10000{continue}
   let asset=if !eight&&bg!=0{let k: [u8;32]=m.vram[addr..addr+32].try_into().unwrap();self.tiles.get(&(k,bank))}else{None};
   let x0=sx0*s as isize;let y0=sy0*s as isize;
   for dy in 0..n{let y=y0+dy as isize;if y<0||y>=sh as isize{continue}let fy=if e&0x800!=0{n-1-dy}else{dy};for dx in 0..n{let x=x0+dx as isize;if x<0||x>=sw as isize{continue}if self.mask[(y as usize/s)*W+x as usize/s]&(1<<bg)==0{continue}let fx=if e&0x400!=0{n-1-dx}else{dx};
    let c=if let Some(a)=asset{a[fy*n+fx]}else{let (u,v)=(fx/s,fy/s);let idx=if eight{m.vram[addr+v*8+u]as usize}else{let b=m.vram[addr+v*4+u/2];(if u&1==0{b&15}else{b>>4})as usize};if idx==0{continue}col(m,idx+if eight{0}else{bank as usize*16})};
    if c[3]==0{continue}let at=y as usize*stride+x as usize;self.out[at]=c;self.layers[at]=bg as u8;if asset.is_some(){stats.bg+=1}else{stats.unknown_bg+=1}
   }}
  }}
 }
 fn obj(&mut self,m:&MemMap,d:u16,p:u16,_frame:u64,stats:&mut Stats){
  const SIZES:[[(usize,usize);4];3]=[[(8,8),(16,16),(32,32),(64,64)],[(16,8),(32,8),(32,16),(64,32)],[(8,16),(8,32),(16,32),(32,64)]];
  let s=self.scale;let stride=W*s;
  for i in (0..128).rev(){let a0=u16at(&m.oam,i*8);let a1=u16at(&m.oam,i*8+2);let a2=u16at(&m.oam,i*8+4);
   if a0&0x300!=0||a0&0xc00>=0x800||((a2>>10)&3)!=p{continue}let shape=(a0>>14)as usize;if shape>=3{continue}let(w,h)=SIZES[shape][(a1>>14)as usize];let bank=(a2>>12)as u8;let t=(a2&1023)as usize;let eight=a0&0x2000!=0;let row=if d&0x40!=0{w/8*if eight{2}else{1}}else{32};
   let mut x=(a1&511)as isize;let mut y=(a0&255)as isize;if x>=240{x-=512}if y>=160{y-=256}
   if x+w as isize<=0||x>=W as isize||y+h as isize<=0||y>=H as isize{continue}
   // Variant is derived from live guest OBJ graphics, rather than a scripted screen coordinate.
   let mut hash=2166136261u32;for ty in 0..h/8{for tx in 0..w/8{let a=0x10000+(t+ty*row+tx)*32;if a+32<=m.vram.len(){for b in &m.vram[a..a+32]{hash=(hash^(*b as u32)).wrapping_mul(16777619);}}}}let phase=(hash&1)as u8;let asset=if !eight{self.actors.get(&(bank,w as u8,h as u8,phase))}else{None};
   for dy in 0..h*s{let yy=y*s as isize+dy as isize;if yy<0||yy>=H as isize*s as isize{continue}let fy=if a1&0x2000!=0{h*s-1-dy}else{dy};for dx in 0..w*s{let xx=x*s as isize+dx as isize;if xx<0||xx>=W as isize*s as isize{continue}if self.mask[(yy as usize/s)*W+xx as usize/s]&16==0{continue}let fx=if a1&0x1000!=0{w*s-1-dx}else{dx};
    let c=if let Some(a)=asset{a[fy*w*s+fx]}else{let(u,v)=(fx/s,fy/s);let tile=t+v/8*row+u/8*if eight{2}else{1};let addr=0x10000+if eight{tile/2*64+v%8*8+u%8}else{tile*32+v%8*4+u%8/2};if addr>=0x18000{continue}let b=m.vram[addr];let idx=if eight{b}else if u&1==0{b&15}else{b>>4};if idx==0{continue}col(m,256+idx as usize+if eight{0}else{bank as usize*16})};
    if c[3]==0{continue}let at=yy as usize*stride+xx as usize;let mut c=c;
    if a0&0xc00==0x400&&u16at(&m.io,0x50)&(0x100<<self.layers[at])!=0{
      let a=u16at(&m.io,0x52);let eva=(a&31).min(16)as u32;let evb=((a>>8)&31).min(16)as u32;
      for k in 0..3{c[k]=((c[k]as u32*eva+self.out[at][k]as u32*evb+8)/16).min(255)as u8;}
    }
    self.out[at]=c;self.layers[at]=4;if asset.is_some(){stats.obj+=1}else{stats.unknown_obj+=1}
   }}
  }
 }
}
