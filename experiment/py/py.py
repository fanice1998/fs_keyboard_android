import numpy as np,struct,glob,time,sys
def parse(b):
    at=0
    def i():
        nonlocal at; v=struct.unpack_from("<i",b,at)[0]; at+=4; return v
    r={}
    for _ in range(i()):
        n=b[at:at+16].rstrip(b"\0").decode(); at+=16; k=i(); s=[i() for _ in range(i())]
        c=int(np.prod(s)); t=np.dtype("u1") if k else np.dtype("<i8"); a=np.frombuffer(b,t,c,at).reshape(s); at+=a.nbytes; r[n]=a
    return r
def rss(k): return [int(l.split()[1])/1024 for l in open("/proc/self/status") if l.startswith(k)][0]
def bench(name,open_,dump,prefix):
    base=rss("VmHWM"); t=time.perf_counter(); f=open_(); load=time.perf_counter()-t
    T=[];first=0;D=[];flip=0
    for p in sorted(glob.glob(f"{dump}/{prefix}-*.bin")):
        x=parse(open(p,"rb").read()); best=99
        for _ in range(3):
            t=time.perf_counter(); y=np.asarray(f(x)).ravel(); q=time.perf_counter()-t; first=first or q; best=min(best,q)
        T.append(best*1e3); r=np.fromfile(p[:-4]+".ref","<f4"); D.append(np.abs(y-r)); flip+=y.argmax()!=r.argmax()
    D=np.concatenate(D); T.sort()
    print(f"{name}\t{prefix}\tn={len(T)}\tload={load*1e3:.0f}ms\tfirst={first*1e3:.0f}ms\tp50={T[len(T)//2]:.1f}\tp95={T[len(T)*95//100]:.1f}\tmean={sum(T)/len(T):.1f}ms\tmaxdiff={D.max():.4f}\tmeandiff={D.mean():.5f}\ttop1 changed={flip}\tpeak+={rss('VmHWM')-base:.0f}MB",flush=True)
