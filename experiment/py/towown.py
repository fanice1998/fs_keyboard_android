# model.onnx -> own format; argv: f32|f16|i8 out
import onnx,sys,numpy as np,struct
from onnx import numpy_helper as nh
g=onnx.load("/tmp/w/data/model.onnx").graph; I={t.name:nh.to_array(t) for t in g.initializer}
assert I["out_ids"].tolist()==[4,6]+list(range(8,27865))
inv=I["expand"].ravel(); print("rope",np.abs(inv-1/10000**(np.arange(32)/32)).max())
out=open(sys.argv[2],"wb")
def f(a): out.write(np.ascontiguousarray(a,"<f4").tobytes())
def mat(a,kind=None):  # [in][out]
    k=kind or sys.argv[1]; a=np.ascontiguousarray(a); out.write(struct.pack("<3I",{"f32":0,"f16":1,"i8":2}[k],*a.shape))
    if k=="f32": f(a)
    elif k=="f16": out.write(a.astype("<f2").tobytes())
    else:
        s=np.abs(a).max(0)/127; s[s==0]=1; f(s); out.write(np.clip(np.rint(a/s),-127,127).astype(np.int8).tobytes())
f(inv); print(inv[:3]); emb=I["m.network.decoder.weight"]; mat(emb.T); f(I["val_779"]); f(I["m.base_embedding.weight"]); f(I["m.tone_embedding.weight"]); f(I["m.type_embedding.weight"]); f(I["m.network.model.embeddings.norm.weight"])
mm=[I[n.input[1]] for n in g.node if n.op_type=="MatMul" and n.input[1] in I]; assert len(mm)==48,len(mm)
for l in range(8):
    q,k,v,o,up,down=mm[l*6:l*6+6]; p=f"m.network.model.layers.{l}."
    if l: f(I[p+"attn_norm.weight"])
    mat(q);mat(k);mat(v);mat(o);f(I[p+"mlp_norm.weight"]);mat(up);mat(down)
f(I["m.network.model.final_norm.weight"]); mat(I["m.network.lm_head.dense.weight"].T); f(I["m.network.lm_head.norm.weight"])
print(out.tell())
