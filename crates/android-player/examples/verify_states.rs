//! Deterministic local-ROM snapshot test. No ROM or save data is exported.
use gba_android_player::{Player,WIDTH,HEIGHT};
use std::{path::PathBuf,time::Instant};
fn main()->Result<(),String>{
    let args:Vec<_>=std::env::args_os().collect();
    if args.len()!=3{return Err("usage: verify_states ROM libtcc.so".into())}
    let rom=std::fs::read(&args[1]).map_err(|e|e.to_string())?;
    let dir=std::env::temp_dir().join(format!("gba-state-replay-{}",std::process::id()));
    std::fs::create_dir(&dir).map_err(|e|e.to_string())?;
    let path=dir.join("game.sav");
    let mut p=Player::new(rom,path.clone())?;
    let n=p.enable_native(&PathBuf::from(&args[2]))?;
    let mut frame=vec![0;WIDTH*HEIGHT];let mut audio=vec![0;4096];
    let input=|i:usize|if i%90>=80&&i%90<82{8}else if i%90>=85&&i%90<87{1}else{0};
    for i in 0..600 { p.frame(input(i),&mut frame,&mut audio)?; }
    p.save_slot(0)?;
    let mut expected=Vec::new();let start=Instant::now();
    p.set_rewind(true)?;
    for i in 600..720 {p.frame(input(i),&mut frame,&mut audio)?;expected.push(frame.clone());}
    let count=p.rewind_samples();if count!=4{return Err(format!("Unexpected sample count {count}"))}
    if p.rewind_steps(3)?!=3{return Err("Rewind did not restore 3 samples".into())}
    for i in 660..720 {p.frame(input(i),&mut frame,&mut audio)?;if frame!=expected[i-600]{return Err(format!("rewind mismatch {i}"))}}
    let before=std::fs::read(&path).ok();
    p.load_slot(0)?;p.save()?;
    if std::fs::read(&path).ok()!=before{return Err("State load changed cartridge save".into())}
    for i in 600..720 {p.frame(input(i),&mut frame,&mut audio)?;if frame!=expected[i-600]{return Err(format!("slot mismatch {i}"))}}
    println!("PASS H&S slot and rewind matched 180 replay frames; {n} native blocks; {count} captures; elapsed_ms={}",start.elapsed().as_millis());
    std::fs::remove_dir_all(dir).map_err(|e|e.to_string())?;Ok(())
}
