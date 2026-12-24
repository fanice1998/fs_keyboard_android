import sys; sys.path.insert(0,"/tmp/w/bench")
import MNN,numpy as np
from py import bench
import MNN.expr as F
path,prefix=sys.argv[1:3]; dump=sys.argv[3] if len(sys.argv)>3 else "/tmp/w/set"
names=dict(r=["ids","bases","tones","types","positions","mask","proj_pos","target_node","target_ids"],t=["pre","cand"])[prefix]
def op():
    rt=MNN.nn.create_runtime_manager(({"backend":"CPU","numThread":1,"precision":sys.argv[4] if len(sys.argv)>4 else "normal","memory":sys.argv[5] if len(sys.argv)>5 else "normal"},))
    m=MNN.nn.load_module_from_file(path,names,["scores" if prefix=="r" else "ll"],runtime_manager=rt)
    def f(x):
        y=m.onForward([F.const(x[n].astype(np.int32),list(x[n].shape),F.NCHW,F.int) for n in names]); y=F.convert(y[0],F.NCHW); return y.read()
    return f
bench("mnn "+path.split("/")[-1],op,dump,prefix)
