use gba_android_player::{Player,WIDTH,HEIGHT};
use std::{fs,path::Path,time::Instant};
fn main()->Result<(),String>{
 let a:Vec<String>=std::env::args().collect();
 if a.len()!=8{return Err("ROM TCC START_STATE PACK INPUT TEMP_DIR NFRAMES".into())}
 let rom=fs::read(&a[1]).map_err(|e|e.to_string())?;
 let dir=Path::new(&a[6]);fs::create_dir_all(dir).map_err(|e|e.to_string())?;
 let mut players=Vec::new();
 for name in ["native","hd"]{
  let save=dir.join(format!("{name}.sav"));
  let slot=save.with_extension("slot1.rcstate");fs::copy(&a[3],&slot).map_err(|e|e.to_string())?;
  let mut p=Player::new(rom.clone(),save)?;
  p.enable_native(Path::new(&a[2]))?;p.load_slot(0)?;players.push(p);
 }
 let (native,high)=players.split_at_mut(1);let (native,high)=(&mut native[0],&mut high[0]);
 let scale=high.load_hd(&fs::read(&a[4]).map_err(|e|e.to_string())?)?;
 let mut plain=vec![0;WIDTH*HEIGHT];let mut hd=vec![0;high.display_pixels()];let mut aa=[0;4096];let mut bb=[0;4096];
 let keys:Vec<(usize,u16)>=fs::read_to_string(&a[5]).map_err(|e|e.to_string())?.lines().filter_map(|l|{let(i,k)=l.split_once(' ')?;Some((i.parse().ok()?,u16::from_str_radix(k,16).ok()?))}).collect();
 let mut key=0x3ff;let n:usize=a[7].parse().map_err(|_|"frames")?;if n<=100{return Err("At least 101 frames required".into())}
 let mut timer=0.0;let mut native_timer=0.0;let mut fallback=0u64;
 for i in 0..n{
   if let Some((_,k))=keys.iter().find(|(f,_)|*f==i){key=*k}
   let start=Instant::now();let na=native.frame(!key&0x3ff,&mut plain,&mut aa)?;
   if i>=100{native_timer+=start.elapsed().as_secs_f64()}
   let start=Instant::now();let nb=high.display_frame(!key&0x3ff,&mut hd,&mut bb)?;
   if i>=100{timer+=start.elapsed().as_secs_f64()}
   assert_eq!(na,nb);assert_eq!(&aa[..na],&bb[..nb]);
   let (_,f)=high.hd_stats().unwrap();
   if f!=fallback{
    for y in 0..HEIGHT{for x in 0..WIDTH{for dy in 0..scale{for dx in 0..scale{
     assert_eq!(hd[(y*scale+dy)*WIDTH*scale+x*scale+dx],plain[y*WIDTH+x]);
    }}}}fallback=f;
   }
   if i%25==0{native.save_slot(1)?;high.save_slot(1)?;
    assert_eq!(fs::read(dir.join("native.slot2.rcstate")).unwrap(),fs::read(dir.join("hd.slot2.rcstate")).unwrap());}
 }
 native.save_slot(1)?;high.save_slot(1)?;assert_eq!(fs::read(dir.join("native.slot2.rcstate")).unwrap(),fs::read(dir.join("hd.slot2.rcstate")).unwrap());
 let (drawn,fallback)=high.hd_stats().unwrap();
 println!("ANDROID PLAYER HOST {scale}x {n} guest frames, {drawn} HD and {fallback} exact native fallback; native {:.2} fps HD {:.2} fps; raw snapshot/audio parity", (n-100)as f64/native_timer,(n-100)as f64/timer);
 Ok(())
}
