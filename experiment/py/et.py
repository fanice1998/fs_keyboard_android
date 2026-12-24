import sys; sys.path.insert(0,"/tmp/w/bench"); torch_threads=1
import torch,glob,numpy as np,time; from tm import Select; from py import parse
from torch.export import Dim,export
from executorch.exir import to_edge_transform_and_lower
from executorch.backends.xnnpack.partition.xnnpack_partitioner import XnnpackPartitioner
torch.set_num_threads(1); m=Select().eval(); x=parse(open(sorted(glob.glob("/tmp/w/set/r-*.bin"))[1],"rb").read()); r=np.fromfile(sorted(glob.glob("/tmp/w/set/r-*.ref"))[1],"<f4")
a=tuple(torch.from_numpy(v.astype(np.int64).copy()) for v in x.values()); print(np.abs(m(*a).numpy()-r).max())
l,u,k,n=Dim("l",min=4,max=300),Dim("u",min=2,max=200),Dim("k",min=2,max=20),Dim("n",min=2,max=34)
d=({1:l},)*5+({2:l,3:l},{0:u},{0:k,1:n},{0:k,1:n})
ep=export(m,a,dynamic_shapes=d); t=time.time()
p=to_edge_transform_and_lower(ep,partitioner=[XnnpackPartitioner()]).to_executorch(); open("/tmp/w/et/select.pte","wb").write(p.buffer); print("pte",len(p.buffer),time.time()-t)
