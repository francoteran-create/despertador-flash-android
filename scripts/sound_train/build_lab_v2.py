#!/usr/bin/env python3
"""Build the optional AURORA laboratory package from the audited Kaggle v2 outputs."""
import argparse
from hashlib import sha256
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

HEAD = "7621d8f57e5765486ca6c6441db2b4038b3f4cc2ef629577e0434876a4bfa2f6"
EXTRACTOR = "76710d8b202dd07dc5f023bb2f040ebd3e288d7bf641bd97d403800ee58a10a1"


def convert(saved_model):
    import tensorflow as tf
    from tensorflow.python.framework.convert_to_constants import convert_variables_to_constants_v2

    source = tf.saved_model.load(str(saved_model))

    @tf.function(input_signature=[tf.TensorSpec([15600], tf.float32, name="pcm16k")])
    def embedding(waveform):
        _, features, _ = source(waveform)
        return features

    fixed = convert_variables_to_constants_v2(embedding.get_concrete_function())
    converter = tf.lite.TFLiteConverter.from_concrete_functions([fixed])
    converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]
    return converter.convert()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("kaggle_zip", type=Path)
    parser.add_argument("yamnet_saved_model", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    with ZipFile(args.kaggle_zip) as archive:
        item = archive.getinfo("model.tflite")
        if item.file_size != 134392:
            parser.error("El tamaño de la cabeza no coincide con la auditoría v2.")
        head = archive.read(item)
    if sha256(head).hexdigest() != HEAD:
        parser.error("El SHA-256 de la cabeza no corresponde a v2.")
    extractor = convert(args.yamnet_saved_model)
    if sha256(extractor).hexdigest() != EXTRACTOR:
        parser.error("El extractor no coincide con la conversión auditada con TensorFlow CPU 2.19.1.")
    with ZipFile(args.output, "w", compression=ZIP_DEFLATED) as archive:
        archive.writestr("extractor.tflite", extractor)
        archive.writestr("head.tflite", head)


if __name__ == "__main__":
    main()
