"""Offline text-line extraction shared by ordinary and contract pages."""
import cv2
import numpy as np
from PIL import ImageOps
from rapidocr_onnxruntime import RapidOCR

cv2.setNumThreads(1)
engine = RapidOCR(intra_op_num_threads=1, inter_op_num_threads=1,
                  det_limit_type="max", det_limit_side_len=960)


def recognize(image):
    # Bound native buffers before converting to BGR. Report boxes in original,
    # EXIF-corrected page coordinates, not the resized detector coordinates.
    rotated = image.getexif().get(274) in (5, 6, 7, 8)
    width, height = image.size[::-1] if rotated else image.size
    # RapidOCR's "max" preset otherwise selects up to 2000px dynamically.
    image.thumbnail((960, 960))
    page = ImageOps.exif_transpose(image).convert("RGB")
    rows, _ = engine(cv2.cvtColor(np.asarray(page), cv2.COLOR_RGB2BGR))
    parts = []
    for points, text, confidence in rows or []:
        xs, ys = zip(*points)
        box = [round(min(xs) * width / page.width), round(min(ys) * height / page.height),
               round(max(xs) * width / page.width), round(max(ys) * height / page.height)]
        score = float(confidence)
        parts.append(dict(locator="图片第1页", text=text, box=box, confidence=score,
                          unverifiable=score < .92))
    return {"parts": parts, "unverifiable": not parts or any(p["unverifiable"] for p in parts),
            "parserVersion": "rapidocr-onnx-1.4.4"}
