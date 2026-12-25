use nn::*;
fn conv(i:&Input)->Vec<i32>{
 let g=|n:&str|->Vec<i32>{get(i,n).i64().iter().map(|&v|v as i32).collect()};
 if i.iter().any(|t|t.name=="pre"){let (p,c)=(get(i,"pre"),get(i,"cand"));let mut v=vec![p.dims[1] as i32,c.dims[0] as i32,c.dims[1] as i32];v.extend(g("pre"));v.extend(g("cand"));return v}
 let ids=g("ids");let l=ids.len();let mask=get(i,"mask").u8();let n=get(i,"target_node");
 let mut v=vec![l as i32,g("proj_pos").len() as i32,n.dims[0] as i32,n.dims[1] as i32];
 v.extend(ids);v.extend(g("bases"));v.extend(g("tones"));v.extend(g("types"));
 for t in 0..l{v.push((0..t).rev().find(|&o|mask[t*l+o]!=0).map_or(-1,|o|o as i32));}
 v.extend(g("proj_pos"));v.extend(g("target_node"));v.extend(g("target_ids").iter().map(|&t|match t{0=>4,1=>6,t=>t+6}));v}
fn main(){main_loop("net",|p|{let b:&'static [u8]=std::fs::read(p).unwrap().leak();let n=unsafe{feixue_net::Network::open(b.as_ptr(),b.len())}.ok().unwrap();let h=std::cell::Cell::new(0xcbf29ce484222325u64);Box::new(move|i|{let s=n.score(&conv(i)).unwrap();if std::env::var("HASH").is_ok(){for v in &s{h.set((h.get()^v.to_bits() as u64).wrapping_mul(0x100000001b3));}eprintln!("{:x}",h.get());}s})});}
