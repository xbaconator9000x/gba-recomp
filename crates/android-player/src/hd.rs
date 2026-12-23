// Experimental, opt-in HD presentation of supported Mode 0 frames.
// Samples current hardware tilemap, scroll, OAM and priority, not framebuffer upscaling.
use gba_core::mem::MemMap;
use std::{collections::HashMap,time::{Duration,Instant}};
const W:usize=240; const H:usize=160;
type Rgba=[u8;4];
struct Texture{pixels:Vec<Rgba>,opaque:Vec<bool>}
impl Texture{fn new(pixels:Vec<Rgba>,area:usize)->Self{let opaque=pixels.chunks_exact(area).map(|r|r.iter().all(|c|c[3]==255)).collect();Self{pixels,opaque}} fn variant(&self,i:usize,area:usize)->(&[Rgba],bool){(&self.pixels[i*area..(i+1)*area],self.opaque[i])}}
fn u16at(a:&[u8],i:usize)->u16{u16::from_le_bytes([a[i],a[i+1]])}
fn col(m:&MemMap,i:usize)->Rgba{let v=u16at(&m.palette,i*2);let f=|s:u32|{let x=((v>>s)&31) as u8; x<<3|x>>2};[f(0),f(5),f(10),255]}
#[derive(Default)]struct Stats{bg:usize,obj:usize,unknown_bg:usize,unknown_obj:usize}
pub struct Hd{scale:usize,tiles:HashMap<([u8;32],u8),Texture>,actors:HashMap<(u8,u8,u8,u32),Vec<Rgba>>,water:HashMap<([u8;32],u8),Texture>,out:Vec<Rgba>,layers:Vec<u8>,mask:Vec<u16>,pub drawn:u64,pub fallback:u64,pub millis:Duration,bg:usize,obj:usize,unknown_bg:usize,unknown_obj:usize}
impl Hd{
 /// Pack: magic, ROM SHA256, scale + reserved, three section lengths, payload SHA256.
 pub const MAX_PACK:usize=48*1024*1024;
 pub fn load(rom:&[u8],pack:&[u8])->Result<Self,String>{
  use sha2::{Digest,Sha256};
  const HEADER:usize=88;
  if pack.len()<HEADER||pack.len()>Self::MAX_PACK||&pack[..8]!=b"GBHDv001"{return Err("Invalid HD pack header or size".into())}
  if Sha256::digest(rom).as_slice()!=&pack[8..40]{return Err("HD pack belongs to a different ROM".into())}
  let scale=pack[40] as usize;
  if ![2,4].contains(&scale)||pack[41..44]!=[0,0,0]{return Err("HD scale must be 2 or 4".into())}
  let lens:[usize;3]=std::array::from_fn(|i|u32::from_le_bytes(pack[44+i*4..48+i*4].try_into().unwrap()) as usize);
  let payload=pack.get(HEADER..).ok_or("Invalid HD payload")?;
  if lens.iter().try_fold(0usize,|a,b|a.checked_add(*b))!=Some(payload.len())||Sha256::digest(payload).as_slice()!=&pack[56..88]{return Err("HD payload length or digest mismatch".into())}
  let mut h=Self{scale,tiles:HashMap::new(),actors:HashMap::new(),water:HashMap::new(),out:vec![[0,0,0,255];W*H*scale*scale],layers:vec![5;W*H*scale*scale],mask:vec![0x3f;W*H],drawn:0,fallback:0,millis:Duration::ZERO,bg:0,obj:0,unknown_bg:0,unknown_obj:0};
  let n=8*scale;
  for (f,variants,table) in [(&payload[..lens[0]],16,&mut h.tiles),(&payload[lens[0]..lens[0]+lens[1]],128,&mut h.water)]{
   let step=33+variants*n*n*4;
   if f.len()%step!=0||f.len()/step>512{return Err("Invalid HD tile section".into())}
   for r in f.chunks_exact(step){
    let key= (r[..32].try_into().unwrap(),r[32]);
    if r[32]>15||table.contains_key(&key){return Err("Invalid or duplicate HD tile identity".into())}
    table.insert(key,Texture::new(r[33..].chunks_exact(4).map(|c|c.try_into().unwrap()).collect(),n*n));
   }
  }
  let f=&payload[lens[0]+lens[1]..];let mut i=0;
  const SIZES:[(u8,u8);12]=[(8,8),(16,16),(32,32),(64,64),(16,8),(32,8),(32,16),(64,32),(8,16),(8,32),(16,32),(32,64)];
  while i<f.len(){
   if i+7>f.len()||h.actors.len()>=512{return Err("Invalid HD actor section".into())}
   let (pal,w,hh,frame)=(f[i],f[i+1],f[i+2],u32::from_le_bytes(f[i+3..i+7].try_into().unwrap()));i+=7;
   if pal>15||!SIZES.contains(&(w,hh))||h.actors.contains_key(&(pal,w,hh,frame)){return Err("Invalid or duplicate HD actor identity".into())}
   let bytes=w as usize*hh as usize*scale*scale*4;
   if bytes>f.len()-i{return Err("Truncated HD actor".into())}
   h.actors.insert((pal,w,hh,frame),f[i..i+bytes].chunks_exact(4).map(|c|c.try_into().unwrap()).collect());i+=bytes;
  }
  if h.tiles.is_empty()&&h.water.is_empty()&&h.actors.is_empty(){return Err("HD pack has no textures".into())}
  Ok(h)
 }
 pub fn scale(&self)->usize{self.scale}
 fn native(&mut self,m:&MemMap){
  let s=self.scale;for y in 0..H{for x in 0..W{let v=m.framebuffer[y*W+x];let f=|a:u32|{let z=((v>>a)&31)as u8;z<<3|z>>2};let c=[f(0),f(5),f(10),255];for dy in 0..s{let i=(y*s+dy)*W*s+x*s;self.out[i..i+s].fill(c);}}}
 }
 pub fn copy_argb(&self,out:&mut[i32]){for (o,c) in out.iter_mut().zip(&self.out){*o=(0xff000000|((c[0] as u32)<<16)|((c[1] as u32)<<8)|c[2] as u32) as i32}}
 pub fn step(&mut self,m:&MemMap,frame:u64){
  let start=Instant::now();let d=u16at(&m.io,0);
  // A set mosaic-enable bit has no effect with size registers zero.
  // Do not reinterpret active mosaic, unsupported display modes or OBJ windows.
  let mosaic=u16at(&m.io,0x4c)&0xff!=0 && (0..4).any(|bg|d&(0x100<<bg)!=0 && u16at(&m.io,8+bg*2)&0x40!=0);
  let unsupported_obj=d&0x1000!=0&&(0..128).any(|i|{
   let a0=u16at(&m.oam,i*8);let a1=u16at(&m.oam,i*8+2);
   if a0&0x300==0x200{return false}
   let x=(a1&511) as i32;let y=(a0&255) as i32;
   // Only potentially visible affine, mosaic and OBJ-window sprites can affect output.
   let x=if x>=256{x-512}else{x};let y=if y>=160{y-256}else{y};
   x<240&&x+128>0&&y<160&&y+128>0&&(a0&0x100!=0||(a0&0x1000!=0&&u16at(&m.io,0x4c)&0xff00!=0)||a0&0xc00>=0x800)
  });
  if d&7!=0||d&0x80!=0||d&0x8000!=0||mosaic||unsupported_obj||(u16at(&m.io,0x50)&0xc0!=0 && (u16at(&m.io,0x50)&0xc0!=0x40||u16at(&m.io,0x50)&0x3f!=0)){
   self.fallback+=1;self.native(m);self.millis+=start.elapsed();return
  }
  self.drawn+=1;self.out.fill(col(m,0));self.layers.fill(5);let mut stats=Stats::default();
  let wi=u16at(&m.io,0x48);let wo=u16at(&m.io,0x4a);let (h0,h1,v0,v1)=(u16at(&m.io,0x40),u16at(&m.io,0x42),u16at(&m.io,0x44),u16at(&m.io,0x46));
  let inside=|r:u16,q:usize|{let(lo,hi)=((r>>8)as usize,(r&255)as usize);if lo<=hi{q>=lo&&q<hi}else{q>=lo||q<hi}};
  if d&0x6000==0{self.mask.fill(0x3f);}else{for y in 0..H{for x in 0..W{self.mask[y*W+x]=if d&0x2000!=0&&inside(h0,x)&&inside(v0,y){wi&0x3f}else if d&0x4000!=0&&inside(h1,x)&&inside(v1,y){(wi>>8)&0x3f}else{wo&0x3f};}}}
  // Back to front, BG tie ordering and OBJ priority mirror the GBA PPU.
  for p in (0..4).rev(){
   for bg in (0..4).rev(){if d&(0x100<<bg)==0||u16at(&m.io,8+bg*2)&3!=p {continue}self.bg(m,bg,frame,&mut stats);}
   if d&0x1000!=0{self.obj(m,d,p,frame,&mut stats)}
  }
  if stats.bg+stats.obj==0{self.drawn-=1;self.fallback+=1;self.native(m);self.millis+=start.elapsed();return}
  self.bg+=stats.bg;self.obj+=stats.obj;self.unknown_bg+=stats.unknown_bg;self.unknown_obj+=stats.unknown_obj;self.millis+=start.elapsed();
 }
 #[allow(dead_code)] pub fn report(&self){eprintln!("HD_BENCH scale={} rendered={} fallback={} render_ms={:.3} bg_texels={} obj_texels={} native_bg={} native_obj={}",self.scale,self.drawn,self.fallback,self.millis.as_secs_f64()*1000.,self.bg,self.obj,self.unknown_bg,self.unknown_obj);}
 fn bg(&mut self,m:&MemMap,bg:usize,frame:u64,stats:&mut Stats){
  let cnt=u16at(&m.io,8+bg*2);let base=((cnt>>2)&3)as usize*0x4000;let screen=((cnt>>8)&31)as usize*0x800;let eight=cnt&0x80!=0;let (wt,ht)=match cnt>>14{0=>(32,32),1=>(64,32),2=>(32,64),_=>(64,64)};
  let ho=(u16at(&m.io,0x10+bg*4)&511)as usize;let vo=(u16at(&m.io,0x12+bg*4)&511)as usize;
  let s=self.scale;let n=8*s;let stride=W*s;let sw=W*s;let sh=H*s;
  // Tile-based rasterisation, including true fractional source texels.
  for sy0 in (-(vo as isize%8)..H as isize).step_by(8){for sx0 in (-(ho as isize%8)..W as isize).step_by(8){
   let tx=((sx0+ho as isize).rem_euclid((wt*8)as isize)as usize)/8;let ty=((sy0+vo as isize).rem_euclid((ht*8)as isize)as usize)/8;
   let block=(ty/32)*(wt/32)+tx/32;let off=screen+2*(block*1024+(ty%32)*32+tx%32);if off+1>=0x10000{continue}let e=u16at(&m.vram,off);let t=(e&1023)as usize;let bank=(e>>12)as u8;
   let addr=base+t*if eight{64}else{32};if addr+if eight{64}else{32}>0x10000{continue}
   let asset=if !eight&&bg!=0{let k: [u8;32]=m.vram[addr..addr+32].try_into().unwrap();self.water.get(&(k,bank)).map(|v|{let i=(frame as usize/6%8)*16+(ty&3)*4+(tx&3);v.variant(i,n*n)}).or_else(||self.tiles.get(&(k,bank)).map(|v|{let i=(ty&3)*4+(tx&3);v.variant(i,n*n)}))}else{None};
   let x0=sx0*s as isize;let y0=sy0*s as isize;
   let xa=(-x0).max(0) as usize;let xb=(sw as isize-x0).min(n as isize).max(0)as usize;
   let ya=(-y0).max(0) as usize;let yb=(sh as isize-y0).min(n as isize).max(0)as usize;
   let hflip=e&0x400!=0;let vflip=e&0x800!=0;
   let no_window=u16at(&m.io,0)&0x6000==0;
   // Source variant opacity is immutable. For unwindowed opaque tiles, copy contiguous
   // clipped rows instead of hashing/masking/blending every HD texel.
   if let Some((a,true))=asset {
    if no_window {
     for dy in ya..yb {
      let fy=if vflip{n-1-dy}else{dy};
      let at=(y0+dy as isize)as usize*stride+(x0+xa as isize)as usize;
      let row=&mut self.out[at..at+xb-xa];
      if hflip{for (dx,dst)in (xa..xb).zip(row.iter_mut()){*dst=a[fy*n+n-1-dx];}}
      else{row.copy_from_slice(&a[fy*n+xa..fy*n+xb]);}
      self.layers[at..at+xb-xa].fill(bg as u8);
     }
     stats.bg+=(xb-xa)*(yb-ya);continue;
    }
   }
   // Decode native tile colours once per original texel; replacement alpha remains exact.
   let mut native=[[0,0,0,0];64];
   if asset.is_none() {for v in 0..8{for u in 0..8{
     let idx=if eight{m.vram[addr+v*8+u]as usize}else{let b=m.vram[addr+v*4+u/2];(if u&1==0{b&15}else{b>>4})as usize};
     if idx!=0{native[v*8+u]=col(m,idx+if eight{0}else{bank as usize*16});}
   }}
    // Native tiles have binary alpha. Tile origins are native-pixel aligned even
    // with fractional scroll, so every SxS native cell has the same window bit.
    // Skip transparent cells and fill clipped opaque spans once per row.
    for v in ya/s..(yb+s-1)/s {
     let dy0=(v*s).max(ya);let dy1=((v+1)*s).min(yb);
     let sv=if vflip{7-v}else{v};let yy=(y0+dy0 as isize)as usize;
     for u in xa/s..(xb+s-1)/s{
      let dx0=(u*s).max(xa);let dx1=((u+1)*s).min(xb);
      let su=if hflip{7-u}else{u};let xx=(x0+dx0 as isize)as usize;
      let c=native[sv*8+su];if c[3]==0{continue}
      if !no_window&&self.mask[(yy/s)*W+xx/s]&(1<<bg)==0{continue}
      for dy in dy0..dy1{let at=(y0+dy as isize)as usize*stride+xx;
       self.out[at..at+dx1-dx0].fill(c);self.layers[at..at+dx1-dx0].fill(bg as u8);
      }
      stats.unknown_bg+=(dy1-dy0)*(dx1-dx0);
     }
    }
    continue;
   }
   for dy in ya..yb{let y=(y0+dy as isize)as usize;let fy=if vflip{n-1-dy}else{dy};
    let at0=y*stride;let mask0=(y/s)*W;
    for dx in xa..xb{let x=(x0+dx as isize)as usize;
     if !no_window&&self.mask[mask0+x/s]&(1<<bg)==0{continue}
     let fx=if hflip{n-1-dx}else{dx};
     let mut c=if let Some((a,_))=asset{a[fy*n+fx]}else{native[(fy/s)*8+fx/s]};
     if c[3]==0{continue}let at=at0+x;
     if c[3]<255{let a=c[3]as u32;for k in 0..3{c[k]=((c[k]as u32*a+self.out[at][k]as u32*(255-a)+127)/255)as u8;}c[3]=255;}
     self.out[at]=c;self.layers[at]=bg as u8;
     if asset.is_some(){stats.bg+=1}else{stats.unknown_bg+=1}
    }
   }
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
   let mut hash=2166136261u32;for ty in 0..h/8{for tx in 0..w/8{let a=0x10000+(t+ty*row+tx)*32;if a+32<=m.vram.len(){for b in &m.vram[a..a+32]{hash=(hash^(*b as u32)).wrapping_mul(16777619);}}}}let phase=hash;let asset=if !eight{self.actors.get(&(bank,w as u8,h as u8,phase))}else{None};
   for dy in 0..h*s{let yy=y*s as isize+dy as isize;if yy<0||yy>=H as isize*s as isize{continue}let fy=if a1&0x2000!=0{h*s-1-dy}else{dy};for dx in 0..w*s{let xx=x*s as isize+dx as isize;if xx<0||xx>=W as isize*s as isize{continue}if self.mask[(yy as usize/s)*W+xx as usize/s]&16==0{continue}let fx=if a1&0x1000!=0{w*s-1-dx}else{dx};
    let c=if let Some(a)=asset{a[fy*w*s+fx]}else{let(u,v)=(fx/s,fy/s);let tile=t+v/8*row+u/8*if eight{2}else{1};let addr=0x10000+if eight{tile/2*64+v%8*8+u%8}else{tile*32+v%8*4+u%8/2};if addr>=0x18000{continue}let b=m.vram[addr];let idx=if eight{b}else if u&1==0{b&15}else{b>>4};if idx==0{continue}col(m,256+idx as usize+if eight{0}else{bank as usize*16})};
    if c[3]==0{continue}let at=yy as usize*stride+xx as usize;let mut c=c;
    if a0&0xc00==0x400&&u16at(&m.io,0x50)&(0x100<<self.layers[at])!=0{
      let a=u16at(&m.io,0x52);let eva=(a&31).min(16)as u32;let evb=((a>>8)&31).min(16)as u32;
      for k in 0..3{c[k]=((c[k]as u32*eva+self.out[at][k]as u32*evb+8)/16).min(255)as u8;}
    }
    if c[3]<255{let a=c[3]as u32;for k in 0..3{c[k]=((c[k]as u32*a+self.out[at][k]as u32*(255-a)+127)/255)as u8;}c[3]=255;}self.out[at]=c;self.layers[at]=4;if asset.is_some(){stats.obj+=1}else{stats.unknown_obj+=1}
   }}
  }
 }
}

#[cfg(test)]
impl Hd { pub fn pixels(&self)->&[[u8;4]] {&self.out} }

#[cfg(test)]
pub(crate) fn fixture_pack(rom:&[u8],scale:u8,tiles:&[u8],water:&[u8],actors:&[u8])->Vec<u8>{
 use sha2::{Digest,Sha256};
 let mut p=b"GBHDv001".to_vec();p.extend(Sha256::digest(rom));p.extend([scale,0,0,0]);
 for x in [tiles,water,actors]{p.extend((x.len() as u32).to_le_bytes());}
 let mut payload=tiles.to_vec();payload.extend(water);payload.extend(actors);
 p.extend(Sha256::digest(&payload));p.extend(payload);p
}
#[cfg(test)]
pub(crate) fn fixture_tiles(scale:usize)->Vec<u8>{
 let mut v=vec![0x11;32];v.push(0);
 for i in 0..16*8*8*scale*scale{let red=(i%2)as u8*40+190;v.extend([red,30,90,255]);}
 v
}
#[cfg(test)]
mod tests{
 use super::*;
 #[test]fn pack_rejects_wrong_rom_corruption_duplicates_truncation_and_bad_scale(){
  let rom=vec![7;4096];let tile=fixture_tiles(2);let p=fixture_pack(&rom,2,&tile,&[],&[]);
  assert_eq!(Hd::load(&rom,&p).unwrap().scale(),2);
  assert!(Hd::load(&[1],&p).is_err());
  let mut q=p.clone();*q.last_mut().unwrap()^=1;assert!(Hd::load(&rom,&q).is_err());
  assert!(Hd::load(&rom,&p[..p.len()-1]).is_err());
  let twice=[tile.as_slice(),tile.as_slice()].concat();assert!(Hd::load(&rom,&fixture_pack(&rom,2,&twice,&[],&[])).is_err());
  assert!(Hd::load(&rom,&fixture_pack(&rom,3,&tile,&[],&[])).is_err());
  assert!(Hd::load(&rom,&fixture_pack(&rom,2,&[],&[],&[0,0,0,0,0,0,0])).is_err());
  assert!(Hd::load(&rom,&fixture_pack(&rom,2,&[],&[],&[])).is_err());
 }
 #[test]fn actual_mode0_tile_replacement_and_exact_native_fallback(){
  for scale in [2,4]{
   let rom=vec![7;4096];let tile=fixture_tiles(scale);let mut h=Hd::load(&rom,&fixture_pack(&rom,scale as u8,&tile,&[],&[])).unwrap();
   let mut m=MemMap::new(rom);
   m.io[0..2].copy_from_slice(&0x0200u16.to_le_bytes()); // Mode 0 BG1
   m.io[10..12].copy_from_slice(&0x0800u16.to_le_bytes()); // map block eight
   m.vram[..32].fill(0x11);m.framebuffer.fill(0x001f);
   let original=m.framebuffer.clone();
   h.step(&m,0);assert_eq!(h.drawn,1);assert_eq!(h.fallback,0);
   assert_eq!(h.pixels()[0],[190,30,90,255]);assert_eq!(h.pixels()[1],[230,30,90,255]);
   assert_eq!(m.framebuffer,original);
   m.io[10]|=0x40;h.step(&m,1);assert_eq!(h.drawn,2); // enabled, but size=1
   m.io[0x4c]=1;h.step(&m,2);assert_eq!(h.fallback,1);m.io[0x4c]=0;
   m.vram[..32].fill(0x22);h.step(&m,3);assert_eq!(h.fallback,2);assert!(h.pixels().iter().all(|c|*c==[255,0,0,255]));
   m.vram[..32].fill(0x11);m.io[0]=3;h.step(&m,4);assert_eq!(h.fallback,3);assert!(h.pixels().iter().all(|c|*c==[255,0,0,255]));
  }
 }
}
