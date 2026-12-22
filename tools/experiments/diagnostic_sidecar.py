"""Create alternate sidecars in a separate directory, for private local testing."""
import hashlib,json,pathlib,sys
source=pathlib.Path(sys.argv[1]).resolve()
dest=pathlib.Path(sys.argv[2]).resolve()
dest.mkdir(parents=True,exist_ok=False)
m=json.loads(source.read_text())
b=bytearray((source.parent/m["data_file"]).read_bytes())
r=next(r for r in m["resources"] if r["id"]=="rhh.p.000a.00")
o,n=r["offset"],r["length"]
for i in range(o,o+n):
 v=b[i]; b[i]= ((1+(i//4)%2) if v&15 else 0) | (((3+(i//4)%2) if v>>4 else 0)<<4)
for r in m["resources"]:
 r["sha256"]=hashlib.sha256(b[r["offset"]:r["offset"]+r["length"]]).hexdigest()
(dest/m["data_file"]).write_bytes(b)
(dest/"sidecar.json").write_text(json.dumps(m))
