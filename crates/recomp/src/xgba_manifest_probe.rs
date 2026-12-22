use std::{collections::BTreeMap,fs,path::Path};
use gba_core::xgba_probe::XgbaProbe;
use crate::rom_sha256;
pub fn load(path:&Path,rom:&[u8])->Result<XgbaProbe,String>{
 let j:serde_json::Value=serde_json::from_slice(&fs::read(path).map_err(|e|e.to_string())?).map_err(|e|e.to_string())?;
 if j["format"]!="xgba-resource-manifest"||j["version"]!=1{return Err("unsupported XGBA manifest".into())}
 let sha=rom_sha256(rom);
 if j["source_identity"]["sha256"].as_str()!=Some(sha.as_str()){return Err("XGBA ROM identity mismatch".into())}
 let file=j["data_file"].as_str().ok_or("missing sidecar filename")?;
 if Path::new(file).components().count()!=1||Path::new(file).file_name().and_then(|v|v.to_str())!=Some(file){return Err("sidecar must be a basename".into())}
 let file=path.parent().unwrap_or(Path::new(".")).join(file);
 if fs::metadata(&file).map_err(|e|e.to_string())?.len()>128*1024*1024{return Err("sidecar exceeds probe limit".into())}
 let bytes=fs::read(file).map_err(|e|e.to_string())?;
 let mut resources=BTreeMap::new();
 let rows=j["resources"].as_array().ok_or("missing resources")?;
 if rows.len()>16384{return Err("too many resource entries".into())}
 for r in rows {
  let id=r["id"].as_str().ok_or("resource id")?;
  if id.is_empty()||id.len()>128||!id.bytes().enumerate().all(|(i,b)|b.is_ascii_alphanumeric()||(i>0&&matches!(b,b'.'|b'_'|b'-'))){return Err("invalid resource ID".into())}
  let offset=r["offset"].as_u64().ok_or("resource offset")? as usize;
  let len=r["length"].as_u64().ok_or("resource length")? as usize;
  if len==0||len>16384{return Err("resource size outside probe limit".into())}
  let data=bytes.get(offset..offset.checked_add(len).ok_or("resource overflow")?).ok_or("resource outside sidecar")?;
  if r["sha256"].as_str()!=Some(rom_sha256(data).as_str()){return Err(format!("resource integrity mismatch {id}"))}
  if resources.insert(id.to_owned(),data.to_vec()).is_some(){return Err("duplicate id".into())}
 }
 eprintln!("XGBA sidecar verified ROM SHA256={sha}, {} resources ({} source bytes)",resources.len(),bytes.len());
 Ok(XgbaProbe::new(resources))
}
