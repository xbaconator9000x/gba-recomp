"""Patch ONLY the verified H&S v2.0.6 NES event on a private copy."""
import argparse,hashlib,struct
from pathlib import Path
p=argparse.ArgumentParser();p.add_argument('input',type=Path);p.add_argument('output',type=Path);a=p.parse_args()
assert a.input.resolve()!=a.output.resolve(), "Do not overwrite original"
b=bytearray(a.input.read_bytes())
assert hashlib.sha256(b).hexdigest()=='cdfb9e1f83f72c05cb47af40fdf5635567b1973bcb759e070ad0971f67a49191',"Exact private base required"
off=0x3ac678;stub=0x1ff0000
assert b[off:off+9]==bytes.fromhex('0f00a8c63a08090302')
assert b[stub:stub+16]==b'\xff'*16
# GBA Thumb: ldr r0=MMIO, ldr r1=magic, str r1,[r0], bx lr.
b[stub:stub+16]=struct.pack('<HHHHII',0x4801,0x4902,0x6001,0x4770,0x04ff8040,0x4e455321)
# callnative Thumb pointer followed by end; preserve neighbouring data.
b[off:off+9]=bytes([0x23])+struct.pack('<I',0x08000000+stub+1)+bytes([2,2,2,2])
assert hashlib.sha256(b).hexdigest()=='7837853d39adaf705bd545ebff7ebd5bdeb46f15085977f8405239e7dac29830'
with a.output.open('xb') as f:f.write(b)
