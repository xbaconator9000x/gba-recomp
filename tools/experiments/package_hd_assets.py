#!/usr/bin/env python3
"""Bundle creator-owned RGBA HD texture records for one exact cartridge."""
import argparse
import hashlib
from pathlib import Path
import struct

CAP = 48 * 1024 * 1024
SIZES = {(8,8),(16,16),(32,32),(64,64),(16,8),(32,8),(32,16),(64,32),
         (8,16),(8,32),(16,32),(32,64)}

def read(path, limit):
    if path.stat().st_size > limit:
        raise ValueError(f"{path.name} exceeds size limit")
    with path.open("rb") as f:
        data=f.read(limit+1)
    if len(data)>limit:
        raise ValueError(f"{path.name} exceeds size limit")
    return data

def tiles(data, scale, variants):
    stride=33+variants*(8*scale)**2*4
    if len(data)%stride or len(data)//stride>512:
        raise ValueError("Invalid tile section")
    keys=set()
    for i in range(0,len(data),stride):
        key=data[i:i+33]
        if key[-1]>15 or key in keys:
            raise ValueError("Invalid or duplicate tile identity")
        keys.add(key)

def actors(data, scale):
    i=0
    keys=set()
    while i<len(data):
        if len(data)-i<7 or len(keys)>=512:
            raise ValueError("Invalid actor header")
        key=data[i:i+7]
        bank,w,h,_=struct.unpack("<BBBI",key)
        i+=7
        n=w*h*scale**2*4
        if bank>15 or (w,h) not in SIZES or key in keys or n>len(data)-i:
            raise ValueError("Invalid, duplicate or truncated actor")
        keys.add(key);i+=n

def pack(rom, scale, sections):
    payload=b"".join(sections)
    if not payload or len(payload)+88>CAP:
        raise ValueError("Empty or oversized HD pack")
    tiles(sections[0],scale,16);tiles(sections[1],scale,128);actors(sections[2],scale)
    return b"GBHDv001"+hashlib.sha256(rom).digest()+bytes((scale,0,0,0))+struct.pack("<III",*(len(x) for x in sections))+hashlib.sha256(payload).digest()+payload

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--rom",type=Path,required=True)
    p.add_argument("--scale",type=int,choices=[2,4],required=True)
    p.add_argument("--tiles",type=Path)
    p.add_argument("--water",type=Path)
    p.add_argument("--actors",type=Path)
    p.add_argument("--output",type=Path,required=True)
    a=p.parse_args()
    rom=read(a.rom,32*1024*1024)
    if len(rom)<192:raise ValueError("Invalid ROM size")
    remaining=CAP-88;sections=[]
    for path in (a.tiles,a.water,a.actors):
        data=read(path,remaining) if path else b""
        sections.append(data);remaining-=len(data)
    data=pack(rom,a.scale,sections)
    # Never replace an existing output (including a user's ROM or save).
    with a.output.open("xb") as f:f.write(data)
    print(f"HD pack: {a.scale}x, {len(data)} bytes, exact ROM SHA256 {hashlib.sha256(rom).hexdigest()}")
if __name__=="__main__":main()
