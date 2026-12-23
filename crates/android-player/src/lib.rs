//! Mobile player core with bounded optional compiled-block dispatch.
mod native;
mod hd;
use native::NativeProgram;
use gba_core::Machine;
#[cfg(test)] use gba_core::Bus;
use std::{fs, io::Write, path::PathBuf};

pub const WIDTH: usize = 240;
pub const HEIGHT: usize = 160;
pub const MAX_ROM: usize = 32 * 1024 * 1024;

pub struct Player {
    machine: Machine,
    save_path: PathBuf,
    last_saved: Option<Vec<u8>>,
    native: Option<NativeProgram>,
    pub blocks_run: u64,
    pub fallback_steps: u64,
    rewind: gba_core::state::RewindBuffer,
    rewind_enabled: bool,
    since_capture: u32,
    rewind_error: Option<String>,
    hd: Option<hd::Hd>,
    #[cfg(target_os = "android")] presentation: Vec<i32>,
}
impl Player {
    pub fn new(rom: Vec<u8>, save_path: PathBuf) -> Result<Self, String> {
        if rom.len() < 192 || rom.len() > MAX_ROM {
            return Err("ROM must be 192 bytes to 32 MiB".into());
        }
        let mut machine = Machine::new(rom);
        let mut last_saved = None;
        match fs::read(&save_path) {
            Ok(bytes) => {
                if machine.bus.save_data().map(|d| d.len()) != Some(bytes.len()) {
                    return Err("Existing save size does not match cartridge; left untouched".into());
                }
                machine.bus.load_save_data(&bytes);
                last_saved = Some(bytes);
            }
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => {}
            Err(e) => return Err(e.to_string()),
        }
        Ok(Self { machine, save_path, last_saved, native: None, blocks_run: 0, fallback_steps: 0, rewind: Default::default(), rewind_enabled: false, since_capture: 0, rewind_error: None, hd:None, #[cfg(target_os = "android")] presentation:Vec::new() })
    }

    pub fn enable_native(&mut self, path: &std::path::Path) -> Result<usize,String> {
        let program=NativeProgram::new(&self.machine.bus.rom,path)?;
        let count=program.len(); self.native=Some(program); Ok(count)
    }

    pub fn frame(&mut self, pressed:u16,out:&mut[i32],audio:&mut[i16])->Result<usize,String>{
        if out.len()!=WIDTH*HEIGHT{return Err("Wrong frame buffer size".into())}
        let n=self.advance_frame(pressed,audio)?;
        self.copy_frame(out);Ok(n)
    }
    pub fn load_hd(&mut self,pack:&[u8])->Result<usize,String>{
        // Parse fully before changing the active presentation.
        let h=hd::Hd::load(&self.machine.bus.rom,pack)?;
        let scale=h.scale();self.hd=Some(h);Ok(scale)
    }
    pub fn disable_hd(&mut self){self.hd=None}
    pub fn hd_stats(&self)->Option<(u64,u64)>{self.hd.as_ref().map(|h|(h.drawn,h.fallback))}
    pub fn display_scale(&self)->usize{self.hd.as_ref().map_or(1,|h|h.scale())}
    pub fn display_pixels(&self)->usize{WIDTH*HEIGHT*self.display_scale()*self.display_scale()}
    pub fn display_frame(&mut self,pressed:u16,out:&mut[i32],audio:&mut[i16])->Result<usize,String>{
        if out.len()!=self.display_pixels(){return Err("Wrong display buffer size".into())}
        let n=self.advance_frame(pressed,audio)?;
        self.copy_display(out);Ok(n)
    }
    fn copy_display(&mut self,out:&mut[i32]){
        if let Some(h)=&mut self.hd{
            h.step(&self.machine.bus,self.machine.bus.frames);
            h.copy_argb(out);
        }else{self.copy_frame(out)}
    }
    pub fn rewind_display_frame(&mut self,samples:usize,out:&mut[i32])->Result<usize,String>{
        if out.len()!=self.display_pixels(){return Err("Wrong rewind display buffer size".into())}
        let n=self.rewind_steps(samples)?;
        if n>0{self.copy_display(out)}
        Ok(n)
    }
    fn advance_frame(&mut self,pressed:u16,audio:&mut[i16])->Result<usize,String>{
        self.machine.bus.keys = !pressed & 0x3ff;
        if let Some(native)=&self.native {
            let (_,a,b)=native.frame(&mut self.machine); self.blocks_run+=a; self.fallback_steps+=b;
        } else { self.machine.run_frame(2_000_000); }
        if !self.machine.bus.frame_ready {
            self.machine.bus.audio_buf.clear();
            return Err("Guest frame stalled".into());
        }
        let count = self.machine.bus.audio_buf.len().min(audio.len()) & !1;
        audio[..count].copy_from_slice(&self.machine.bus.audio_buf[..count]);
        self.machine.bus.audio_buf.clear();
        if self.rewind_enabled {
            self.since_capture+=1;
            if self.since_capture>=30 {
                self.since_capture=0;
                if let Err(e)=self.rewind.capture(&self.machine){
                    self.rewind_enabled=false;self.rewind.clear();self.rewind_error=Some(e);
                }
            }
        }
        Ok(count)
    }

    fn copy_frame(&self,out:&mut [i32]) {
        for (dst, &c) in out.iter_mut().zip(&self.machine.bus.framebuffer) {
            let e = |v: u16| ((v << 3) | (v >> 2)) as u32;
            *dst = (0xff000000 | (e(c & 31) << 16) | (e((c >> 5) & 31) << 8) | e((c >> 10) & 31)) as i32;
        }
    }
    /// Restore samples and copy precisely that snapshot's LCD, without running
    /// another guest frame or changing the capture/backup semantics.
    pub fn rewind_frame(&mut self,samples:usize,out:&mut [i32])->Result<usize,String>{
        if out.len()!=WIDTH*HEIGHT{return Err("Wrong frame buffer size".into())}
        let n=self.rewind_steps(samples)?;
        if n>0{self.copy_frame(out);}
        Ok(n)
    }

    pub fn reset(&mut self) -> Result<(), String> {
        self.save()?;
        let mut replacement=Machine::new(self.machine.bus.rom.clone());
        match fs::read(&self.save_path) {
            Ok(backup)=>{
                if replacement.bus.save_data().map(|d|d.len())!=Some(backup.len()){return Err("Save size changed".into());}
                replacement.bus.load_save_data(&backup); self.last_saved=Some(backup);
            }
            Err(e) if e.kind()==std::io::ErrorKind::NotFound=>{self.last_saved=None;}
            Err(e)=>return Err(e.to_string())
        }
        self.machine=replacement;
        self.blocks_run=0; self.fallback_steps=0;self.rewind.clear();self.since_capture=0;
        Ok(())
    }

    fn slot_path(&self,slot:u32)->Result<PathBuf,String>{
        if slot>4{return Err("Invalid save state slot".into())}
        Ok(self.save_path.with_extension(format!("slot{}.rcstate",slot+1)))
    }
    pub fn slot_mask(&self)->u32{
        (0..5).fold(0,|flags,n|if self.slot_path(n).map(|p|p.is_file()).unwrap_or(false){flags|1<<n}else{flags})
    }
    pub fn save_slot(&self,slot:u32)->Result<(),String>{
        let path=self.slot_path(slot)?;
        let bytes=self.machine.save_state()?;
        let tmp=path.with_extension("rcstate.tmp");
        let mut f=fs::File::create(&tmp).map_err(|e|e.to_string())?;
        f.write_all(&bytes).and_then(|_|f.sync_all()).map_err(|e|e.to_string())?;
        fs::rename(tmp,path).map_err(|e|e.to_string())?;
        Ok(())
    }
    /// Preserve the real cartridge save before installing a snapshot. Restored
    /// backup bytes become the autosave comparison baseline, not the disk file.
    pub fn load_slot(&mut self,slot:u32)->Result<(),String>{
        let path=self.slot_path(slot)?;
        if fs::metadata(&path).map_err(|e|e.to_string())?.len()>gba_core::state::MAX_STATE as u64{return Err("State file exceeds size limit".into())}
        let state=fs::read(path).map_err(|e|e.to_string())?;
        let mut candidate=Machine::new(self.machine.bus.rom.clone());
        candidate.load_state(&state)?;
        self.save()?;
        self.machine=candidate; self.last_saved=self.machine.bus.save_data().map(|d|d.to_vec());
        self.rewind.clear(); self.since_capture=0;
        Ok(())
    }
    pub fn set_rewind(&mut self, enabled:bool)->Result<(),String>{
        if enabled && !self.rewind_enabled{self.machine.save_state()?;}
        if enabled!=self.rewind_enabled {self.rewind.clear();self.since_capture=0;}
        self.rewind_enabled=enabled;self.rewind_error=None;Ok(())
    }
    pub fn rewind_samples(&self)->usize{self.rewind.len()}
    pub fn rewind_steps(&mut self,samples:usize)->Result<usize,String>{
        if let Some(e)=self.rewind_error.as_ref(){return Err(e.clone())}
        if !self.rewind_enabled||self.rewind.is_empty(){return Ok(0)}
        self.save()?;
        let n=self.rewind.rewind_steps(&mut self.machine,samples)?;
        if n>0{self.last_saved=self.machine.bus.save_data().map(|d|d.to_vec());self.since_capture=0;}
        Ok(n)
    }

    /// Return current cartridge backup bytes, not a whole-machine save state.
    pub fn export_save(&mut self) -> Result<Vec<u8>, String> {
        self.save()?;
        self.machine.bus.save_data().map(|b| b.to_vec()).ok_or("This cartridge has no detected save medium".into())
    }

    /// Import exactly the detected backup size. Preserve the current .sav in a
    /// separate private backup before replacing it; reset the cartridge while
    /// retaining only the native code generated from the identical ROM.
    pub fn import_save(&mut self, bytes: &[u8]) -> Result<(), String> {
        if self.machine.bus.save_data().map(|d| d.len()) != Some(bytes.len()) {
            return Err("Imported save size does not match this cartridge".into());
        }
        let mut replacement = Machine::new(self.machine.bus.rom.clone());
        replacement.bus.load_save_data(bytes);
        self.save()?;
        match fs::read(&self.save_path) {
        Ok(old) => {
            let backup = self.save_path.with_extension(format!("sav.backup.{}", std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_err(|e|e.to_string())?.as_nanos()));
            let mut file = fs::OpenOptions::new().write(true).create_new(true).open(&backup).map_err(|e|e.to_string())?;
            file.write_all(&old).and_then(|_|file.sync_all()).map_err(|e|e.to_string())?;
        }
        Err(e) if e.kind()==std::io::ErrorKind::NotFound=>{}
        Err(e)=>return Err(e.to_string()),
        }
        let tmp = self.save_path.with_extension("sav.import.tmp");
        let mut f = fs::File::create(&tmp).map_err(|e|e.to_string())?;
        f.write_all(bytes).and_then(|_|f.sync_all()).map_err(|e|e.to_string())?;
        fs::rename(&tmp,&self.save_path).map_err(|e|e.to_string())?;
        self.machine = replacement;
        self.last_saved = Some(bytes.to_vec());
        self.blocks_run=0;
        self.fallback_steps=0; self.rewind.clear();self.since_capture=0;
        Ok(())
    }

    pub fn save(&mut self) -> Result<(), String> {
        let Some(bytes) = self.machine.bus.save_data() else { return Ok(()) };
        // Don't create a new blank save merely by booting a cartridge.
        if self.last_saved.as_deref() == Some(bytes) ||
           (self.last_saved.is_none() && bytes.iter().all(|&b| b == 0xff)) {
            return Ok(());
        }
        let tmp = self.save_path.with_extension("sav.tmp");
        let mut f = fs::File::create(&tmp).map_err(|e| e.to_string())?;
        f.write_all(bytes).and_then(|_| f.sync_all()).map_err(|e| e.to_string())?;
        fs::rename(&tmp, &self.save_path).map_err(|e| e.to_string())?;
        self.last_saved = Some(bytes.to_vec());
        Ok(())
    }
}

#[cfg(target_os = "android")]
mod jni_bridge {
    use super::*;
    use jni::{JNIEnv, objects::{JByteArray, JClass, JIntArray, JShortArray, JString}, sys::jint};
    use std::sync::Mutex;

    static PLAYER: Mutex<Option<Player>> = Mutex::new(None);

    fn fail(env: &mut JNIEnv, msg: String) -> jint {
        let _ = env.throw_new("java/lang/IllegalStateException", msg);
        -1
    }

    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeOpen(
        mut env: JNIEnv, _: JClass, rom: JByteArray, save: JString, compiler: JString,
    ) -> jint {
        let result = (|| -> Result<usize, String> {
            let n = env.get_array_length(&rom).map_err(|e| e.to_string())? as usize;
            if !(192..=MAX_ROM).contains(&n) { return Err("Invalid ROM length".into()); }
            let rom = env.convert_byte_array(rom).map_err(|e| e.to_string())?;
            let save: String = env.get_string(&save).map_err(|e| e.to_string())?.into();
            let mut guard = PLAYER.lock().map_err(|_| "Player lock failed".to_string())?;
            if let Some(old) = guard.as_mut() { old.save()?; }
            let mut player = Player::new(rom, PathBuf::from(save))?;
            let compiler: String=env.get_string(&compiler).map_err(|e|e.to_string())?.into();
            let count=if compiler.is_empty(){0}else{player.enable_native(std::path::Path::new(&compiler)).unwrap_or(0)};
            *guard = Some(player);
            Ok(count)
        })();
        match result { Ok(n) => n as jint, Err(e) => fail(&mut env, e) }
    }

    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeFrame(
        mut env: JNIEnv, _: JClass, pressed: jint, pixels: JIntArray, samples: JShortArray,
    ) -> jint {
        let result = (|| -> Result<usize, String> {
            if env.get_array_length(&samples).map_err(|e| e.to_string())? < 4096 {
                return Err("Invalid frame or audio array length".into());
            }
            let mut guard = PLAYER.lock().map_err(|_| "Player lock failed".to_string())?;
            let player = guard.as_mut().ok_or("No cartridge loaded")?;
            let pixels_len=player.display_pixels();
            if env.get_array_length(&pixels).map_err(|e|e.to_string())? as usize!=pixels_len{return Err("Wrong display buffer size".into())}
            let mut frame=std::mem::take(&mut player.presentation);
            frame.resize(pixels_len,0);
            let mut audio=[0i16;4096];
            let rendered=player.display_frame(pressed as u16,&mut frame,&mut audio)
                .and_then(|n|{env.set_int_array_region(&pixels,0,&frame).map_err(|e|e.to_string())?;Ok(n)});
            player.presentation=frame;
            let n=rendered?;
            env.set_short_array_region(&samples, 0, &audio[..n]).map_err(|e| e.to_string())?;
            Ok(n)
        })();
        match result { Ok(n) => n as jint, Err(e) => fail(&mut env, e) }
    }

    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeLoadHd(mut env:JNIEnv,_:JClass,pack:JByteArray)->jint{
        let result=(||->Result<usize,String>{
            let n=env.get_array_length(&pack).map_err(|e|e.to_string())? as usize;
            if n>hd::Hd::MAX_PACK{return Err("HD pack exceeds size limit".into())}
            let bytes=env.convert_byte_array(pack).map_err(|e|e.to_string())?;
            let mut guard=PLAYER.lock().map_err(|_|"Player lock failed".to_string())?;
            guard.as_mut().ok_or("No cartridge loaded".to_string())?.load_hd(&bytes)
        })();
        match result{Ok(v)=>v as jint,Err(e)=>fail(&mut env,e)}
    }
    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeDisableHd(mut env:JNIEnv,_:JClass)->jint{
        on_player(&mut env,|p|{p.disable_hd();p.presentation=Vec::new();Ok(1)})
    }

    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeExecuted(_: JNIEnv, _: JClass) -> jni::sys::jlong {
        PLAYER.lock().ok().and_then(|g|g.as_ref().map(|p|p.blocks_run)).unwrap_or(0) as jni::sys::jlong
    }

    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeExportSave(mut env: JNIEnv, _: JClass) -> jni::sys::jbyteArray {
        let result = (|| -> Result<Vec<u8>, String> {
            let mut guard=PLAYER.lock().map_err(|_|"Player lock failed".to_string())?;
            guard.as_mut().ok_or("No cartridge loaded".to_string())?.export_save()
        })();
        match result {
            Ok(data) => match env.byte_array_from_slice(&data) {
                Ok(a)=>a.into_raw(),
                Err(e)=>{fail(&mut env,e.to_string());std::ptr::null_mut()}
            },
            Err(e)=>{fail(&mut env,e);std::ptr::null_mut()}
        }
    }

    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeImportSave(mut env: JNIEnv, _: JClass, input: JByteArray) -> jint {
        let result=(|| -> Result<(), String> {
            let n=env.get_array_length(&input).map_err(|e|e.to_string())?;
            if n<=0 || n>1024*1024{return Err("Invalid cartridge save size".into())}
            let data=env.convert_byte_array(input).map_err(|e|e.to_string())?;
            let mut guard=PLAYER.lock().map_err(|_|"Player lock failed".to_string())?;
            guard.as_mut().ok_or("No cartridge loaded".to_string())?.import_save(&data)
        })();
        match result {Ok(())=>0,Err(e)=>fail(&mut env,e)}
    }

    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeReset(mut env: JNIEnv, _: JClass) -> jint {
        let result=PLAYER.lock().map_err(|_|"Player lock failed".to_string()).and_then(|mut g|g.as_mut().ok_or("No cartridge loaded".to_string())?.reset());
        match result {Ok(())=>0,Err(e)=>fail(&mut env,e)}
    }

    fn on_player(env:&mut JNIEnv, operation: impl FnOnce(&mut Player)->Result<jint,String>)->jint {
        let result=PLAYER.lock().map_err(|_|"Player lock failed".to_string())
            .and_then(|mut g|operation(g.as_mut().ok_or("No cartridge loaded".to_string())?));
        match result { Ok(v)=>v,Err(e)=>fail(env,e) }
    }
    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeSlotMask(mut env:JNIEnv,_:JClass)->jint{
        on_player(&mut env,|p|Ok(p.slot_mask() as jint))
    }
    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeSaveSlot(mut env:JNIEnv,_:JClass,slot:jint)->jint{
        on_player(&mut env,|p|{p.save_slot(slot as u32)?;Ok(0)})
    }
    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeLoadSlot(mut env:JNIEnv,_:JClass,slot:jint)->jint{
        on_player(&mut env,|p|{p.load_slot(slot as u32)?;Ok(0)})
    }
    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeRewindEnable(mut env:JNIEnv,_:JClass,enable:jint)->jint{
        on_player(&mut env,|p|{p.set_rewind(enable!=0)?;Ok(0)})
    }
    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeRewindAvailable(mut env:JNIEnv,_:JClass)->jint{
        on_player(&mut env,|p|Ok(p.rewind_samples() as jint))
    }
    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeRewind(mut env:JNIEnv,_:JClass,steps:jint)->jint{
        on_player(&mut env,|p|Ok(p.rewind_steps(steps.clamp(1,32) as usize)? as jint))
    }

    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeRewindFrame(mut env:JNIEnv,_:JClass,steps:jint,pixels:JIntArray)->jint {
        let result=(||->Result<usize,String>{
            let mut guard=PLAYER.lock().map_err(|_|"Player lock failed".to_string())?;
            let p=guard.as_mut().ok_or("No cartridge loaded")?;
            let pixels_len=p.display_pixels();
            if env.get_array_length(&pixels).map_err(|e|e.to_string())? as usize!=pixels_len{return Err("Wrong rewind display buffer size".into())}
            let mut frame=std::mem::take(&mut p.presentation);frame.resize(pixels_len,0);
            let rendered=p.rewind_display_frame(steps.clamp(1,32) as usize,&mut frame)
                .and_then(|n|{if n>0{env.set_int_array_region(&pixels,0,&frame).map_err(|e|e.to_string())?;}Ok(n)});
            p.presentation=frame;rendered
        })();
        match result{Ok(n)=>n as jint,Err(e)=>fail(&mut env,e)}
    }

    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeSave(mut env: JNIEnv, _: JClass) -> jint {
        let result = PLAYER.lock().map_err(|_| "Player lock failed".to_string())
            .and_then(|mut g| if let Some(p) = g.as_mut() { p.save() } else { Ok(()) });
        match result { Ok(()) => 0, Err(e) => fail(&mut env, e) }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn rom() -> Vec<u8> {
        let mut r = vec![0;4096];
        for (at, word) in [(0,0xea00002eu32),(0xc0,0xe3a03405),(0xc4,0xe3a0401f),(0xc8,0xe1c340b0),(0xcc,0xeafffffe)] {
            r[at..at+4].copy_from_slice(&word.to_le_bytes());
        }
        r
    }
    #[test]
    fn hd_player_preserves_guest_frames_snapshot_and_rewind(){
        let r=rom();let dir=std::env::temp_dir().join(format!("gba-hd-player-{}",std::process::id()));
        fs::create_dir_all(&dir).unwrap();
        let mut plain=Player::new(r.clone(),dir.join("native.sav")).unwrap();
        let mut high=Player::new(r.clone(),dir.join("hd.sav")).unwrap();
        let pack=hd::fixture_pack(&r,2,&hd::fixture_tiles(2),&[],&[]);
        assert_eq!(high.load_hd(&pack).unwrap(),2);
        assert!(high.load_hd(b"invalid").is_err());assert_eq!(high.display_scale(),2);
        assert!(high.display_frame(0,&mut [0;WIDTH*HEIGHT],&mut [0;4096]).is_err());
        assert_eq!(high.machine.bus.frames,0);
        let mut a=vec![0;WIDTH*HEIGHT];let mut b=vec![0;WIDTH*HEIGHT*4];let mut aud1=[0;4096];let mut aud2=[0;4096];
        plain.set_rewind(true).unwrap();high.set_rewind(true).unwrap();
        for _ in 0..65{
            let na=plain.frame(1,&mut a,&mut aud1).unwrap();
            let nb=high.display_frame(1,&mut b,&mut aud2).unwrap();
            assert_eq!(na,nb);assert_eq!(&aud1[..na],&aud2[..nb]);
            assert_eq!(plain.machine.bus.framebuffer,high.machine.bus.framebuffer);
            for y in 0..HEIGHT{for x in 0..WIDTH{
                for dy in 0..2{for dx in 0..2{assert_eq!(b[(2*y+dy)*WIDTH*2+2*x+dx],a[y*WIDTH+x]);}}
            }}
        }
        assert_eq!(high.machine.save_state().unwrap(),plain.machine.save_state().unwrap());
        let n=plain.rewind_frame(1,&mut a).unwrap();
        assert_eq!(n,high.rewind_display_frame(1,&mut b).unwrap());assert!(n>0);
        assert_eq!(high.machine.save_state().unwrap(),plain.machine.save_state().unwrap());
        high.disable_hd();assert_eq!(high.display_scale(),1);
        assert_eq!(Player::new(r,dir.join("new.sav")).unwrap().display_scale(),1);
        fs::remove_dir_all(dir).unwrap();
    }
    #[test]
    fn expected_red_frame_and_active_low_input() {
        let mut p = Player::new(rom(), std::env::temp_dir().join("gba-mobile-no-save-fixture.sav")).unwrap();
        let mut pix = [0;WIDTH*HEIGHT]; let mut audio=[0;4096];
        let n = p.frame(1, &mut pix, &mut audio).unwrap();
        assert_eq!(p.machine.bus.keys, 0x3fe);
        assert!(n > 0);
        p.frame(0, &mut pix, &mut audio).unwrap();
        assert!(pix.iter().all(|&c| c as u32 == 0xffff0000));
    }
    #[test]
    fn native_differential_when_compiler_supplied() {
        let Some(path)=std::env::var_os("GBA_TEST_TCC_LIB") else { return };
        let mut n=Player::new(rom(),std::env::temp_dir().join("gba-native-fixture.sav")).unwrap();
        let mut i=Player::new(rom(),std::env::temp_dir().join("gba-interp-fixture.sav")).unwrap();
        assert!(n.enable_native(std::path::Path::new(&path)).unwrap()>0);
        let mut a=[0;WIDTH*HEIGHT];let mut b=[0;WIDTH*HEIGHT];let mut audio=[0;4096];
        for _ in 0..8 {n.frame(0,&mut a,&mut audio).unwrap();i.frame(0,&mut b,&mut audio).unwrap();assert_eq!(a,b);}
        assert!(n.blocks_run>0);
        assert!(a.iter().all(|&x|x as u32==0xffff0000));
    }
    #[test]
    fn flash_save_reopens_and_rejects_wrong_size() {
        let mut r=rom(); r[0x300..0x30d].copy_from_slice(b"FLASH1M_V103\0");
        let dir=std::env::temp_dir().join(format!("gba-mobile-save-test-{}",std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let path=dir.join("test.sav");
        let _=fs::remove_file(&path);
        let mut p=Player::new(r.clone(), path.clone()).unwrap();
        assert_eq!(p.machine.bus.save_data().unwrap().len(),131072);
        // Real flash command sequence to program one byte.
        for (addr,val) in [(0x0e005555,0xaa),(0x0e002aaa,0x55),(0x0e005555,0xa0),(0x0e000001,0x42)] {
            p.machine.bus.write8(addr,val);
        }
        p.save().unwrap();
        assert_eq!(fs::read(&path).unwrap()[1],0x42);
        let p=Player::new(r.clone(),path.clone()).unwrap();
        assert_eq!(p.machine.bus.save_data().unwrap()[1],0x42);
        fs::write(&path,[1,2,3]).unwrap();
        assert!(Player::new(r,path.clone()).is_err());
        assert_eq!(fs::read(&path).unwrap(),[1,2,3]);
        fs::remove_dir_all(dir).unwrap();
    }
    #[test]
    fn import_export_retains_old_file_and_cold_reopens() {
        let mut r=rom(); r[0x300..0x30d].copy_from_slice(b"FLASH1M_V103\0");
        let dir=std::env::temp_dir().join(format!("gba-import-test-{}",std::process::id()));
        fs::create_dir_all(&dir).unwrap();
        let path=dir.join("test.sav");
        let mut old=vec![0xff;131072]; old[123]=0x42;
        fs::write(&path,&old).unwrap();
        let mut p=Player::new(r.clone(),path.clone()).unwrap();
        assert_eq!(p.export_save().unwrap(),old);
        assert!(p.import_save(&[1,2,3]).is_err());
        assert_eq!(fs::read(&path).unwrap(),old);
        let mut next=old.clone();next[123]=0x17;
        p.import_save(&next).unwrap();
        assert_eq!(p.export_save().unwrap(),next);
        assert_eq!(Player::new(r,path.clone()).unwrap().export_save().unwrap(),next);
        let backups:Vec<_>=fs::read_dir(&dir).unwrap().map(|e|e.unwrap().path()).filter(|p|p.file_name().unwrap().to_string_lossy().contains("backup")).collect();
        assert_eq!(backups.len(),1);
        assert_eq!(fs::read(&backups[0]).unwrap(),old);
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn slots_and_rewind_do_not_replace_cartridge_save() {
        let mut r=rom();r[0x300..0x30d].copy_from_slice(b"FLASH1M_V103\0");
        let dir=std::env::temp_dir().join(format!("gba-state-test-{}",std::process::id()));
        fs::create_dir_all(&dir).unwrap();
        let path=dir.join("test.sav");
        let mut a=vec![0xff;131072];a[15]=0x42;fs::write(&path,&a).unwrap();
        let mut p=Player::new(r,path.clone()).unwrap();
        p.save_slot(0).unwrap();assert_eq!(p.slot_mask(),1);
        p.set_rewind(true).unwrap();
        p.rewind.capture(&p.machine).unwrap();
        let mut b=a.clone();b[15]=0x99;
        p.machine.bus.load_save_data(&b);p.save().unwrap();
        assert_eq!(fs::read(&path).unwrap(),b);
        assert_eq!(p.rewind_steps(1).unwrap(),1);p.save().unwrap();
        assert_eq!(p.machine.bus.save_data().unwrap(),a);
        assert_eq!(fs::read(&path).unwrap(),b);
        p.load_slot(0).unwrap();p.save().unwrap();
        assert_eq!(fs::read(&path).unwrap(),b);
        p.reset().unwrap();assert_eq!(p.machine.bus.save_data().unwrap(),b);
        p.set_rewind(true).unwrap();
        p.rewind.capture(&p.machine).unwrap();p.machine.bus.load_save_data(&a);p.rewind.capture(&p.machine).unwrap();
        assert_eq!(p.rewind_steps(2).unwrap(),2); assert_eq!(p.machine.bus.save_data().unwrap(),b);
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn rewind_frame_copies_restored_lcd_without_advancing(){
        let dir=std::env::temp_dir().join(format!("gba-rewind-lcd-{}",std::process::id()));
        fs::create_dir_all(&dir).unwrap();
        let mut p=Player::new(rom(),dir.join("test.sav")).unwrap();
        p.set_rewind(true).unwrap();
        p.machine.bus.framebuffer[0]=0x001f;
        let saved=p.machine.save_state().unwrap();
        p.rewind.capture(&p.machine).unwrap();
        p.machine.bus.framebuffer[0]=0x03e0;
        assert!(p.rewind_frame(1,&mut [0i32;1]).is_err());
        assert_eq!(p.rewind_samples(),1);
        let mut pixels=vec![0;WIDTH*HEIGHT];
        assert_eq!(p.rewind_frame(1,&mut pixels).unwrap(),1);
        assert_eq!(pixels[0] as u32,0xffff0000);
        assert_eq!(p.machine.save_state().unwrap(),saved);
        assert_eq!(p.rewind_frame(1,&mut pixels).unwrap(),0);
        fs::remove_dir_all(dir).unwrap();
    }

}
