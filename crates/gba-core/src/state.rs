//! Experimental machine snapshot codec, adapted from fanha99's upstream PR #6.
//! Local, same-build states only; not a stable interchange format.
/// Tag at the head of every snapshot, so a foreign file is rejected before
/// anything is read out of it.
pub const MAGIC: [u8; 4] = *b"RCS2";
/// Bumped whenever the field order or set changes. Old states then fail to
/// load with a clear message rather than restoring nonsense.
pub const VERSION: u32 = 2;

/// Appends fields to a snapshot.
#[derive(Default)]
pub struct Writer {
    buf: Vec<u8>,
}

impl Writer {
    pub fn new() -> Writer {
        Writer { buf: Vec::with_capacity(1 << 19) }
    }

    pub fn into_bytes(self) -> Vec<u8> {
        self.buf
    }

    pub fn u8(&mut self, v: u8) {
        self.buf.push(v);
    }

    pub fn bool(&mut self, v: bool) {
        self.buf.push(v as u8);
    }

    pub fn u16(&mut self, v: u16) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }

    pub fn u32(&mut self, v: u32) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }

    pub fn u64(&mut self, v: u64) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }

    pub fn i8(&mut self, v: i8) {
        self.buf.push(v as u8);
    }

    pub fn i32(&mut self, v: i32) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }

    pub fn i64(&mut self, v: i64) {
        self.buf.extend_from_slice(&v.to_le_bytes());
    }

    pub fn usize(&mut self, v: usize) {
        self.u32(v as u32);
    }

    /// A byte block with its length, so the reader can check it against the
    /// size the machine expects.
    pub fn bytes(&mut self, v: &[u8]) {
        self.u32(v.len() as u32);
        self.buf.extend_from_slice(v);
    }

    pub fn u16s(&mut self, v: &[u16]) {
        self.u32(v.len() as u32);
        for &x in v {
            self.buf.extend_from_slice(&x.to_le_bytes());
        }
    }
}

/// Reads a snapshot back. Every method is bounds-checked and returns the
/// first failure as a message naming what ran out.
pub struct Reader<'a> {
    buf: &'a [u8],
    pos: usize,
}

type R<T> = Result<T, String>;

impl<'a> Reader<'a> {
    pub fn new(buf: &'a [u8]) -> Reader<'a> {
        Reader { buf, pos: 0 }
    }

    pub fn remaining(&self) -> usize {
        self.buf.len() - self.pos
    }

    fn take(&mut self, n: usize) -> R<&'a [u8]> {
        let end = self.pos.checked_add(n).ok_or("state: length overflow")?;
        if end > self.buf.len() {
            return Err(format!(
                "state is truncated: wanted {n} bytes at offset {}, {} left",
                self.pos,
                self.buf.len() - self.pos
            ));
        }
        let slice = &self.buf[self.pos..end];
        self.pos = end;
        Ok(slice)
    }

    pub fn u8(&mut self) -> R<u8> {
        Ok(self.take(1)?[0])
    }

    pub fn bool(&mut self) -> R<bool> {
        match self.u8()? { 0 => Ok(false), 1 => Ok(true), _ => Err("invalid snapshot boolean".into()) }
    }

    pub fn u16(&mut self) -> R<u16> {
        let b = self.take(2)?;
        Ok(u16::from_le_bytes([b[0], b[1]]))
    }

    pub fn u32(&mut self) -> R<u32> {
        let b = self.take(4)?;
        Ok(u32::from_le_bytes([b[0], b[1], b[2], b[3]]))
    }

    pub fn u64(&mut self) -> R<u64> {
        let b = self.take(8)?;
        let mut a = [0u8; 8];
        a.copy_from_slice(b);
        Ok(u64::from_le_bytes(a))
    }

    pub fn i8(&mut self) -> R<i8> {
        Ok(self.u8()? as i8)
    }

    pub fn i32(&mut self) -> R<i32> {
        Ok(self.u32()? as i32)
    }

    pub fn i64(&mut self) -> R<i64> {
        Ok(self.u64()? as i64)
    }

    pub fn usize(&mut self) -> R<usize> {
        Ok(self.u32()? as usize)
    }

    /// A length-prefixed block, borrowed from the snapshot.
    pub fn bytes(&mut self) -> R<&'a [u8]> {
        let n = self.u32()? as usize;
        self.take(n)
    }

    /// A block that must be exactly as long as the buffer it is going into.
    /// A state whose RAM is a different size than this build's is not a
    /// state for this build.
    pub fn bytes_exact(&mut self, what: &str, want: usize) -> R<&'a [u8]> {
        let got = self.bytes()?;
        if got.len() != want {
            return Err(format!(
                "state's {what} is {} bytes, this machine's is {want}",
                got.len()
            ));
        }
        Ok(got)
    }

    pub fn into_vec(&mut self) -> R<Vec<u8>> {
        Ok(self.bytes()?.to_vec())
    }

    pub fn u16s(&mut self, out: &mut Vec<u16>) -> R<()> {
        let n = self.u32()? as usize;
        if n != out.len() { return Err("invalid framebuffer size".into()); }
        let raw = self.take(n.checked_mul(2).ok_or("snapshot length overflow")?)?;
        out.clear();
        out.reserve(n);
        for pair in raw.chunks_exact(2) {
            out.push(u16::from_le_bytes([pair[0], pair[1]]));
        }
        Ok(())
    }
}

