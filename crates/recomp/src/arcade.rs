//! Guest-triggered cartridge arcade. Both machine contexts run in this process;
//! only the foreground context advances; no nested process or save-state transfer.
use crate::{make_machine,rom_sha256,BlockTable,Machine,run_frame_native,InputScript,dump_frame,LIB_EXT};
use std::path::{Path,PathBuf};
const OUTER_SHA:&str="7837853d39adaf705bd545ebff7ebd5bdeb46f15085977f8405239e7dac29830";
const CHILD_SHA:&str="7d1d76efc87df45d9a8f9eca57769d252bef21a79025555e4882a9c7025a51ca";
pub const EXIT_MASK:u16=0x30c;
pub fn is_exit(keys:u16)->bool{keys&EXIT_MASK==0}
pub struct Slot{pub machine:Machine,pub native:Option<(libloading::Library,BlockTable)>,pub save_path:String,pub saved:Option<u64>}
pub fn load_slot(path:&str,sha:&str,save:Option<&str>,bios:Option<&[u8]>,outer:bool)->Result<Slot,String>{
 let rom=std::fs::read(path).map_err(|e|e.to_string())?;
 if rom_sha256(&rom)!=sha{return Err(format!("arcade cartridge identity mismatch: {path}"))}
 let stem=Path::new(path).file_stem().and_then(|x|x.to_str()).ok_or("ROM name")?;
 let libpath=format!("out/{stem}.{LIB_EXT}");let lib=unsafe{libloading::Library::new(&libpath)}.map_err(|e|e.to_string())?;
 let table=BlockTable::load(&lib)?;
 let mut machine=make_machine(rom,bios);
 machine.bus.arcade_enabled=outer;
 let save_path=save.map(str::to_owned).unwrap_or_else(||format!("{}.sav",path.trim_end_matches(".gba")));
 if Path::new(&save_path).exists(){let b=std::fs::read(&save_path).map_err(|e|e.to_string())?;machine.bus.load_save_data(&b);}
 Ok(Slot{machine,native:Some((lib,table)),save_path,saved:None})
}
pub fn outer_allowed(m:&Machine)->bool{rom_sha256(&m.bus.rom)==OUTER_SHA}
pub fn load_child(path:&str,bios:Option<&[u8]>)->Result<Slot,String>{load_slot(path,CHILD_SHA,None,bios,false)}
pub fn state_hash(m:&Machine)->u64{
 let mut h=0xcbf29ce484222325u64;
 let mut f=|bytes:&[u8]|{for b in bytes{h^=*b as u64;h=h.wrapping_mul(0x100000001b3);}};
 for a in [&m.bus.ewram,&m.bus.iwram,&m.bus.vram,&m.bus.palette,&m.bus.oam,&m.bus.io]{f(a);}
 for r in &m.cpu.regs{f(&r.to_le_bytes())}
 f(&m.bus.frames.to_le_bytes());f(&m.bus.clock.to_le_bytes());
 if let Some(s)=m.bus.save_data(){f(s)}
 h
}
fn step(slot:&mut Slot,keys:u16)->(u64,u64){
 slot.machine.bus.keys=keys;
 let p=&mut slot.machine as *mut Machine as *mut std::ffi::c_void;
 let (_,table)=slot.native.as_ref().unwrap();
 run_frame_native(&mut slot.machine,table,p,5_000_000)
}
fn shot(slot:&Slot,dir:&Path,name:&str)->Result<(),String>{dump_frame(&slot.machine,Some(dir.join(format!("{name}.ppm")).to_string_lossy().into_owned()))}
/// Deterministic actual input replay through the same two machines and guest MMIO command as play.
pub fn run(args:&[String])->Result<(),String>{
 if args.len()!=5{return Err("arcade HNS.gba GOKU.gba OUTER.sav INPUT.txt FRAMES".into())}
 let input=InputScript::load(&args[3])?;let ticks=args[4].parse::<u64>().map_err(|e|e.to_string())?;
 let mut outer=load_slot(&args[0],OUTER_SHA,Some(&args[2]),None,true)?;
 let mut child=load_slot(&args[1],CHILD_SHA,None,None,false)?;
 let mut inside=false;let mut suppress=false;let mut launch=0;let mut resume=0;let mut saved=None;let mut child_saved=None;
 let dir=PathBuf::from(std::env::var("RECOMP_ARCADE_CAPTURE").unwrap_or_else(|_|"arcade-captures".into()));std::fs::create_dir_all(&dir).map_err(|e|e.to_string())?;
 let mut n=[0u64;2];let mut f=[0u64;2];
 for tick in 0..ticks{
  let mut keys=input.keys_at(tick);
  if suppress{if keys==0x3ff{suppress=false;}keys=0x3ff;}
  if inside&&is_exit(keys){
   child.machine.bus.keys=0x3ff;let ch=state_hash(&child.machine);child_saved=Some(ch);shot(&child,&dir,&format!("child-exit-{resume}"))?;
   let before=state_hash(&outer.machine);if Some(before)!=saved{return Err("paused outer state changed".into())}
   eprintln!("ARCADE_RETURN host_tick={tick} outer_frame={} preserved={before:016x} child_frame={} child_state={ch:016x}",outer.machine.bus.frames,child.machine.bus.frames);
   shot(&outer,&dir,&format!("outer-return-{resume}"))?;resume+=1;inside=false;suppress=true;continue
  }
  let active=if inside{&mut child}else{&mut outer};let before=active.machine.bus.frames;let (nn,ff)=step(active,keys);if active.machine.bus.frames<=before{return Err("frame stalled".into())}
  n[inside as usize]+=nn;f[inside as usize]+=ff;
  if !inside&&outer.machine.bus.arcade_request{
   outer.machine.bus.arcade_request=false;outer.machine.bus.keys=0x3ff;
   let h=state_hash(&outer.machine);saved=Some(h);
   if let Some(ch)=child_saved {if ch!=state_hash(&child.machine){return Err("paused arcade state changed".into())}}
   shot(&outer,&dir,&format!("outer-launch-{launch}"))?;
   eprintln!("ARCADE_LAUNCH guest_mmio host_tick={tick} outer_frame={} frozen={h:016x} child_frame={}",outer.machine.bus.frames,child.machine.bus.frames);
   launch+=1;inside=true;suppress=true;
  }
  if tick%300==0&&inside{eprintln!("ARCADE_TICK {tick} child_frame={}",child.machine.bus.frames);}
  if let Ok(items)=std::env::var("RECOMP_ARCADE_SHOTS"){if items.split(',').any(|x|x.parse::<u64>().ok()==Some(tick)){shot(if inside{&child}else{&outer},&dir,&format!("tick-{tick}"))?;}}
 }
 shot(if inside{&child}else{&outer},&dir,"final")?;
 eprintln!("ARCADE_DONE launches={launch} returns={resume} outer_frames={} child_frames={} native_blocks={n:?} fallback_steps={f:?} inside={inside}",outer.machine.bus.frames,child.machine.bus.frames);
 Ok(())
}
