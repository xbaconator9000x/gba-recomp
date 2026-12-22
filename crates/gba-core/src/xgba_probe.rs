//! XGBA R7 compatibility experiment. Opt-in host supplies verified immutable
//! resource blobs; guest writes only bounded 32-bit MMIO request registers.
use std::collections::BTreeMap;
pub const BASE:u32=0x04ff8000;
pub struct XgbaProbe {
    pub resources:BTreeMap<String,Vec<u8>>,
    pub id:u32, pub dst:u32, pub cap:u32, pub status:u32, pub length:u32,
    pub success:u32,pub failed:u32,
}
impl XgbaProbe {
 pub fn new(resources:BTreeMap<String,Vec<u8>>)->Self {Self{resources,id:0,dst:0,cap:0,status:0,length:0,success:0,failed:0}}
 pub fn read(&self,a:u32)->Option<u32>{Some(match a.checked_sub(BASE)?{
  0=>0x58474241,4=>1,24=>self.status,28=>self.length,_=>return None
 })}
 pub fn range(a:u32,n:u32)->bool{a>=0x02000000&&n<=0x40000&&(a-0x02000000)<=0x40000-n}
 pub fn command(&mut self,val:u32,ewram:&mut[u8],dma_busy:bool){
  self.length=0;
  let r=(||->Result<(String,&[u8]),u32>{
   if val!=1{return Err(2)}
   if self.cap==0||self.cap>16384||!Self::range(self.dst,self.cap){return Err(3)}
   if dma_busy{return Err(6)}
   if !Self::range(self.id,1){return Err(4)}
   let start=(self.id-0x02000000) as usize;
   let scan=&ewram[start..(start+129).min(ewram.len())];
   let n=scan.iter().position(|b|*b==0).ok_or(4u32)?;
   if n==0||n>128||!scan[..n].iter().enumerate().all(|(i,b)|b.is_ascii_alphanumeric()||(i>0&&matches!(*b,b'.'|b'_'|b'-'))){return Err(4)}
   let name=std::str::from_utf8(&scan[..n]).map_err(|_|4u32)?.to_owned();
   let data=self.resources.get(&name).ok_or(5u32)?;
   if data.is_empty()||data.len()>self.cap as usize{return Err(5)}
   Ok((name,data))
  })();
  match r {
   Ok((name,data))=>{
    let at=(self.dst-0x02000000) as usize;
    ewram[at..at+data.len()].copy_from_slice(data);
    self.length=data.len() as u32;self.status=1;self.success+=1;
    eprintln!("XGBA guest request OK id={name} bytes={} dst={:08x}",self.length,self.dst);
   }
   Err(e)=>{self.status=e;self.failed+=1;eprintln!("XGBA guest request refused status={e}");}
  }
 }
}
// Conservative source footprint guard incl. physically mirrored EWRAM.
pub fn dma_alias(source:u32,count:u32,control:u16,dst:u32,n:u32)->bool{
 if count==0{return true}
 let width=if control&0x400!=0{4u64}else{2};
 let mode=(control>>7)&3;
 let mut low=source as u64;let mut high=low+width;
 if mode==0||mode==3{high=low+count as u64*width}
 else if mode==1{low=low.saturating_sub((count as u64-1)*width)}
 low=low.max(0x02000000);high=high.min(0x03000000);
 if low>=high{return false}
 let span=high-low;if span>=0x40000{return true}
 let o=(low-0x02000000)%0x40000;let end=o+span;let d=(dst-0x02000000) as u64;let de=d+n as u64;
 if end<=0x40000{o<de&&d<end}else{o<de||d<end-0x40000}
}

#[cfg(test)]
mod tests {
    use super::*;

    fn fixture() -> (XgbaProbe, Vec<u8>) {
        let mut resources = BTreeMap::new();
        resources.insert("test.page".into(), vec![0x53, 0x19, 0x42, 0x17]);
        let mut probe = XgbaProbe::new(resources);
        let mut ram = vec![0xcc; 0x40000];
        ram[..10].copy_from_slice(b"test.page\0");
        probe.id = 0x02000000;
        probe.dst = 0x02000200;
        probe.cap = 4;
        (probe, ram)
    }

    #[test]
    fn bounded_page_copy_and_length() {
        let (mut p, mut ram) = fixture();
        let mut expected = ram.clone();
        expected[0x200..0x204].copy_from_slice(&[0x53, 0x19, 0x42, 0x17]);
        p.command(1, &mut ram, false);
        assert_eq!(ram, expected);
        assert_eq!(p.read(BASE), Some(0x58474241));
        assert_eq!(p.read(BASE + 4), Some(1));
        assert_eq!(p.read(BASE + 24), Some(1));
        assert_eq!(p.read(BASE + 28), Some(4));
        assert_eq!((p.success, p.failed), (1, 0));
    }

    #[test]
    fn refused_requests_never_write_ram() {
        let cases = [(0,0x02000000,0x02000200,4,false,2),
                     (1,0x02000000,0x02000200,0,false,3),
                     (1,0x02000000,0x0203ffff,4,false,3),
                     (1,0x02000000,0x02040000,4,false,3),
                     (1,0x02000000,0x02000200,16385,false,3),
                     (1,0x02000000,0x02000200,3,false,5),
                     (1,0x03000000,0x02000200,4,false,4),
                     (1,0x02000000,0x02000200,4,true,6)];
        for (cmd,id,dst,cap,busy,status) in cases {
            let (mut p,mut ram)=fixture();
            p.id=id; p.dst=dst; p.cap=cap;
            let before=ram.clone();
            p.command(cmd,&mut ram,busy);
            assert_eq!(ram,before);
            assert_eq!((p.status,p.length,p.success,p.failed),(status,0,0,1));
        }
    }

    #[test]
    fn rejects_unterminated_and_unknown_id() {
        let (mut p,mut ram)=fixture();
        p.id=0x0203ffff;
        let before=ram.clone();
        p.command(1,&mut ram,false);
        assert_eq!((p.status,p.length),(4,0));
        assert_eq!(ram,before);
        p.id=0x02000000;
        ram[..10].copy_from_slice(b"none.page\0");
        let before=ram.clone();
        p.command(1,&mut ram,false);
        assert_eq!((p.status,p.length),(5,0));
        assert_eq!(ram,before);
    }

    #[test]
    fn dma_guard_recognises_mirrors_and_wrapping() {
        assert!(dma_alias(0x02040200,2,0,0x02000200,4));
        assert!(dma_alias(0x0203fffc,4,0x400,0x02000000,4));
        assert!(dma_alias(0x02040204,3,0x80,0x02000200,4));
        assert!(!dma_alias(0x02040100,2,0,0x02000200,4));
        assert!(!dma_alias(0x08000200,2,0,0x02000200,4));
        assert!(dma_alias(0x02000000,0,0,0x02000200,4));
    }
}
