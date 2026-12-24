import onnx,sys,numpy as np,os
from onnx import numpy_helper as nh
from onnxruntime.quantization import quantize_dynamic,QuantType
src="/tmp/w/data/model.onnx"
def folder(n):
    d=f"/tmp/w/data-{n}"; os.makedirs(d,exist_ok=True)
    for f in os.listdir("/tmp/w/data"):
        if f!="model.onnx" and not os.path.exists(f"{d}/{f}"): os.symlink(f"/tmp/w/data/{f}",f"{d}/{f}")
    return d+"/model.onnx"
which=sys.argv[1]
if which=="f16":
    m=onnx.load(src)
    for t in m.graph.initializer:
        a=nh.to_array(t)
        if a.dtype==np.float32 and a.size>64: t.CopyFrom(nh.from_array(a.astype(np.float16).astype(np.float32),t.name))
    onnx.save(m,folder("f16"))
elif which=="int8":   # everything ORT offers: MatMul+Gemm+Gather
    quantize_dynamic(src,folder("int8"),weight_type=QuantType.QInt8,per_channel=True)
elif which=="int8mm":
    quantize_dynamic(src,folder("int8mm"),weight_type=QuantType.QInt8,per_channel=True,op_types_to_quantize=["MatMul"])
print(which,os.path.getsize(folder(which)))
