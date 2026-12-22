"""Compare in-game Flash immediately after Save and after fresh Continue."""
import hashlib,struct,sys
from pathlib import Path
def parse(p):
    b=Path(p).read_bytes(); assert len(b)==131072
    groups={}
    for i in range(28):
        s=b[i*4096:(i+1)*4096]
        sid,chk,sig,ctr=struct.unpack_from('<HHII',s,0xff4)
        if sig==0x08012025 and sid<14:groups.setdefault(ctr,{})[sid]=s
    complete={c:g for c,g in groups.items() if len(g)==14}
    assert complete, 'No complete native save generation'
    c=max(complete); s=complete[c][1]; x,y=struct.unpack_from('<hh',s,0)
    group,num=struct.unpack_from('<bb',s,4)
    party=s[0x238:0x238+600]; count=s[0x234]
    assert 1<=count<=6
    return b, (c,group,num,x,y,count,hashlib.sha256(party).hexdigest())
a,x=parse(sys.argv[1]); b,y=parse(sys.argv[2])
print('counter, map group/num, x/y, party size, party hash:',x)
assert x==y
assert a==b
assert x[1:3]==(0,57), 'Not native Burned Tower shell'
print('PASS: whole Flash and six-party storage identical, correct map')
