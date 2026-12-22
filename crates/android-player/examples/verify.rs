//! Compare a local cartridge under the mobile dispatch and stock interpreter.
//! Inputs and saves stay on the user's device; no data is exported.
use gba_android_player::{Player, WIDTH, HEIGHT};
use std::{path::PathBuf,time::Instant};

fn main() -> Result<(),String> {
    let args:Vec<_>=std::env::args_os().collect();
    if args.len()!=4 {return Err("usage: verify ROM libtcc.so FRAMES".into())}
    let rom=std::fs::read(&args[1]).map_err(|e|e.to_string())?;
    let count:usize=args[3].to_string_lossy().parse().map_err(|_|"invalid frame count")?;
    let tmp=std::env::temp_dir().join(format!("gba-mobile-verify-{}",std::process::id()));
    std::fs::create_dir(&tmp).map_err(|e|e.to_string())?;
    let mut native=Player::new(rom.clone(),tmp.join("native.sav"))?;
    let mut interp=Player::new(rom,tmp.join("interp.sav"))?;
    let start=Instant::now();
    let blocks=native.enable_native(&PathBuf::from(&args[2]))?;
    println!("blocks={blocks} compile_ms={}",start.elapsed().as_millis());
    let mut a=vec![0;WIDTH*HEIGHT];let mut b=a.clone();let mut samples=vec![0;4096];
    let mut changes=0;let mut previous=a.clone();
    let start=Instant::now();
    for i in 0..count {
        let keys=if i%90>=80 && i%90<82 {8} else if i%90>=85 && i%90<87 {1} else {0};
        native.frame(keys,&mut a,&mut samples)?;
        interp.frame(keys,&mut b,&mut samples)?;
        if a!=b {return Err(format!("frame mismatch {i}"))}
        if a!=previous{changes+=1;previous.copy_from_slice(&a);}
        if i%100==99{println!("matched {} frames",i+1);}
    }
    println!("MATCH {count} frames, {changes} frame changes, native calls={}, fallback steps={}, elapsed_ms={}",native.blocks_run,native.fallback_steps,start.elapsed().as_millis());
    std::fs::remove_dir_all(tmp).map_err(|e|e.to_string())?;
    if count==0||native.blocks_run==0{return Err("No native execution observed".into())}
    Ok(())
}
