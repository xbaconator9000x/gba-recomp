//! Compile bounded guest-derived C in process. Only the app's bundled libtcc
//! is loaded; user-selected files are never loaded as host executables.
use gba_core::{capi::{RcgBlock, RT_API, RtApi}, Machine};
use recomp_core::{analyze::{View, analyze_bounded}, emit::emit_c_chunked};
use std::{ffi::{c_char, c_int, c_void, CString}, path::Path};

type Delete = unsafe extern "C" fn(*mut c_void);
type BlockFn = extern "C" fn(*const RtApi, *mut c_void) -> u32;

pub struct NativeProgram {
    // Address remains valid while state and bundled library are retained.
    state: usize,
    delete: Delete,
    blocks: Vec<RcgBlock>,
    _compiler: libloading::Library,
}
impl Drop for NativeProgram {
    fn drop(&mut self) { unsafe { (self.delete)(self.state as *mut c_void) }; }
}
impl NativeProgram {
    pub fn new(rom: &[u8], compiler: &Path) -> Result<Self,String> {
        let view = View { rom, ewram: None, iwram: None, bios: None };
        // Bounded first launch; later milestones will profile and cache
        // actual runtime entries, not claim full game coverage.
        let analysis = analyze_bounded(&view, &[], 25_000, 150_000);
        if analysis.blocks.is_empty() { return Err("No native blocks found".into()); }
        unsafe {
            let lib=libloading::Library::new(compiler).map_err(|e|e.to_string())?;
            macro_rules! sym { ($s:literal,$t:ty) => { *lib.get::<$t>(concat!($s,"\0").as_bytes()).map_err(|e|e.to_string())? }; }
            let new=sym!("tcc_new",unsafe extern "C" fn()->*mut c_void);
            let delete=sym!("tcc_delete",Delete);
            let options=sym!("tcc_set_options",unsafe extern "C" fn(*mut c_void,*const c_char)->c_int);
            let output=sym!("tcc_set_output_type",unsafe extern "C" fn(*mut c_void,c_int)->c_int);
            let compile=sym!("tcc_compile_string",unsafe extern "C" fn(*mut c_void,*const c_char)->c_int);
            let relocate=sym!("tcc_relocate",unsafe extern "C" fn(*mut c_void)->c_int);
            let symbol=sym!("tcc_get_symbol",unsafe extern "C" fn(*mut c_void,*const c_char)->*mut c_void);
            let state=new();
            if state.is_null(){return Err("Compiler initialisation failed".into())}
            let mut program=Self{state:state as usize,delete,blocks:vec![],_compiler:lib};
            let opts=CString::new("-nostdlib -nostdinc").unwrap();
            if options(state,opts.as_ptr())<0 || output(state,1)<0 {return Err("Compiler setup failed".into())}
            let mut size=0usize;
            emit_c_chunked(&analysis,&view,8<<20,|c,_| {
                size+=c.len();
                if size>64<<20{return Err("Mobile translation budget exceeded".into())}
                let c=c.replace("#include <stdint.h>", "typedef unsigned char uint8_t; typedef signed char int8_t; typedef unsigned short uint16_t; typedef signed short int16_t; typedef unsigned int uint32_t; typedef unsigned long long uint64_t; typedef signed int int32_t; typedef signed long long int64_t;");
                let c=CString::new(c).map_err(|e|e.to_string())?;
                if compile(state,c.as_ptr())<0{return Err("Compiler rejected generated C".into())}
                Ok(())
            })?;
            if relocate(state)<0{return Err("Native relocation failed".into())}
            let count=symbol(state,c"rcg_block_count".as_ptr()).cast::<u64>();
            let table=symbol(state,c"rcg_blocks".as_ptr()).cast::<RcgBlock>();
            if count.is_null()||table.is_null()||*count as usize != analysis.blocks.len() {return Err("Invalid native block table".into())}
            program.blocks=std::slice::from_raw_parts(table,*count as usize).to_vec();
            if program.blocks.windows(2).any(|w| w[0].key>=w[1].key){return Err("Unsorted native block table".into())}
            Ok(program)
        }
    }

    pub fn len(&self)->usize { self.blocks.len() }
    fn get(&self,key:u32)->Option<BlockFn>{
        self.blocks.binary_search_by_key(&key,|b|b.key).ok().map(|i|self.blocks[i].func)
    }
    pub fn frame(&self,m:&mut Machine)->(bool,u64,u64){
        m.bus.frame_ready=false;
        let mut native=0; let mut fallback=0;
        for _ in 0..2_000_000 {
            if m.bus.frame_ready {return (true,native,fallback)}
            if m.bus.halted || (!m.bus.real_bios && m.cpu.regs[15]==gba_core::machine::IRQ_RETURN_ADDR && m.cpu.mode()==gba_core::Mode::Irq)
               || (m.bus.irq_pending()&&!m.cpu.flag(gba_core::cpu::FLAG_I)) {
                m.step(); continue;
            }
            let key=m.cpu.regs[15]|u32::from(m.cpu.thumb());
            if let Some(f)=self.get(key) {
                f(&RT_API,(m as *mut Machine).cast());
                native+=1;
            } else { m.step(); fallback+=1; }
        }
        (m.bus.frame_ready,native,fallback)
    }
}
