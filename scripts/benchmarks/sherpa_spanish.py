from pathlib import Path
import json, resource, subprocess, sys, time
import numpy as np
import sherpa_onnx

root = Path(sys.argv[2])
kroko = root / "sherpa-onnx-streaming-zipformer-es-kroko-2025-08-06"
whisper = root / "sherpa-onnx-whisper-tiny"
kind = sys.argv[1]
t0 = time.perf_counter()
if kind == "kroko":
    weights = [kroko / (x+".onnx") for x in ("encoder","decoder","joiner")]
    model = sherpa_onnx.OnlineRecognizer.from_transducer(tokens=str(kroko/"tokens.txt"),
        encoder=str(weights[0]), decoder=str(weights[1]), joiner=str(weights[2]), num_threads=2,
        enable_endpoint_detection=True, rule2_min_trailing_silence=.85, model_type="zipformer2")
else:
    weights = list(sorted(whisper.glob("*int8.onnx")))
    if len(weights) != 2:
        raise ValueError([str(x) for x in whisper.iterdir()])
    model = sherpa_onnx.OfflineRecognizer.from_whisper(encoder=str(next(x for x in weights if "encoder" in x.name)),
        decoder=str(next(x for x in weights if "decoder" in x.name)), tokens=str(whisper/"tiny-tokens.txt"),
        language="es", task="transcribe", num_threads=2)
initial_ms = (time.perf_counter()-t0)*1000

def load(file):
    return np.frombuffer(subprocess.check_output(["ffmpeg","-nostdin","-loglevel","error","-i",str(file),
        "-ac","1","-ar","16000","-f","f32le","-"]),dtype=np.float32)

def median_f0(audio):
    frequencies = []
    for i in range(0,len(audio)-640,320):
        seg = audio[i:i+640]
        if (seg**2).mean() < .00012:
            continue
        centered=seg-seg.mean()
        acf=np.correlate(centered,centered,"full")[639:]
        local=np.flatnonzero((acf[34:212]>acf[33:211]) & (acf[34:212]>acf[35:213]))+34
        strong=local[acf[local]>acf[0]*.58]
        if len(strong):
            frequencies.append(16000/strong[0])
    return round(float(np.median(frequencies)),1) if frequencies else None

a=load(kroko/"test_wavs/0.wav")
b=load(root/"spoken-language-identification-test-wavs/es-spanish.wav")
c=load(root/"multi_es.flac")
clips={"kroko_sample":a,"language_sample":b,"google_sample":c}
rng=np.random.default_rng(461)
results=[]
for name,x in clips.items():
    noise=rng.normal(size=x.size).astype(np.float32)
    noise*=np.sqrt(np.mean(x*x)/np.mean(noise*noise))*10**(-8/20)
    for condition,y in (("clean",x),("attenuated_12db", x*10**(-12/20)),("noise_8db", x+noise)):
        results.append((name,condition,y))
results.append(("sequence_three_clips","gap_0.35s",np.concatenate((a,np.zeros(5600,dtype=np.float32),b,np.zeros(5600,dtype=np.float32),c))))
rows=[]
for name,condition,x in results:
    stream=model.create_stream()
    cpu=time.process_time()
    start=time.perf_counter()
    first=None
    finals=[]
    in_ms=None
    if kind=="kroko":
        source=np.concatenate((x,np.zeros(16000,dtype=np.float32)))
        for i in range(0,len(source),1600):
            stream.accept_waveform(16000,source[i:i+1600])
            while model.is_ready(stream):
                model.decode_stream(stream)
            text=model.get_result(stream).strip()
            if text and first is None:
                first=round((time.perf_counter()-start)*1000,1)
                in_ms=round(min(i+1600,len(source))/16)
            if model.is_endpoint(stream):
                if text: finals.append(text)
                model.reset(stream)
        stream.input_finished()
        while model.is_ready(stream): model.decode_stream(stream)
        text=model.get_result(stream).strip()
        if text: finals.append(text)
    else:
        stream.accept_waveform(16000,x)
        model.decode_stream(stream)
        text=stream.result.text.strip()
        if text: finals.append(text)
    elapsed=time.perf_counter()-start
    rows.append(dict(sample=name,condition=condition,audio_ms=round(len(x)/16),first_partial_input_ms=in_ms,
         partial_cpu_wall_ms=first,finished_ms=round(elapsed*1000,1),cpu_ms=round((time.process_time()-cpu)*1000,1),
         output=" ".join(finals)))
report=dict(engine=kind,weight_bytes=sum(x.stat().st_size for x in weights),init_ms=round(initial_ms,1),
    peak_rss_kib=resource.getrusage(resource.RUSAGE_SELF).ru_maxrss,threads=2,
    sample_f0_hz={name:median_f0(x) for name,x in clips.items()}, trials=rows)
print(json.dumps(report,ensure_ascii=False,indent=2))
