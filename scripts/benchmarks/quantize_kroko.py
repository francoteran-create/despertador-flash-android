"""Make a local INT8 evaluation copy of Kroko's matrix weights."""
import argparse
from pathlib import Path
from shutil import copyfile
from onnxruntime.quantization import QuantType, quantize_dynamic

p = argparse.ArgumentParser(description=__doc__)
p.add_argument("source", type=Path)
p.add_argument("destination", type=Path)
args = p.parse_args()
args.destination.mkdir(parents=True, exist_ok=True)
copyfile(args.source / "tokens.txt", args.destination / "tokens.txt")
for role in ("encoder", "decoder", "joiner"):
    original = args.source / (role + ".onnx")
    target = args.destination / original.name
    quantize_dynamic(original, target, op_types_to_quantize=["MatMul", "Gemm"],
                     weight_type=QuantType.QInt8, extra_options={"MatMulConstBOnly": True})
    print(role, original.stat().st_size, target.stat().st_size)
