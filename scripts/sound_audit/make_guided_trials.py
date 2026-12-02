from pathlib import Path
import csv,struct,sys
import numpy as np
from scipy.io import wavfile
from scipy.signal import resample_poly
from ai_edge_litert.interpreter import Interpreter

root=Path(sys.argv[1]); dest=Path(sys.argv[2])
m=bytearray(Path("app/src/main/assets/yamnet.tflite").read_bytes()+b"\0\0"+struct.pack("<III",2,120,115))
struct.pack_into("<I",m,3836216,4126812-3836216)
i=Interpreter(model_content=bytes(m),num_threads=1);i.allocate_tensors()
rng=np.random.default_rng(451)
def write(f, x):
    blocks=x[:len(x)//8000*8000].reshape(-1,8000)
    ranks=np.mean(blocks**2,axis=1)
    ix=int(np.argmax(ranks))
    prior=blocks[ix-1] if ix else np.zeros(8000,dtype=np.float32)
    joined=np.concatenate((prior[-7600:],blocks[ix])).astype(np.float32)
    i.set_tensor(0,joined);i.invoke()
    f.write(blocks[ix].astype("<f4").tobytes())
    f.write(i.get_tensor(115).astype("<f4").tobytes())
with (root/"clips.tsv").open() as handle, dest.open("wb") as f:
    for r in csv.DictReader(handle,delimiter="\t"):
        rate, pcm=wavfile.read(root/r["path"])
        x=resample_poly(pcm.astype(np.float32)/32768,160,441)
        for mode in range(3):
            test=x.copy() if mode==0 else x*.25118864
            if mode==2:test+=rng.uniform(-.006,.006,test.shape).astype(np.float32)
            write(f,test)
    write(f,rng.uniform(-.006,.006,16000).astype(np.float32))
