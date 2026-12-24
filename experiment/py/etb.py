import sys; sys.path.insert(0,"/tmp/w/bench")
import numpy as np,torch; from py import bench
from executorch.runtime import Runtime
names=["ids","bases","tones","types","positions","mask","proj_pos","target_node","target_ids"]
def op():
    m=Runtime.get().load_program(sys.argv[1]).load_method("forward")
    return lambda x: m.execute([torch.from_numpy(x[n].astype(np.int64).copy()) for n in names])[0].numpy()
bench("executorch",op,sys.argv[2],"r")
