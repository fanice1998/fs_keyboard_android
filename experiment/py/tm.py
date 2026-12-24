import torch,numpy as np,onnx,torch.nn.functional as F
from onnx import numpy_helper as nh
def norm(d,b=False): return torch.nn.LayerNorm(d,eps=1e-5,bias=b)
L=lambda i,o,b=False: torch.nn.Linear(i,o,bias=b)
class Block(torch.nn.Module):
    def __init__(s,first):
        super().__init__(); s.n1=torch.nn.Identity() if first else norm(512); s.q=L(512,512);s.k=L(512,512);s.v=L(512,512);s.o=L(512,512);s.n2=norm(512);s.up=L(512,1536);s.down=L(768,512)
    def forward(s,x,cos,sin,bias):
        h=s.n1(x); f=lambda t:t.reshape(1,-1,8,64).transpose(1,2)
        q,k,v=f(s.q(h)),f(s.k(h)),f(s.v(h))
        def rot(t):
            a,b=t[...,:32],t[...,32:]; return t*cos+torch.cat([-b,a],-1)*sin
        a=torch.softmax(torch.matmul(rot(q),rot(k).transpose(2,3))*0.125+bias,-1)
        x=x+s.o(torch.matmul(a,v).transpose(1,2).reshape(1,-1,512))
        u=s.up(s.n2(x)); return x+s.down(F.gelu(u[...,:768])*u[...,768:])
class Select(torch.nn.Module):
    def __init__(s):
        super().__init__(); g=onnx.load("/tmp/w/data/model.onnx").graph; I={t.name:torch.from_numpy(nh.to_array(t).copy()) for t in g.initializer}
        P=lambda x: torch.nn.Parameter(x,requires_grad=False)
        s.emb=torch.nn.Embedding(27865,512); s.emb.weight=P(I["m.network.decoder.weight"]); s.base=torch.nn.Embedding(418,512); s.base.weight=P(I["m.base_embedding.weight"]); s.tone=torch.nn.Embedding(6,512); s.tone.weight=P(I["m.tone_embedding.weight"]); s.kind=torch.nn.Embedding(3,512); s.kind.weight=P(I["m.type_embedding.weight"])
        s.n0=norm(512); s.n0.weight=P(I["m.network.model.embeddings.norm.weight"]); s.blocks=torch.nn.ModuleList(Block(l==0) for l in range(8))
        mm=[I[n.input[1]] for n in g.node if n.op_type=="MatMul" and n.input[1] in I]
        for l,b in enumerate(s.blocks):
            for m,w in zip((b.q,b.k,b.v,b.o,b.up,b.down),mm[l*6:]): m.weight=P(w.T.contiguous())
            if l: b.n1.weight=P(I[f"m.network.model.layers.{l}.attn_norm.weight"])
            b.n2.weight=P(I[f"m.network.model.layers.{l}.mlp_norm.weight"])
        s.last=norm(512); s.last.weight=P(I["m.network.model.final_norm.weight"]); s.dense=L(512,512); s.dense.weight=P(I["m.network.lm_head.dense.weight"]); s.head=norm(512); s.head.weight=P(I["m.network.lm_head.norm.weight"])
        ids=I["out_ids"]; s.out=L(512,27859,True); s.out.weight=P(I["m.network.decoder.weight"][ids]); s.out.bias=P(I["val_779"][ids]); s.register_buffer("inv",I["expand"].reshape(1,1,32))
    def forward(s,ids,bases,tones,types,positions,mask,proj_pos,target_node,target_ids):
        x=torch.where((types==1).unsqueeze(-1),s.base(bases)+s.tone(tones),s.emb(ids))+s.kind(types)
        x=s.n0(x); a=positions.float().unsqueeze(-1)*s.inv; a=torch.cat([a,a],-1).unsqueeze(1); cos,sin=a.cos(),a.sin()
        bias=(1.0-mask.float())*-1e9
        for b in s.blocks: x=b(x,cos,sin,bias)
        h=s.last(x)[0].index_select(0,proj_pos)
        p=torch.log_softmax(s.out(s.head(F.gelu(s.dense(h)))),-1)
        k=target_node*27859+target_ids
        return p.reshape(-1).index_select(0,k.reshape(-1)).reshape(k.shape).sum(-1)
