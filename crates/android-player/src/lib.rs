//! Mobile player core with bounded optional compiled-block dispatch.
mod native;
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
        Ok(Self { machine, save_path, last_saved, native: None, blocks_run: 0, fallback_steps: 0 })
    }

    pub fn enable_native(&mut self, path: &std::path::Path) -> Result<usize,String> {
        let program=NativeProgram::new(&self.machine.bus.rom,path)?;
        let count=program.len(); self.native=Some(program); Ok(count)
    }

    pub fn frame(&mut self, pressed: u16, out: &mut [i32], audio: &mut [i16]) -> Result<usize, String> {
        if out.len() != WIDTH * HEIGHT {
            return Err("Wrong frame buffer size".into());
        }
        self.machine.bus.keys = !pressed & 0x3ff;
        if let Some(native)=&self.native {
            let (_,a,b)=native.frame(&mut self.machine); self.blocks_run+=a; self.fallback_steps+=b;
        } else { self.machine.run_frame(2_000_000); }
        if !self.machine.bus.frame_ready {
            self.machine.bus.audio_buf.clear();
            return Err("Guest frame stalled".into());
        }
        for (dst, &c) in out.iter_mut().zip(&self.machine.bus.framebuffer) {
            let e = |v: u16| ((v << 3) | (v >> 2)) as u32;
            *dst = (0xff000000 | (e(c & 31) << 16) | (e((c >> 5) & 31) << 8) | e((c >> 10) & 31)) as i32;
        }
        let count = self.machine.bus.audio_buf.len().min(audio.len()) & !1;
        audio[..count].copy_from_slice(&self.machine.bus.audio_buf[..count]);
        self.machine.bus.audio_buf.clear();
        Ok(count)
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
            if env.get_array_length(&pixels).map_err(|e| e.to_string())? as usize != WIDTH * HEIGHT ||
               env.get_array_length(&samples).map_err(|e| e.to_string())? < 4096 {
                return Err("Invalid frame or audio array length".into());
            }
            let mut guard = PLAYER.lock().map_err(|_| "Player lock failed".to_string())?;
            let player = guard.as_mut().ok_or("No cartridge loaded")?;
            let mut frame = [0i32; WIDTH * HEIGHT];
            let mut audio = [0i16; 4096];
            let n = player.frame(pressed as u16, &mut frame, &mut audio)?;
            env.set_int_array_region(&pixels, 0, &frame).map_err(|e| e.to_string())?;
            env.set_short_array_region(&samples, 0, &audio[..n]).map_err(|e| e.to_string())?;
            Ok(n)
        })();
        match result { Ok(n) => n as jint, Err(e) => fail(&mut env, e) }
    }

    #[no_mangle]
    pub extern "system" fn Java_io_github_gbarecomp_mobile_MainActivity_nativeExecuted(_: JNIEnv, _: JClass) -> jni::sys::jlong {
        PLAYER.lock().ok().and_then(|g|g.as_ref().map(|p|p.blocks_run)).unwrap_or(0) as jni::sys::jlong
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
}
