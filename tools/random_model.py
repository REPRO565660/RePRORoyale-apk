"""Модель той же формы со случайными весами: проверяет, что телефон умеет её запускать. Настоящая модель в репозиторий не входит."""
import glob
from rfdetr import RFDETRNano
from onnxruntime.quantization import QuantType, quantize_dynamic
RFDETRNano(pretrain_weights=None, num_classes=2).export(output_dir="/tmp/m")
quantize_dynamic(glob.glob("/tmp/m/*.onnx")[0], "app/src/main/assets/cargo.onnx", weight_type=QuantType.QUInt8, op_types_to_quantize=["MatMul", "Gemm"])
open("app/src/main/assets/cargo.txt", "w").write("-\nbox\nsack")