pub const HEADER: usize = 72;
pub const MAX_STATE: usize = 2 * 1024 * 1024;
const REWIND_BUDGET: usize = 24 * 1024 * 1024;
const REWIND_ENTRIES: usize = 32;

/// Bounded history; callers sample at frame boundaries (suggested cadence 30
/// frames). Loading arbitrary slots or resetting a session must clear history.
#[derive(Default)]
pub struct RewindBuffer {
    entries: std::collections::VecDeque<Vec<u8>>,
    total: usize,
}
impl RewindBuffer {
    pub fn clear(&mut self) { self.entries.clear(); self.total = 0; }
    pub fn len(&self) -> usize { self.entries.len() }
    pub fn is_empty(&self) -> bool { self.entries.is_empty() }
    pub fn bytes_used(&self) -> usize { self.total }
    pub fn capture(&mut self, machine: &crate::Machine) -> Result<(),String> {
        let snapshot = machine.save_state()?;
        while self.entries.len() >= REWIND_ENTRIES || self.total + snapshot.len() > REWIND_BUDGET {
            self.total -= self.entries.pop_front().ok_or("rewind budget too small")?.len();
        }
        self.total += snapshot.len();
        self.entries.push_back(snapshot);
        Ok(())
    }
    pub fn rewind(&mut self, machine: &mut crate::Machine) -> Result<bool,String> {
        Ok(self.rewind_steps(machine,1)?==1)
    }
    /// Restore the requested retained sample in one transaction, then drop
    /// that sample and its future history. Return the actual number restored.
    pub fn rewind_steps(&mut self, machine: &mut crate::Machine, steps: usize) -> Result<usize,String> {
        let n=steps.min(self.entries.len());
        if n==0{return Ok(0)}
        machine.load_state(&self.entries[self.entries.len()-n])?;
        for _ in 0..n { self.total-=self.entries.pop_back().unwrap().len(); }
        Ok(n)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::Machine;
    use sha2::{Digest, Sha256};
    fn fixture(tag:u8) -> Machine {
        let mut rom = vec![0;4096];
        rom[..4].copy_from_slice(&0xEAFF_FFFEu32.to_le_bytes());
        rom[512..518].copy_from_slice(b"SRAM_V");
        rom[1000]=tag;
        Machine::new(rom)
    }
    #[test]
    fn deterministic_roundtrip() {
        let mut m=fixture(1);
        m.run_frame(1_000_000);
        assert!(m.bus.frame_ready);
        m.bus.ewram[12]=50;
        m.bus.sram[1]=9;
        let saved=m.save_state().unwrap();
        m.run_frame(1_000_000);
        let future=m.save_state().unwrap();
        m.bus.ewram[12]=33;
        m.load_state(&saved).unwrap();
        assert_eq!(m.save_state().unwrap(),saved);
        assert_eq!(m.bus.ewram[12],50);
        assert_eq!(m.bus.sram[1],9);
        m.run_frame(1_000_000);
        assert_eq!(m.save_state().unwrap(),future);
    }
    #[test]
    fn invalid_and_foreign_leave_live_state_unchanged() {
        let mut m=fixture(1);
        m.run_frame(1_000_000);
        let original=m.save_state().unwrap();
        let different=fixture(2).save_state().unwrap();
        assert_eq!(different.len(),original.len());
        assert!(m.load_state(&different).is_err());
        for cut in [0,1,71,72,original.len()-1] {
            assert!(m.load_state(&original[..cut]).is_err());
        }
        let mut corrupt=original.clone();
        corrupt[100]^=1;
        assert!(m.load_state(&corrupt).is_err());
        // Recompute checksum to exercise actual parser, not only checksum.
        let mut malformed=original.clone();
        malformed[HEADER+68]=2; // CPU branch-present bool
        let hash=Sha256::digest(&malformed[HEADER..]);
        malformed[40..72].copy_from_slice(&hash);
        assert!(m.load_state(&malformed).is_err());
        let mut trailing=original.clone();
        trailing.push(0);
        let hash=Sha256::digest(&trailing[HEADER..]);
        trailing[40..72].copy_from_slice(&hash);
        assert!(m.load_state(&trailing).is_err());
        assert_eq!(m.save_state().unwrap(),original);
    }
    #[test]
    fn rewind_is_bounded_and_lifo() {
        let mut m=fixture(1);
        let mut r=RewindBuffer::default();
        for i in 0..40 {
            m.bus.ewram[0]=i;
            r.capture(&m).unwrap();
        }
        assert!(r.len() <= REWIND_ENTRIES && r.bytes_used() <= REWIND_BUDGET);
        m.bus.ewram[0]=100;
        assert!(r.rewind(&mut m).unwrap());
        assert_eq!(m.bus.ewram[0],39);
        assert!(r.rewind(&mut m).unwrap());
        assert_eq!(m.bus.ewram[0],38);
        r.clear();
        assert!(!r.rewind(&mut m).unwrap());
    }
    #[test]
    fn arcade_and_real_bios_refused() {
        let mut m=fixture(1);
        let bytes=m.save_state().unwrap();
        m.bus.arcade_enabled=true;
        assert!(m.save_state().is_err());
        assert!(m.load_state(&bytes).is_err());
        m.bus.arcade_enabled=false;
        m.bus.real_bios=true;
        assert!(m.load_state(&bytes).is_err());
    }
}
