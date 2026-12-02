import hashlib, struct, time, csv, sys
from pathlib import Path
import numpy as np
from scipy.io import wavfile
from scipy.signal import resample_poly
from ai_edge_litert.interpreter import Interpreter
original=Path(sys.argv[1]).read_bytes()
assert hashlib.sha256(original).hexdigest()=="4d8b4a53282dc83ef04e3e7dbc4fbc98082e34e44ed798e16c3a0cdd4c584faf"
dual=bytearray(original+b"\0\0"+struct.pack("<III",2,120,115))
struct.pack_into("<I",dual,3836216,4126812-3836216)
def engine(blob):
    i=Interpreter(model_content=bytes(blob),num_threads=1)
    i.allocate_tensors()
    return i
base=engine(original); both=engine(dual)
root=Path(sys.argv[2])
times=[[],[]]
max_abs=0
out=[]
for clip in sorted(root.glob("*.wav")):
    rate,data=wavfile.read(clip)
    audio=np.asarray(resample_poly(data.astype(np.float32)/32768,160,441),np.float32)
    assert rate==44100
    for n in range(0,len(audio)-15600,8000):
        segment=audio[n:n+15600]
        results=[]
        for e,i in enumerate((base,both)):
            start=time.perf_counter_ns()
            i.set_tensor(0,segment)
            i.invoke()
            results.append(i.get_tensor(120))
            times[e].append((time.perf_counter_ns()-start)/1e6)
        max_abs=max(max_abs,float(np.max(np.abs(results[0]-results[1]))))
        embed=both.get_tensor(115).ravel()
        assert embed.shape==(1024,) and np.isfinite(embed).all()
        out.append((clip.name,n,float(np.linalg.norm(embed))))
print("windows",len(out),"maximum_class_score_difference",max_abs,"median_ms",list(map(np.median,times)))
