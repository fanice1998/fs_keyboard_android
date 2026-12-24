# ref.py MODELDIR DUMP write|time PREFIX : ONNX Runtime, one thread as in the app
import onnxruntime as o,numpy as np,sys,glob,struct,time,os
d,dump,what,prefix=sys.argv[1:5]
def parse(b):
    at=0
    def i():
        nonlocal at; v=struct.unpack_from("<i",b,at)[0]; at+=4; return v
    r={}
    for _ in range(i()):
        n=b[at:at+16].rstrip(b"\0").decode(); at+=16; k=i(); s=[i() for _ in range(i())]
        c=int(np.prod(s)); t=np.bool_ if k else np.dtype("<i8"); a=np.frombuffer(b,t,c,at).reshape(s); at+=a.nbytes; r[n]=a
    return r
def rss(k): return [int(l.split()[1])/1024 for l in open("/proc/self/status") if l.startswith(k)][0]
so=o.SessionOptions(); so.intra_op_num_threads=1; so.inter_op_num_threads=1; so.execution_mode=o.ExecutionMode.ORT_SEQUENTIAL
base=rss("VmHWM"); t=time.perf_counter()
s=o.InferenceSession(f"{d}/{'model' if prefix=='r' else 'tinylm'}.onnx",so,providers=["CPUExecutionProvider"]); load=time.perf_counter()-t
T=[];first=0
for f in sorted(glob.glob(f"{dump}/{prefix}-*.bin")):
    x=parse(open(f,"rb").read()); best=9
    for _ in range(3 if what=="time" else 1):
        t=time.perf_counter(); y=s.run(None,x)[0]; q=time.perf_counter()-t; first=first or q; best=min(best,q)
    T.append(best*1e3)
    if what=="write": y.astype("<f4").tofile(f[:-4]+".ref")
T.sort(); print(f"onnxruntime {o.__version__}\t{prefix}\tn={len(T)}\tload={load*1e3:.0f}ms\tfirst={first*1e3:.0f}ms\tp50={T[len(T)//2]:.1f}\tp95={T[len(T)*95//100]:.1f}\tmean={sum(T)/len(T):.1f}ms\tpeak+={rss('VmHWM')-base:.0f}MB anon={rss('RssAnon'):.0f}MB")
